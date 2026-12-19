// SPDX-FileCopyrightText: Copyright 2026 Eden Duo RomM contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package org.yuzu.yuzu_emu.romm

import io.github.theprismsystem.romm.RemoteZip
import io.github.theprismsystem.romm.RomMFile
import io.github.theprismsystem.romm.RomMPaths
import io.github.theprismsystem.romm.sync.SaveSets
import org.yuzu.yuzu_emu.utils.AddonUtil
import java.io.File
import java.io.IOException
import java.io.InputStream

object RomMModRules {
    /** RomM's categories for files that change a game. */
    private val CATEGORIES = setOf("mod", "hack", "translation")
    private val ARCHIVES = setOf("zip", "7z", "rar")
    private val UNPACKABLE = setOf("zip")

    /** Folders around mods that say where they go on a console. */
    private val CONSOLE_FOLDERS = setOf("atmosphere", "contents", "mods", "load", "sdmc")
    private const val MAC_METADATA = "__MACOSX"
    private val TITLE_ID = Regex("[0-9A-Fa-f]{16}")
    private val NOT_IN_FILE_NAMES = Regex("""[\\/:*?"<>|\p{Cntrl}]""")

    /** The mod archives of a RomM game. */
    fun mods(files: List<RomMFile>, romId: Long): List<RomMFile> =
        files.filter { it.romId == romId && it.category in CATEGORIES && RomMPaths.hasExtension(it.filename, ARCHIVES) }

    fun canUnpack(file: RomMFile): Boolean = RomMPaths.hasExtension(file.filename, UNPACKABLE)

    fun title(file: RomMFile): String = file.filename.substringBeforeLast('.')

    /**
     * Where the files of an archive go in the game's mod folder, by their names in the archive. A mod
     * is a folder with one of the folders that Eden reads, such as romfs. Everything else is left
     * out, and so are mods for other games.
     */
    fun layout(names: List<String>, titleId: String, archive: String): Map<String, String> {
        val files = names.mapNotNull { name ->
            val path = name.replace('\\', '/')
            val parts = path.split('/')
            val content = parts.indexOfFirst { it.lowercase() in AddonUtil.validAddonDirectories }
            val around = parts.take(maxOf(content, 0))
            val usable = content in 0 until parts.lastIndex && SaveSets.isSafeRelative(path) && MAC_METADATA !in around &&
                around.none { TITLE_ID.matches(it) && !it.equals(titleId, ignoreCase = true) }
            if (usable) Triple(name, around, listOf(parts[content].lowercase()) + parts.drop(content + 1)) else null
        }
        val folders = folderNames(files.map { it.second }.distinct(), archive)
        return files.associate { (name, around, inside) -> name to "${folders.getValue(around)}/${inside.joinToString("/")}" }
    }

    private fun folderNames(mods: List<List<String>>, archive: String): Map<List<String>, String> {
        fun own(mod: List<String>) = mod.filterNot { TITLE_ID.matches(it) || it.lowercase() in CONSOLE_FOLDERS }
        val shared = mods.groupBy { own(it).lastOrNull() }.filterValues { it.size > 1 }.keys
        return mods.associateWith { mod ->
            val names = own(mod)
            val name = if (names.lastOrNull() in shared) names.joinToString(" - ") else names.lastOrNull()
            name.orEmpty().ifEmpty { archive }.replace(NOT_IN_FILE_NAMES, "_").trim().trimEnd('.')
        }
    }
}

/**
 * Installs mods from RomM in [modDir], the folder Eden reads a game's mods from. A mod is unpacked
 * next to it first, so Eden never sees half a mod.
 */
class RomMModInstaller(
    private val modDir: File,
    private val titleId: String,
    private val freeSpace: () -> Long = { generateSequence(modDir) { it.parentFile }.first { it.exists() }.usableSpace },
) {
    sealed interface Result {
        data class Installed(val folders: List<String>) : Result
        data class NoSpace(val needed: Long, val free: Long) : Result
        data object NoMod : Result
        data object Cancelled : Result
    }

    /** Which of these files are installed in the version RomM has. */
    fun installed(files: List<RomMFile>): Set<Long> {
        val markers = folders().mapNotNull(::marker).toSet()
        return files.filter { markerFor(it) in markers }.map { it.fileId }.toSet()
    }

    /**
     * Downloads and unpacks a mod archive. [open] starts the download at an offset, and [progress]
     * gets the bytes written and their total, and returns whether to stop.
     */
    fun install(file: RomMFile, open: (Long) -> InputStream, progress: (done: Long, total: Long) -> Boolean): Result {
        var done = 0L
        var total = 0L
        fun report() {
            if (progress(done, total)) throw Stopped()
        }

        val staging = File(modDir.parentFile, "$STAGING_PREFIX${file.fileId}")
        try {
            val zip = RemoteZip(file.sizeBytes) { offset ->
                report() // also before each new attempt when the server can't be reached
                open(offset)
            }
            val entries = zip.entries().filterNot { it.isDirectory }
            val layout = RomMModRules.layout(entries.map { it.name }, titleId, RomMModRules.title(file))
            val wanted = entries.filter { it.name in layout }
            if (wanted.isEmpty()) return Result.NoMod
            total = wanted.sumOf { it.size }
            val free = freeSpace()
            if (free < total) return Result.NoSpace(total, free)

            staging.deleteRecursively()
            zip.extract(wanted.associateWith { File(staging, layout.getValue(it.name)) }) { written ->
                done = written
                report()
            }
            return Result.Installed(putInPlace(staging, file))
        } catch (_: Stopped) {
            return Result.Cancelled
        } finally {
            staging.deleteRecursively()
        }
    }

    /** Deletes what an install left when the app was closed during it. */
    fun removeLeftovers() {
        modDir.parentFile?.listFiles { file -> file.name.startsWith(STAGING_PREFIX) }?.forEach { it.deleteRecursively() }
    }

    private fun putInPlace(staging: File, file: RomMFile): List<String> {
        val mods = staging.listFiles().orEmpty().sortedBy { it.name }
        mods.forEach { File(it, MARKER).writeText(markerFor(file)) }
        folders().filter { marker(it)?.substringBefore(' ') == file.fileId.toString() }.forEach { it.deleteRecursively() }
        modDir.mkdirs()
        return mods.map { mod ->
            // The player may have installed a mod with this name by hand.
            val target = generateSequence(0) { it + 1 }
                .map { File(modDir, mod.name + if (it == 0) "" else if (it == 1) " (RomM)" else " (RomM $it)") }
                .first { !it.exists() }
            if (!mod.renameTo(target)) throw IOException("Could not move the mod to ${target.path}")
            target.name
        }
    }

    private fun folders(): List<File> = modDir.listFiles { file -> file.isDirectory }.orEmpty().toList()

    private fun marker(folder: File): String? = File(folder, MARKER).takeIf { it.isFile }?.readText()

    private fun markerFor(file: RomMFile) = "${file.fileId} ${file.sizeBytes}"

    private class Stopped : RuntimeException()

    companion object {
        /** In a mod's folder: which file on RomM it came from. */
        const val MARKER = ".romm-mod"
        const val STAGING_PREFIX = ".romm-mod-"
    }
}
