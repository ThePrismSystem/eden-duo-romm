// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import android.content.Context
import android.util.Log
import io.github.theprismsystem.romm.RomMCovers
import io.github.theprismsystem.romm.RomMFile
import io.github.theprismsystem.romm.RomMManager
import io.github.theprismsystem.romm.RomMPaths
import io.github.theprismsystem.romm.sync.RomMSaveSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import io.github.theprismsystem.romm.ui.RomMSettingsActivity
import org.yuzu.yuzu_emu.NativeLibrary
import org.yuzu.yuzu_emu.R
import org.yuzu.yuzu_emu.duo.GameIconCache
import org.yuzu.yuzu_emu.model.Game
import org.yuzu.yuzu_emu.model.HomeSetting
import org.yuzu.yuzu_emu.utils.GameIconUtils
import org.yuzu.yuzu_emu.utils.GameMetadata
import java.io.File

/** Eden's side of the RomM library: RomM games in the game list, their covers and title IDs. */
object RomMLibrary {
    private const val TAG = "RomM"
    private val json = Json { ignoreUnknownKeys = true }
    private val idsSerializer = MapSerializer(Long.serializer(), String.serializer())
    private val rescans = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Title IDs read from RomM games whose file names don't carry one, by catalog file id. */
    @Volatile private var readIds: Map<Long, String>? = null

    /** Files whose title ID couldn't be read this session; tried again after a restart. */
    private val unreadable = HashSet<Long>()

    /** Starts RomM with Eden as its host; called once from the application. */
    fun initialize(context: Context) {
        RomMSaveSync.install(EdenSaveAdapter)
        RomMManager.initialize(context, EdenRomMHost)
    }

    fun isRomMGame(game: Game): Boolean = RomMPaths.isRomMPath(game.path)

    /** The RomM entry of Eden's settings screen. */
    fun homeSetting(context: Context) = HomeSetting(
        io.github.theprismsystem.romm.R.string.romm_title,
        R.string.romm_settings_description,
        io.github.theprismsystem.romm.R.drawable.romm_ic_cloud,
        { RomMSettingsActivity.launch(context) },
    )

    fun requestRescan() {
        rescans.tryEmit(Unit)
    }

    /** Reloads the game list whenever RomM asks, once a reload already running has finished. */
    fun watchRescans(scope: CoroutineScope, reloading: StateFlow<Boolean>, reload: () -> Unit) {
        scope.launch {
            rescans.collect {
                reloading.first { !it }
                reload()
            }
        }
    }

    /**
     * Called by the game-list scan with the games found on the device: returns the RomM games to
     * list beside them. Reads the title IDs RomM file names don't give, from the games themselves,
     * while RomM is connected.
     */
    fun remoteGames(local: List<Game>): List<Game> {
        if (!RomMManager.isInitialized || !EdenRomMHost.directoriesReady()) return emptyList()
        RomMManager.gamePaths()
        val catalog = RomMManager.catalog
        if (catalog.isEmpty()) return emptyList()

        var ids = ids()
        recordScan(catalog, ids)
        val missing = catalog.filter { RomMLibraryRules.titleId(it, ids) == null && it.fileId !in unreadable }
        if (missing.isNotEmpty() && RomMManager.isConnected()) {
            ids = readTitleIds(missing, ids)
            recordScan(catalog, ids)
        }
        val games = RomMLibraryRules.remoteGames(local, catalog, ids)
        // Games shown before RomM connected couldn't be read for their icon yet.
        if (RomMManager.isConnected()) games.filterNot(GameIconCache::has).forEach(GameIconUtils::refreshGameIcon)
        return games
    }

    /**
     * The RomM game a home screen shortcut or another app opens, from the stored catalog, as RomM
     * only connects when the game boots; null for any other path. Blocking.
     */
    fun gameAt(path: String): Game? {
        if (!RomMPaths.isRomMPath(path) || !RomMManager.isInitialized) return null
        RomMManager.gamePaths()
        return RomMLibraryRules.gameAt(path, RomMManager.catalog, ids())
    }

    /** A RomM game's title ID, from its file name or as read from the game; null if unknown. */
    fun titleIdFor(path: String): String? =
        RomMManager.fileForPath(path)?.let { RomMLibraryRules.titleId(it, ids()) }

    /** The RomM ROM a game's saves, updates and DLC belong to: its own, or the one sharing its title ID. */
    fun romIdFor(game: Game): Long? =
        RomMManager.romIdFor(game.path, game.programIdHex.takeIf { it.length == TITLE_ID_LENGTH })

    /** A RomM game's own icon, kept on the device once read; RomM's cover if it has none. Blocking. */
    fun iconBytes(game: Game): ByteArray {
        val icon = runCatching { NativeLibrary.readGameIcon(game.path) }.getOrDefault(ByteArray(0))
        GameIconCache.store(game, icon)
        return RomMLibraryRules.iconOrCover(icon) { coverBytes(game) }
    }

    private fun coverBytes(game: Game): ByteArray? {
        if (!RomMManager.isInitialized) return null
        val romId = RomMManager.fileForPath(game.path)?.romId ?: return null
        return runCatching { RomMCovers.coverFile(romId)?.readBytes() }.getOrNull()
    }

    private fun recordScan(catalog: List<RomMFile>, ids: Map<Long, String>) {
        val known = catalog.filter { RomMLibraryRules.titleId(it, ids) != null }.map { it.path }.toSet()
        RomMManager.onGamesScanned(known, RomMLibraryRules.links(catalog, ids))
    }

    private fun readTitleIds(missing: List<RomMFile>, ids: Map<Long, String>): Map<Long, String> {
        val found = ids.toMutableMap()
        RomMManager.onScanStarted()
        try {
            for (file in missing) {
                val programId = runCatching { GameMetadata.getProgramId(file.path).toLongOrNull() }.getOrNull()
                if (programId == null || programId == 0L) {
                    synchronized(unreadable) { unreadable.add(file.fileId) }
                    continue
                }
                found[file.fileId] = programId.toString(HEX).uppercase().padStart(TITLE_ID_LENGTH, '0')
            }
        } finally {
            RomMManager.onScanFinished()
        }
        if (found.size != ids.size) {
            readIds = found
            runCatching { idsFile().writeText(json.encodeToString(idsSerializer, found)) }
                .onFailure { Log.w(TAG, "Saving title IDs failed: ${it.message}") }
        }
        return found
    }

    private fun ids(): Map<Long, String> = readIds ?: synchronized(this) {
        readIds ?: runCatching { json.decodeFromString(idsSerializer, idsFile().readText()) }
            .getOrDefault(emptyMap()).also { readIds = it }
    }

    private fun idsFile() = File(RomMManager.rommDirectory(), "title-ids.json")

    private const val HEX = 16
    private const val TITLE_ID_LENGTH = 16
}
