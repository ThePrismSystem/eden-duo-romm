// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class EdenSaveRulesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val titleId = "0100000000010000"

    @Test
    fun archiveNamesStartWithTheTitleId() {
        val saveDir = File(temp.newFolder("user"), titleId).apply { mkdirs() }
        File(saveDir, "save.bin").writeText("a")
        File(saveDir, "slots/1.dat").apply { parentFile!!.mkdirs() }.writeText("b")

        val members = EdenSaveRules.members(saveDir, titleId)

        assertEquals(listOf("$titleId/save.bin", "$titleId/slots/1.dat"), members.map { it.name })
        assertEquals("b", members[1].file.readText())
        assertEquals(emptyList<Any>(), EdenSaveRules.members(File(temp.root, "missing"), titleId))
    }

    @Test
    fun acceptsOnlyThisGamesEntries() {
        assertTrue(EdenSaveRules.accepts(titleId, "$titleId/save.bin"))
        assertTrue(EdenSaveRules.accepts(titleId, "$titleId/slots/1.dat"))
        assertFalse(EdenSaveRules.accepts(titleId, "$titleId/"))
        assertFalse(EdenSaveRules.accepts(titleId, "0100000000020000/save.bin"))
        assertFalse(EdenSaveRules.accepts(titleId, "$titleId/../0100000000020000/save.bin"))
        assertFalse(EdenSaveRules.accepts(titleId, "/$titleId/save.bin"))
        assertFalse(EdenSaveRules.accepts(titleId, "save.bin"))
    }

    @Test
    fun theSaveFileIsNamedAfterTheTitleId() {
        assertEquals("$titleId.zip", EdenSaveRules.saveFileName(titleId))
    }
}
