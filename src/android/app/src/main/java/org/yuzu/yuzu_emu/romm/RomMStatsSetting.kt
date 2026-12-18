// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import androidx.core.content.edit
import androidx.preference.PreferenceManager
import io.github.theprismsystem.romm.RomMNative
import io.github.theprismsystem.romm.RomMManager
import org.yuzu.yuzu_emu.YuzuApplication
import org.yuzu.yuzu_emu.features.settings.model.AbstractBooleanSetting
import org.yuzu.yuzu_emu.features.settings.model.view.SwitchSetting

/** "Show RomM Streaming Stats": the stats overlay also shows RomM's streaming panel. */
object RomMStatsSetting : AbstractBooleanSetting {
    override val key = "romm_streaming_stats"
    override val defaultValue = false
    override val isRuntimeModifiable = true
    override val pairedSettingKey = ""
    override val isSwitchable = false
    override var global = true
    override val isSaveable = true

    private val prefs get() = PreferenceManager.getDefaultSharedPreferences(YuzuApplication.appContext)

    override fun getBoolean(needsGlobal: Boolean): Boolean = prefs.getBoolean(key, defaultValue)

    override fun setBoolean(value: Boolean) = prefs.edit { putBoolean(key, value) }

    override fun getValueAsString(needsGlobal: Boolean): String = getBoolean(needsGlobal).toString()

    override fun reset() = setBoolean(defaultValue)

    fun item() = SwitchSetting(
        this,
        titleId = io.github.theprismsystem.romm.R.string.romm_streaming_stats,
        descriptionId = io.github.theprismsystem.romm.R.string.romm_streaming_stats_description,
    )

    /** Adds the streaming panel's lines to the stats overlay text while a RomM game plays. */
    fun appendTo(text: StringBuilder) {
        if (!getBoolean() || !RomMManager.isInitialized) return
        val panel = runCatching { RomMNative.streamingPanel() }.getOrNull() ?: return
        if (text.isNotEmpty()) text.append('\n')
        text.append(panel)
    }
}
