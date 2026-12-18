// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import io.github.theprismsystem.romm.RomMFile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.yuzu.yuzu_emu.model.Game

class RomMLibraryRulesTest {
    private fun file(id: Long, name: String, romId: Long = id, category: String? = null, romName: String? = null) =
        RomMFile(fileId = id, romId = romId, filename = name, sizeBytes = 1, platformSlug = "switch",
            category = category, romName = romName)

    @Test
    fun readsTheTitleIdFromTheFileName() {
        assertEquals("0100000000010000", RomMLibraryRules.titleIdFromFileName("Super Mario Odyssey [0100000000010000][v0].nsp"))
        assertEquals("01006F8002326000", RomMLibraryRules.titleIdFromFileName("Animal Crossing [01006f8002326000].xci"))
    }

    @Test
    fun ignoresFileNamesWithoutATitleId() {
        assertNull(RomMLibraryRules.titleIdFromFileName("Super Mario Odyssey.nsp"))
        assertNull(RomMLibraryRules.titleIdFromFileName("Game [v131072].nsp"))
        assertNull(RomMLibraryRules.titleIdFromFileName("Game [0100000000010000.nsp"))
        assertNull(RomMLibraryRules.titleIdFromFileName("Game [02000000000100000].nsp"))
    }

    @Test
    fun localGameHidesTheRomMCopy() {
        val local = Game(title = "Odyssey", path = "content://games/Odyssey.nsp", programId = 0x0100000000010000L.toString())
        val catalog = listOf(
            file(1, "Super Mario Odyssey [0100000000010000].nsp", romName = "Super Mario Odyssey"),
            file(2, "Zelda [01007EF00011E000].nsp", romName = "Zelda"),
        )

        val remote = RomMLibraryRules.remoteGames(listOf(local), catalog, emptyMap())
        assertEquals(listOf("romm://2/Zelda [01007EF00011E000].nsp"), remote.map { it.path })
        assertEquals("Zelda", remote.single().title)
        assertEquals("01007EF00011E000", remote.single().programIdHex)

        val links = RomMLibraryRules.links(catalog, emptyMap())
        assertEquals(1L, links["0100000000010000"]?.romId)
        assertEquals(2L, links["01007EF00011E000"]?.fileId)
    }

    @Test
    fun aTitleIdReadFromTheGameCountsLikeOneFromItsName() {
        val local = Game(title = "Odyssey", path = "content://games/Odyssey.nsp", programId = 0x0100000000010000L.toString())
        val catalog = listOf(file(1, "Super Mario Odyssey.nsp"))
        val read = mapOf(1L to "0100000000010000")
        assertEquals(emptyList<Game>(), RomMLibraryRules.remoteGames(listOf(local), catalog, read))
        assertEquals(1L, RomMLibraryRules.links(catalog, read)["0100000000010000"]?.romId)
    }

    @Test
    fun findsTheGameAShortcutOpens() {
        val local = "content://games/Odyssey.nsp"
        val catalog = listOf(
            file(1, "Super Mario Odyssey [0100000000010000].nsp", romName = "Super Mario Odyssey"),
            file(2, "What's #1? 100% (v1.2).nsp"),
        )
        val game = RomMLibraryRules.gameAt("romm://1/Super Mario Odyssey [0100000000010000].nsp", catalog, emptyMap())
        assertEquals("Super Mario Odyssey", game?.title)
        assertEquals("0100000000010000", game?.programIdHex)
        assertEquals(
            "0100000000020000",
            RomMLibraryRules.gameAt(catalog[1].path, catalog, mapOf(2L to "0100000000020000"))?.programIdHex,
        )
        assertNull(RomMLibraryRules.gameAt("romm://3/Gone.nsp", catalog, emptyMap()))
        assertNull(RomMLibraryRules.gameAt(local, catalog, emptyMap()))
    }

    @Test
    fun readsTheFileNameOfARomMPath() {
        assertEquals("Zelda [01007EF00011E000].nsp", RomMLibraryRules.fileName("romm://2/Zelda [01007EF00011E000].nsp"))
        assertEquals("What's #1? 100% (v1.2).nsp", RomMLibraryRules.fileName("romm://2/What's #1? 100% (v1.2).nsp"))
        assertNull(RomMLibraryRules.fileName("content://games/Odyssey.nsp"))
        assertNull(RomMLibraryRules.fileName("file:///sdcard/Odyssey.nsp"))
    }

    @Test
    fun romMGameWithoutATitleIdStaysListed() {
        val catalog = listOf(file(3, "Homebrew Thing (v1.2).nsp"))
        val remote = RomMLibraryRules.remoteGames(emptyList(), catalog, emptyMap())
        assertEquals("Homebrew Thing (v1.2)", remote.single().title)
        assertEquals("0", remote.single().programId)
        assertEquals(emptyMap<String, Any>(), RomMLibraryRules.links(catalog, emptyMap()))
    }

    @Test
    fun updateAndDlcFilesAreNotGames() {
        val files = listOf(
            file(1, "Game [0100000000010000].nsp", romId = 9),
            file(2, "Game [0100000000010800][v65536].nsp", romId = 9, category = "update"),
            file(3, "Game DLC [0100000000011001].nsp", romId = 9, category = "dlc"),
            file(4, "Manual.pdf", romId = 9),
            file(5, "Game [0100000000010000].nca", romId = 9),
        )
        assertEquals(listOf(1L), RomMLibraryRules.games(files).map { it.fileId })
    }

    @Test
    fun aGamesOwnIconIsUsedWithoutAskingForRomMsCover() {
        val own = byteArrayOf(1, 2)
        assertSame(own, RomMLibraryRules.iconOrCover(own) { throw AssertionError("asked for the cover") })
    }

    @Test
    fun aGameWithoutAReadableIconShowsRomMsCover() {
        val cover = byteArrayOf(3)
        assertSame(cover, RomMLibraryRules.iconOrCover(ByteArray(0)) { cover })
        assertEquals(0, RomMLibraryRules.iconOrCover(ByteArray(0)) { null }.size)
    }

    @Test
    fun aRomMGameIsPlayableWithoutAFileOnTheDevice() {
        assertTrue(RomMLibraryRules.isPlayable("romm://2/Zelda [01007EF00011E000].nsp") { throw AssertionError("asked the device") })
    }

    @Test
    fun aGameOnTheDeviceIsPlayableWhileItsFileIsThere() {
        assertTrue(RomMLibraryRules.isPlayable("content://games/Zelda.nsp") { true })
        assertFalse(RomMLibraryRules.isPlayable("content://games/Zelda.nsp") { false })
    }
}
