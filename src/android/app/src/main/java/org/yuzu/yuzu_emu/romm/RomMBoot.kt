// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import android.os.Handler
import android.os.Looper
import android.util.Log
import io.github.theprismsystem.romm.RomMManager
import io.github.theprismsystem.romm.sync.RomMSaveSync
import io.github.theprismsystem.romm.sync.SavePickerHost
import org.yuzu.yuzu_emu.NativeLibrary
import java.util.concurrent.CountDownLatch

/** RomM around a game session: saves and streaming before boot, the upload after. */
object RomMBoot {
    private const val TAG = "RomM"
    private val pickerHost = SavePickerHost { NativeLibrary.sEmulationActivity.get()?.supportFragmentManager }

    /**
     * Called on the emulation thread right before the game boots. Waits while RomM's saves for the
     * game come down (the player may be asked which to use) and a streamed game connects.
     */
    fun beforeBoot(gamePath: String) {
        if (!RomMManager.isInitialized || Looper.myLooper() == Looper.getMainLooper()) return
        val ready = CountDownLatch(1)
        Handler(Looper.getMainLooper()).post {
            val held = runCatching { RomMSaveSync.holdBoot(gamePath, pickerHost) { ready.countDown() } }
                .onFailure { Log.w(TAG, "Preparing RomM saves failed: ${it.message}") }
                .getOrDefault(false)
            if (!held) ready.countDown()
        }
        ready.await()
    }

    /** Called on the emulation thread once the game has stopped; uploads in the background. */
    fun afterExit(gamePath: String) {
        if (RomMManager.isInitialized) RomMSaveSync.afterExit(gamePath)
    }

    /** Whether the game's menu offers the RomM save picker. */
    fun canPick(gamePath: String): Boolean = RomMManager.isInitialized && RomMSaveSync.canPick(gamePath)

    fun openPicker(gamePath: String, host: SavePickerHost) = RomMSaveSync.openPicker(gamePath, host)
}
