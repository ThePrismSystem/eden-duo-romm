// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import io.github.theprismsystem.romm.RomMManager
import io.github.theprismsystem.romm.RomMPaths
import io.github.theprismsystem.romm.sync.SaveAdapter
import io.github.theprismsystem.romm.sync.SaveMember
import io.github.theprismsystem.romm.sync.SaveSets
import io.github.theprismsystem.romm.sync.SaveTarget
import org.yuzu.yuzu_emu.NativeLibrary
import org.yuzu.yuzu_emu.model.Game
import org.yuzu.yuzu_emu.utils.GameHelper
import org.yuzu.yuzu_emu.utils.NativeConfig
import java.io.File

/** A Switch save travels as `<TITLEID>/<files>`, the layout Eden's own save import reads. */
object EdenSaveRules {
    fun members(saveDir: File, titleId: String): List<SaveMember> {
        if (!saveDir.isDirectory) return emptyList()
        return saveDir.walkTopDown()
            .filter { it.isFile }
            .map { SaveMember("$titleId/${it.relativeTo(saveDir).invariantSeparatorsPath}", it) }
            .sortedBy { it.name }
            .toList()
    }

    fun accepts(titleId: String, name: String): Boolean =
        name.startsWith("$titleId/") && name.length > titleId.length + 1 && SaveSets.isSafeRelative(name)

    fun saveFileName(titleId: String): String = "$titleId.zip"
}

/** Eden's saves for the RomM kit: the active user profile's save folder of each game. */
object EdenSaveAdapter : SaveAdapter {
    private const val TITLE_ID_LENGTH = 16

    override val emulator = "eden"

    override fun target(path: String): SaveTarget? {
        val titleId = titleIdFor(path) ?: return null
        val romId = RomMManager.romIdFor(path, titleId) ?: return null
        val title = RomMManager.fileForPath(path)?.let(RomMLibraryRules::displayName)
            ?: localGame(path)?.title
            ?: titleId
        return SaveTarget(key = titleId, romId = romId, title = title, baseName = titleId)
    }

    override fun saveRoot(target: SaveTarget): File = saveDir(target).parentFile ?: saveDir(target)

    override fun saveMembers(target: SaveTarget): List<SaveMember> = EdenSaveRules.members(saveDir(target), target.key)

    override fun accepts(target: SaveTarget, entryName: String): Boolean = EdenSaveRules.accepts(target.key, entryName)

    override fun saveFileName(target: SaveTarget): String = EdenSaveRules.saveFileName(target.key)

    /** The save folder of the title for the active profile; its name is the title ID. */
    private fun saveDir(target: SaveTarget): File =
        File(NativeConfig.getSaveDir() + NativeLibrary.getSavePath(target.key.toLong(HEX).toString()))

    private fun titleIdFor(path: String): String? {
        if (RomMPaths.isRomMPath(path)) return RomMLibrary.titleIdFor(path)
        return localGame(path)?.programIdHex?.takeIf { it.length == TITLE_ID_LENGTH }
    }

    private fun localGame(path: String): Game? = GameHelper.cachedGameList.toList().firstOrNull { it.path == path }

    private const val HEX = 16
}
