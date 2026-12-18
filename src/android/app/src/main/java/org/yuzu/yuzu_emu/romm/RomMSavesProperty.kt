// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import androidx.fragment.app.Fragment
import io.github.theprismsystem.romm.sync.SavePickerHost
import org.yuzu.yuzu_emu.model.Game
import org.yuzu.yuzu_emu.model.SubmenuProperty

/** The "RomM saves" entry of a game's properties, for games whose saves sync with RomM. */
object RomMSavesProperty {
    fun create(fragment: Fragment, game: Game): SubmenuProperty? {
        if (!RomMBoot.canPick(game.path)) return null
        val host = SavePickerHost { fragment.activity?.takeUnless { it.isFinishing }?.supportFragmentManager }
        return SubmenuProperty(
            io.github.theprismsystem.romm.R.string.romm_saves_menu,
            io.github.theprismsystem.romm.R.string.romm_saves_menu_description,
            io.github.theprismsystem.romm.R.drawable.romm_ic_cloud,
            action = { RomMBoot.openPicker(game.path, host) },
        )
    }
}
