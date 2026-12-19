// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import io.github.theprismsystem.romm.RomMFile
import io.github.theprismsystem.romm.RomMManager
import io.github.theprismsystem.romm.sync.RomMApiClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.yuzu.yuzu_emu.model.Game
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** The mods in RomM's folders for a game, and installing them in Eden. */
object RomMMods {
    private val running = AtomicInteger()
    private val _installs = MutableStateFlow(0)

    /** Changes after each install. */
    val installs: StateFlow<Int> = _installs.asStateFlow()

    /** The game's mods on RomM that aren't installed. Blocking. */
    fun available(game: Game): List<RomMFile> {
        if (!RomMManager.isInitialized) return emptyList()
        val romId = RomMLibrary.romIdFor(game) ?: return emptyList()
        val mods = RomMModRules.mods(RomMManager.filesOfRom(romId), romId)
        if (mods.isEmpty() || !canInstall(game)) return mods
        val installer = installer(game)
        if (running.get() == 0) installer.removeLeftovers()
        val installed = installer.installed(mods)
        return mods.filter { it.fileId !in installed }
    }

    /** Whether the game's mod folder is a normal folder; a linked one can't be written as files. */
    fun canInstall(game: Game): Boolean = !game.addonDir.startsWith("content://")

    /** Blocking; throws an IOException if the download or the unpacking fails. */
    fun install(game: Game, file: RomMFile, progress: (done: Long, total: Long) -> Boolean): RomMModInstaller.Result {
        val api = RomMApiClient(RomMManager.prefs.credentials ?: throw IOException("Not signed in to RomM"))
        running.incrementAndGet()
        try {
            return installer(game).install(file, { api.openFile(file.fileId, file.filename, it) }, progress)
        } finally {
            running.decrementAndGet()
            _installs.update { it + 1 }
        }
    }

    private fun installer(game: Game) = RomMModInstaller(File(game.addonDir), game.programIdHex)
}
