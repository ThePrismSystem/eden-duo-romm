// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import android.util.Log
import io.github.theprismsystem.romm.RomMCatalog
import io.github.theprismsystem.romm.RomMFile
import io.github.theprismsystem.romm.RomMManager
import io.github.theprismsystem.romm.RomMPaths
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.yuzu.yuzu_emu.NativeLibrary
import org.yuzu.yuzu_emu.model.Game

object RomMAddOnRules {
    private val CONTAINERS = setOf("nsp", "nsz", "xci", "xcz")

    /** A RomM game's updates and DLC: the containers in its update and DLC folders. */
    fun addOns(files: List<RomMFile>, romId: Long): List<RomMFile> =
        files.filter { it.romId == romId && it.category in RomMCatalog.ADD_ON_CATEGORIES && RomMPaths.hasExtension(it.filename, CONTAINERS) }
}

/**
 * Streams a game's updates and DLC from RomM: whether the game is itself streamed or on the device,
 * the update and DLC files of its RomM game are added to Eden's content before it boots and when
 * its Add-ons screen opens.
 */
object RomMAddOns {
    private const val TAG = "RomM"
    private const val CONNECT_TIMEOUT_MS = 15_000L

    fun files(gamePath: String, programIdHex: String): List<RomMFile> {
        if (!RomMManager.isInitialized) return emptyList()
        val key = programIdHex.takeIf { it.length == TITLE_ID_LENGTH }
        val romId = RomMManager.romIdFor(gamePath, key) ?: return emptyList()
        return RomMAddOnRules.addOns(RomMManager.filesOfRom(romId), romId)
    }

    /** Adds the game's RomM updates and DLC to Eden's content; blocking, never on the main thread. */
    fun register(game: Game) = register(game.path, game.programIdHex)

    fun register(gamePath: String, programIdHex: String) {
        val addOns = files(gamePath, programIdHex)
        if (addOns.isEmpty()) return
        val connected = runBlocking { withTimeoutOrNull(CONNECT_TIMEOUT_MS) { RomMManager.ensureConnected() } } == true
        if (!connected) {
            Log.w(TAG, "RomM is unreachable; ${addOns.size} updates and DLC not added")
            return
        }
        for (file in addOns) NativeLibrary.addFileToFilesystemProvider(file.path)
    }

    /** Called on the emulation thread before the game boots. */
    fun registerForBoot(gamePath: String, programId: String) {
        val id = programId.toLongOrNull() ?: 0L
        val hex = if (id == 0L) "0" else id.toString(HEX).uppercase().padStart(TITLE_ID_LENGTH, '0')
        runCatching { register(gamePath, hex) }.onFailure { Log.w(TAG, "Adding RomM updates failed: ${it.message}") }
    }

    private const val HEX = 16
    private const val TITLE_ID_LENGTH = 16
}
