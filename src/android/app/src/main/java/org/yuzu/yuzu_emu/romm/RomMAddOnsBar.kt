// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import android.content.Context
import android.util.AttributeSet
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.yuzu.yuzu_emu.R

/** Says on the Add-ons screen that RomM's updates and DLC are still loading, or can't be reached. */
class RomMAddOnsBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : LinearLayout(context, attrs) {
    private val label = TextView(context).apply {
        setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
    }
    private val bar = LinearProgressIndicator(context).apply { isIndeterminate = true }
    private var watching: Job? = null

    init {
        orientation = VERTICAL
        val padding = (PADDING_DP * resources.displayMetrics.density).toInt()
        setPadding(padding, padding, padding, padding)
        addView(label)
        addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = padding / 2 })
        isVisible = false
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val owner = findViewTreeLifecycleOwner() ?: return
        watching = owner.lifecycleScope.launch {
            owner.repeatOnLifecycle(Lifecycle.State.STARTED) { RomMAddOns.state.collect(::show) }
        }
    }

    override fun onDetachedFromWindow() {
        watching?.cancel()
        watching = null
        super.onDetachedFromWindow()
    }

    private fun show(state: RomMAddOnLoader.State) {
        isVisible = state != RomMAddOnLoader.State.Idle
        bar.isVisible = state is RomMAddOnLoader.State.Loading
        label.text = when (state) {
            is RomMAddOnLoader.State.Loading ->
                context.getString(R.string.romm_addons_loading, state.done + 1, state.total)
            RomMAddOnLoader.State.Unreachable -> context.getString(R.string.romm_addons_unreachable)
            RomMAddOnLoader.State.Idle -> ""
        }
    }

    private companion object {
        const val PADDING_DP = 16
    }
}
