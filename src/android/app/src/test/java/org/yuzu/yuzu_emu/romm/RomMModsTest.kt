// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import io.github.theprismsystem.romm.RomMFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RomMModsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val titleId = "0100000011D90000"
    private val modDir by lazy { File(temp.root, "load/$titleId") }
    private val installer by lazy { RomMModInstaller(modDir, titleId) }

    private fun file(id: Long, name: String, romId: Long = 9, category: String? = "mod", size: Long = 1) =
        RomMFile(fileId = id, romId = romId, filename = name, sizeBytes = size, platformSlug = "switch", category = category)

    private fun zip(vararg files: Pair<String, String>): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            for ((name, content) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun install(archive: ByteArray, name: String = "Mod.zip", id: Long = 1, progress: (Long, Long) -> Boolean = { _, _ -> false }) =
        installer.install(file(id, name, size = archive.size.toLong()), { archive.inputStream(it.toInt(), archive.size - it.toInt()) }, progress)

    private fun installedFiles() =
        modDir.walkTopDown().filter { it.isFile && it.name != RomMModInstaller.MARKER }
            .associate { it.relativeTo(modDir).invariantSeparatorsPath to it.readText() }

    private fun layout(vararg names: String, archive: String = "Archive") = RomMModRules.layout(names.toList(), titleId, archive)

    @Test
    fun modsAreTheArchivesInAGamesModFolders() {
        val files = listOf(
            file(1, "Game.nsp", category = null),
            file(2, "Platinum.zip"),
            file(3, "Translation.ZIP", category = "translation"),
            file(4, "Hack.7z", category = "hack"),
            file(5, "Update.zip", category = "update"),
            file(6, "readme.txt"),
            file(7, "Other.zip", romId = 10),
        )
        assertEquals(listOf(2L, 3L, 4L), RomMModRules.mods(files, 9).map { it.fileId })
        assertTrue(RomMModRules.canUnpack(files[2]))
        assertFalse(RomMModRules.canUnpack(files[3]))
    }

    @Test
    fun aModKeepsTheNameOfItsFolder() {
        assertEquals(
            mapOf(
                "Platinum 2.2F BD/romfs/Data/a.bin" to "Platinum 2.2F BD/romfs/Data/a.bin",
                "Platinum 2.2F BD/exefs/subsdk1" to "Platinum 2.2F BD/exefs/subsdk1",
            ),
            layout("Platinum 2.2F BD/", "Platinum 2.2F BD/readme.txt", "Platinum 2.2F BD/romfs/Data/a.bin", "Platinum 2.2F BD/exefs/subsdk1")
        )
    }

    @Test
    fun aModWithoutAFolderGetsTheNameOfItsArchive() {
        assertEquals(mapOf("RomFS/a" to "Archive/romfs/a", "cheats/1.txt" to "Archive/cheats/1.txt"), layout("RomFS/a", "cheats/1.txt"))
        val console = "atmosphere/contents/0100000011d90000/romfs/a"
        assertEquals(mapOf(console to "Archive/romfs/a"), layout(console))
    }

    @Test
    fun foldersForOtherGamesAreLeftOut() {
        val mine = "contents/$titleId/romfs/a"
        assertEquals(setOf(mine), layout(mine, "contents/010018E011D92000/romfs/a").keys)
    }

    @Test
    fun modsWithTheSameFolderNameStayApart() {
        assertEquals(
            listOf("60 fps - Mod/romfs/a", "30 fps - Mod/romfs/a"),
            layout("60 fps/Mod/romfs/a", "30 fps/Mod/romfs/a").values.toList()
        )
    }

    @Test
    fun namesCannotLeaveTheModFolder() {
        val names = arrayOf("../romfs/a", "Mod/romfs/../../../a", "/romfs/a", "Mod/romfs/", "Mod/romfs//a", "__MACOSX/Mod/romfs/._a")
        assertEquals(emptyMap<String, String>(), layout(*names))
        assertEquals("Archive/romfs/a", layout("Mod\\romfs\\a", "romfs/a").values.last())
        assertEquals("Mod/romfs/a", layout("Mod\\romfs\\a").values.single())
        assertEquals("What_ A_B/romfs/a", layout("What? A:B/romfs/a").values.single())
    }

    @Test
    fun installsAMod() {
        val progress = mutableListOf<Pair<Long, Long>>()
        val result = install(zip("Mod/romfs/a" to "one", "Mod/exefs/b" to "two", "Mod/readme.txt" to "text")) { done, total -> progress += done to total; false }
        assertEquals(RomMModInstaller.Result.Installed(listOf("Mod")), result)
        assertEquals(mapOf("Mod/romfs/a" to "one", "Mod/exefs/b" to "two"), installedFiles())
        assertEquals(6L to 6L, progress.last())
        assertEquals(listOf(titleId), modDir.parentFile!!.list()!!.toList())
        assertEquals(setOf(1L), installer.installed(listOf(file(1, "Mod.zip", size = zip("Mod/romfs/a" to "one", "Mod/exefs/b" to "two", "Mod/readme.txt" to "text").size.toLong()), file(2, "Other.zip"))))
    }

    @Test
    fun aNewerArchiveReplacesTheMod() {
        install(zip("Mod 1/romfs/a" to "one", "Mod 1/romfs/b" to "gone"))
        val newer = zip("Mod 2/romfs/a" to "two, and longer")
        assertEquals(emptySet<Long>(), installer.installed(listOf(file(1, "Mod.zip", size = newer.size.toLong()))))
        install(newer)
        assertEquals(mapOf("Mod 2/romfs/a" to "two, and longer"), installedFiles())
    }

    @Test
    fun neverReplacesAModTheUserInstalled() {
        File(modDir, "Mod/romfs/a").run { parentFile!!.mkdirs(); writeText("mine") }
        assertEquals(RomMModInstaller.Result.Installed(listOf("Mod (RomM)")), install(zip("Mod/romfs/a" to "other")))
        assertEquals(mapOf("Mod/romfs/a" to "mine", "Mod (RomM)/romfs/a" to "other"), installedFiles())
    }

    @Test
    fun saysWhenThereIsNoModInTheArchive() {
        assertEquals(RomMModInstaller.Result.NoMod, install(zip("readme.txt" to "text")))
        assertFalse(modDir.exists())
    }

    @Test
    fun checksTheFreeSpaceFirst() {
        val full = RomMModInstaller(modDir, titleId, freeSpace = { 2 })
        val archive = zip("Mod/romfs/a" to "three")
        val result = full.install(file(1, "Mod.zip", size = archive.size.toLong()), { archive.inputStream(it.toInt(), archive.size - it.toInt()) }) { _, _ -> false }
        assertEquals(RomMModInstaller.Result.NoSpace(5, 2), result)
        assertEquals(emptyMap<String, String>(), installedFiles())
    }

    @Test
    fun leavesNothingBehindWhenItIsCancelledOrFails() {
        install(zip("Mod/romfs/a" to "old"))
        val archive = zip("Mod/romfs/a" to "new", "Mod/romfs/b" to "new")
        assertEquals(RomMModInstaller.Result.Cancelled, install(archive) { _, _ -> true })
        archive[archive.size / 4] = (archive[archive.size / 4] + 1).toByte()
        assertThrows(IOException::class.java) { install(archive) }
        assertEquals(mapOf("Mod/romfs/a" to "old"), installedFiles())
        assertEquals(listOf(titleId), modDir.parentFile!!.list()!!.toList())
    }

    @Test
    fun removesWhatAnInterruptedInstallLeft() {
        val leftover = File(modDir.parentFile, "${RomMModInstaller.STAGING_PREFIX}7/Mod/romfs/a").apply { parentFile!!.mkdirs(); writeText("half") }
        installer.removeLeftovers()
        assertFalse(leftover.exists())
        assertEquals(emptyList<String>(), modDir.parentFile!!.list()!!.toList())
    }
}
