// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import android.content.Context
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import io.github.theprismsystem.romm.RomMFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.yuzu.yuzu_emu.R
import org.yuzu.yuzu_emu.adapters.AbstractDiffAdapter
import org.yuzu.yuzu_emu.databinding.ListItemRommModBinding
import org.yuzu.yuzu_emu.fragments.MessageDialogFragment
import org.yuzu.yuzu_emu.fragments.ProgressDialogFragment
import org.yuzu.yuzu_emu.model.AddonViewModel
import org.yuzu.yuzu_emu.model.Game
import org.yuzu.yuzu_emu.utils.Log
import org.yuzu.yuzu_emu.utils.collect
import org.yuzu.yuzu_emu.viewholder.AbstractViewHolder
import java.io.IOException

/** Lists RomM's mods for a game under its installed add-ons. Tapping one installs it. */
class RomMModsSection(
    private val fragment: Fragment,
    private val game: Game,
    private val addonViewModel: AddonViewModel,
) {
    val adapter = ModAdapter()

    /** Keeps the list up to date while the Add-ons screen is shown. */
    fun watch(owner: LifecycleOwner) {
        addonViewModel.addonList.collect(owner) { refresh(owner) }
        RomMMods.installs.collect(owner) { refresh(owner) }
    }

    private fun refresh(owner: LifecycleOwner) {
        owner.lifecycleScope.launch {
            adapter.submitList(withContext(Dispatchers.IO) { RomMMods.available(game) })
        }
    }

    private fun install(file: RomMFile) {
        val activity = fragment.requireActivity()
        val problem = when {
            !RomMMods.canInstall(game) -> activity.getString(R.string.romm_mod_linked_folder)
            !RomMModRules.canUnpack(file) -> activity.getString(R.string.romm_mod_only_zip)
            else -> null
        }
        if (problem != null) {
            failed(activity, problem).show(fragment.parentFragmentManager, MessageDialogFragment.TAG)
            return
        }
        ProgressDialogFragment.newInstance(activity, R.string.romm_mod_installing, true) { progress, message ->
            message(RomMModRules.title(file))
            try {
                when (val result = RomMMods.install(game, file) { done, total -> progress(total, done) }) {
                    is RomMModInstaller.Result.Installed -> {
                        addonViewModel.persistAddonStates()
                        addonViewModel.refreshAddons(force = true)
                        val text = if (result.folders.size == 1) R.string.romm_mod_installed else R.string.romm_mods_installed
                        activity.getString(text, result.folders.joinToString())
                    }
                    is RomMModInstaller.Result.NoSpace ->
                        failed(activity, activity.getString(R.string.romm_mod_no_space, size(activity, result.needed), size(activity, result.free)))
                    RomMModInstaller.Result.NoMod -> failed(activity, activity.getString(R.string.romm_mod_nothing_to_install))
                    RomMModInstaller.Result.Cancelled -> activity.getString(R.string.romm_mod_cancelled)
                }
            } catch (e: IOException) {
                Log.error("[RomM] Installing a mod failed: $e")
                failed(activity, activity.getString(R.string.romm_mod_download_failed, e.message.orEmpty()))
            }
        }.show(fragment.parentFragmentManager, ProgressDialogFragment.TAG)
    }

    private fun failed(activity: FragmentActivity, reason: String) =
        MessageDialogFragment.newInstance(activity, titleId = R.string.romm_mod_failed, descriptionString = reason)

    private fun size(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

    inner class ModAdapter : AbstractDiffAdapter<RomMFile, ModViewHolder>(exact = false) {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
            ModViewHolder(ListItemRommModBinding.inflate(LayoutInflater.from(parent.context), parent, false))
    }

    inner class ModViewHolder(private val binding: ListItemRommModBinding) : AbstractViewHolder<RomMFile>(binding) {
        override fun bind(model: RomMFile) {
            val context = binding.root.context
            val canUnpack = RomMModRules.canUnpack(model)
            binding.title.text = RomMModRules.title(model)
            binding.status.text =
                if (canUnpack) context.getString(R.string.romm_mod_available, size(context, model.sizeBytes))
                else context.getString(R.string.romm_mod_only_zip)
            binding.icon.isVisible = canUnpack
            binding.card.setOnClickListener { install(model) }
        }
    }
}
