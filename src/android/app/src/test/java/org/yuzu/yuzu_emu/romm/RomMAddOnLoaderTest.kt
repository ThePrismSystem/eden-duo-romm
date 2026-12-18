// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import org.junit.Assert.assertEquals
import org.junit.Test

class RomMAddOnLoaderTest {
    private val added = mutableListOf<String>()
    private val seen = mutableListOf<RomMAddOnLoader.State>()

    private fun loader(reachable: Boolean = true): RomMAddOnLoader {
        lateinit var loader: RomMAddOnLoader
        loader = RomMAddOnLoader(connect = { seen += loader.state.value; reachable }) {
            seen += loader.state.value
            added += it
        }
        return loader
    }

    @Test
    fun saysHowFarItIsWhileAddingAndNothingOnceDone() {
        val loader = loader()
        loader.load(listOf("a", "b"))

        assertEquals(listOf("a", "b"), added)
        assertEquals(
            listOf(
                RomMAddOnLoader.State.Loading(0, 2),
                RomMAddOnLoader.State.Loading(0, 2),
                RomMAddOnLoader.State.Loading(1, 2),
            ),
            seen,
        )
        assertEquals(RomMAddOnLoader.State.Idle, loader.state.value)
    }

    @Test
    fun addsAFileOnceUntilEdenForgetsIt() {
        val loader = loader()
        loader.load(listOf("a"))
        loader.load(listOf("a", "b"))
        assertEquals(listOf("a", "b"), added)

        loader.forget()
        loader.load(listOf("a"))
        assertEquals(listOf("a", "b", "a"), added)
    }

    @Test
    fun saysWhenRomMIsUnreachableAndTriesAgainNextTime() {
        val loader = loader(reachable = false)
        loader.load(listOf("a"))
        assertEquals(RomMAddOnLoader.State.Unreachable, loader.state.value)
        assertEquals(emptyList<String>(), added)

        loader.load(emptyList())
        assertEquals(RomMAddOnLoader.State.Idle, loader.state.value)
    }

    @Test
    fun openingAnotherGameStopsTheOneBeforeIt() {
        lateinit var loader: RomMAddOnLoader
        loader = RomMAddOnLoader(connect = { true }) {
            added += it
            if (it == "a1") loader.load(listOf("b1"))
        }
        loader.load(listOf("a1", "a2"))

        assertEquals(listOf("a1", "b1"), added)
        assertEquals(RomMAddOnLoader.State.Idle, loader.state.value)
    }

    @Test
    fun aFileThatCannotBeAddedDoesNotStopTheRest() {
        val loader = RomMAddOnLoader(connect = { true }) {
            if (it == "broken") throw IllegalStateException("unreadable")
            added += it
        }
        loader.load(listOf("broken", "a"))

        assertEquals(listOf("a"), added)
        assertEquals(RomMAddOnLoader.State.Idle, loader.state.value)
    }
}
