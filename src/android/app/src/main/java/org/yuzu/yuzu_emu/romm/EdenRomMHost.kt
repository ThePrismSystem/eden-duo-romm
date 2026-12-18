// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import androidx.appcompat.app.AppCompatActivity
import io.github.theprismsystem.romm.RomMHost
import kotlinx.coroutines.delay
import org.yuzu.yuzu_emu.utils.DirectoryInitialization
import org.yuzu.yuzu_emu.utils.ThemeHelper
import java.io.File

/** What the RomM kit needs from Eden. */
object EdenRomMHost : RomMHost {
    private const val DIRECTORY_POLL_MS = 100L

    override val platformsJson = """["switch"]"""

    /**
     * Switch games read from several threads while booting and loading, and are large: more request
     * slots and read-ahead than the defaults, and the whole-game download only once a game has been
     * open a while, so reading a title ID doesn't start one.
     */
    override val engineTuningJson = """{"cache":{"block_size_mib":1.0,"foreground_slots":4,""" +
        """"background_workers":4,"read_ahead":{"maximum_blocks":128},""" +
        """"progressive":{"minimum_open_seconds":5.0,"minimum_read_calls":64}}}"""

    override val tabsBySlug = mapOf("switch" to "switch")

    override val supportsSaveStates = false

    override fun userDirectory(): File = File(DirectoryInitialization.userDirectory!!)

    override fun directoriesReady(): Boolean = DirectoryInitialization.areDirectoriesReady

    override suspend fun awaitDirectories() {
        while (!DirectoryInitialization.areDirectoriesReady) delay(DIRECTORY_POLL_MS)
    }

    override fun requestLibraryRescan() = RomMLibrary.requestRescan()

    override fun isSupportedFileName(name: String): Boolean = RomMLibraryRules.isSupportedFileName(name)

    override fun applyTheme(activity: AppCompatActivity) = ThemeHelper.setTheme(activity)
}
