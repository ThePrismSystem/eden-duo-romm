// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Adds a game's RomM updates and DLC to Eden's content for the Add-ons screen. Each file is opened
 * over the network, which takes seconds for a game with several, so [state] says how far it is.
 */
class RomMAddOnLoader(private val connect: () -> Boolean, private val add: (String) -> Unit) {
    sealed interface State {
        data object Idle : State
        data class Loading(val done: Int, val total: Int) : State
        data object Unreachable : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    private val latest = AtomicInteger()
    @Volatile private var added: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Adds the files Eden doesn't have yet; a later call for another game stops this one. Blocking. */
    fun load(paths: List<String>) {
        val mine = latest.incrementAndGet()
        fun show(state: State) {
            if (latest.get() == mine) _state.value = state
        }

        val missing = paths.filter { it !in added }
        if (missing.isEmpty()) return show(State.Idle)
        show(State.Loading(0, missing.size))
        if (!connect()) return show(State.Unreachable)
        missing.forEachIndexed { index, path ->
            if (latest.get() != mine) return
            show(State.Loading(index, missing.size))
            val known = added // forget() while this file is being added must not count it
            runCatching { add(path) }.onSuccess { known.add(path) }
        }
        show(State.Idle)
    }

    /** Eden cleared its content, so every file has to be added again. */
    fun forget() {
        added = ConcurrentHashMap.newKeySet()
    }
}
