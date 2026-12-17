// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import io.github.theprismsystem.romm.RomMFile
import org.junit.Assert.assertEquals
import org.junit.Test

class RomMAddOnsTest {
    private fun file(id: Long, name: String, romId: Long, category: String?) =
        RomMFile(fileId = id, romId = romId, filename = name, sizeBytes = 1, platformSlug = "switch", category = category)

    @Test
    fun addOnsAreTheGamesUpdateAndDlcFiles() {
        val files = listOf(
            file(1, "Game [0100000000010000].nsp", 9, null),
            file(2, "Game [0100000000010800][v65536].nsp", 9, "update"),
            file(3, "Game [0100000000010800][v131072].nsp", 9, "update"),
            file(4, "Game DLC [0100000000011001].nsp", 9, "dlc"),
            file(5, "Manual.pdf", 9, "manual"),
            file(6, "Other Update [0100000000020800].nsp", 10, "update"),
            file(7, "Notes.txt", 9, "update"),
        )
        assertEquals(listOf(2L, 3L, 4L), RomMAddOnRules.addOns(files, romId = 9).map { it.fileId })
    }
}
