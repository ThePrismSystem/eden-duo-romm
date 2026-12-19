// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import io.github.theprismsystem.romm.RomMCatalog
import io.github.theprismsystem.romm.RomMFile
import io.github.theprismsystem.romm.RomMGameLink
import io.github.theprismsystem.romm.RomMGameList
import io.github.theprismsystem.romm.RomMPaths
import org.yuzu.yuzu_emu.model.Game

/** How RomM's Switch games join Eden's game list. Games are matched by title ID. */
object RomMLibraryRules {
    /** Containers Eden can play straight from a stream; NCA needs its sibling files. */
    val STREAMABLE_EXTENSIONS = setOf("nsp", "xci", "nsz", "xcz", "nro")

    private val TITLE_ID = Regex("""\[(01[0-9A-Fa-f]{14})]""")
    private val TAG = Regex("""\s*\[[^\]]*]""")
    private const val UNKNOWN_PROGRAM_ID = "0"

    fun isSupportedFileName(name: String): Boolean = RomMPaths.hasExtension(name, STREAMABLE_EXTENSIONS)

    /** Whether a listed game can be started: RomM games are streamed, so they have no file to look for. */
    fun isPlayable(path: String, isOnDevice: () -> Boolean): Boolean = RomMPaths.isRomMPath(path) || isOnDevice()

    /** A game's own square icon, like every other game in the list, or RomM's cover if it can't be read. */
    fun iconOrCover(icon: ByteArray, cover: () -> ByteArray?): ByteArray =
        if (icon.isNotEmpty()) icon else cover() ?: icon

    /** The title ID in a file name's `[01XXXXXXXXXXXXXX]` tag, upper-cased; null without one. */
    fun titleIdFromFileName(name: String): String? = TITLE_ID.find(name)?.groupValues?.get(1)?.uppercase()

    /** The RomM files that are Switch games of their own. */
    fun games(files: List<RomMFile>): List<RomMFile> = RomMCatalog.games(files, ::isSupportedFileName)

    /** A RomM game's title ID: from its file name, else as read from the game. */
    fun titleId(file: RomMFile, read: Map<Long, String>): String? =
        titleIdFromFileName(file.filename) ?: read[file.fileId]

    /** RomM's name for the game, else its file name without the extension and bracketed tags. */
    fun displayName(file: RomMFile): String =
        file.romName?.takeIf { it.isNotBlank() }
            ?: file.filename.substringBeforeLast('.').replace(TAG, "").trim().ifEmpty { file.filename }

    fun gameFor(file: RomMFile, titleId: String?): Game = Game(
        title = displayName(file),
        path = file.path,
        programId = titleId?.toLong(16)?.toString() ?: UNKNOWN_PROGRAM_ID,
    )

    /** The game at a RomM path; null if it isn't in the catalog, or for any other path. */
    fun gameAt(path: String, catalog: List<RomMFile>, read: Map<Long, String>): Game? {
        val id = RomMPaths.fileId(path) ?: return null
        return catalog.firstOrNull { it.fileId == id }?.let { gameFor(it, titleId(it, read)) }
    }

    /** The file name in a RomM path; null for any other path. */
    fun fileName(path: String): String? = path.takeIf(RomMPaths::isRomMPath)?.substringAfterLast('/')

    private fun localKey(game: Game): String? = game.programIdHex.takeIf { it.length == 16 }

    /** The RomM games to add to the list: every RomM game except those also on the device. */
    fun remoteGames(local: List<Game>, catalog: List<RomMFile>, read: Map<Long, String>): List<Game> {
        val remote = catalog.map { gameFor(it, titleId(it, read)) }
        val all = local + remote
        val romIds = catalog.associate { it.fileId to it.romId }
        val shown = RomMGameList.hideRemoteDuplicates(all, romIds, { it.path }, ::localKey)
        return shown.filter { RomMPaths.isRomMPath(it.path) }
    }

    /** The RomM game each title ID belongs to, for saves, covers, updates and DLC of local games. */
    fun links(catalog: List<RomMFile>, read: Map<Long, String>): Map<String, RomMGameLink> {
        val romIds = catalog.associate { it.fileId to it.romId }
        return RomMGameList.linksByKey(
            catalog,
            romIds,
            { it.path },
            { titleId(it, read) },
            compareBy { it.fileId },
        )
    }
}
