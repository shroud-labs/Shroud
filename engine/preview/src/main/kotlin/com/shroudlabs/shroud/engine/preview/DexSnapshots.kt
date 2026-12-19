package com.shroudlabs.shroud.engine.preview

import com.shroudlabs.shroud.engine.workspace.EntryPoint
import java.io.File
import java.io.IOException

/**
 * Copies of the dex the preview runs, so a later compile (which replaces its cache entries) can't
 * pull files out from under it. `staged` is the build being tried; `good` is the last one that
 * drew a frame and stayed up, and is what the preview falls back to.
 */
internal class DexSnapshots(private val dir: File) {
    /** [resources]: the app's run-time files (null if none); [providers]: library ContentProviders to start. */
    class Snapshot(val dexFiles: List<File>, val entry: EntryPoint, val resources: File?, val providers: List<String>)

    fun stage(dexFiles: List<File>, entry: EntryPoint, resources: File? = null, providers: List<String> = emptyList()): Snapshot {
        val tmp = File(dir, "staged.tmp").apply { deleteRecursively() }
        tmp.mkdirs()
        dexFiles.forEachIndexed { i, f -> f.copyTo(File(tmp, "%03d.dex".format(i))) }
        File(tmp, ENTRY).writeText("${entry.className}\n${entry.methodName}\n")
        File(tmp, PROVIDERS).writeText(providers.joinToString("") { "$it\n" })
        resources?.takeIf { it.isDirectory }?.let { ensure(it.copyRecursively(File(tmp, RESOURCES))) { "could not copy $it" } }
        val staged = File(dir, STAGED).apply { deleteRecursively() }
        ensure(tmp.renameTo(staged)) { "could not stage dex in $staged" }
        return read(staged)!!
    }

    /** Makes the staged build the fallback. No-op when nothing is staged. */
    fun promote() {
        val staged = File(dir, STAGED).takeIf { it.isDirectory } ?: return
        val good = File(dir, GOOD)
        val old = File(dir, "good.old").apply { deleteRecursively() }
        if (good.exists()) ensure(good.renameTo(old)) { "could not retire $good" }
        ensure(staged.renameTo(good)) { "could not promote $staged" }
        old.deleteRecursively()
    }

    fun staged(): Snapshot? = read(File(dir, STAGED))

    fun good(): Snapshot? = read(File(dir, GOOD))

    private fun read(folder: File): Snapshot? {
        val entry = File(folder, ENTRY).takeIf { it.isFile }?.readLines() ?: return null
        val dex = folder.listFiles { f -> f.extension == "dex" }.orEmpty().sortedBy { it.name }
        if (entry.size < 2 || dex.isEmpty()) return null
        val providers = File(folder, PROVIDERS).takeIf { it.isFile }?.readLines()?.filter { it.isNotBlank() }.orEmpty()
        return Snapshot(dex, EntryPoint(entry[0], entry[1]), File(folder, RESOURCES).takeIf { it.isDirectory }, providers)
    }

    private companion object {
        const val STAGED = "staged"
        const val GOOD = "good"
        const val ENTRY = "entry.txt"
        const val PROVIDERS = "providers.txt"
        const val RESOURCES = "resources"
    }
}

private inline fun ensure(ok: Boolean, message: () -> String) {
    if (!ok) throw IOException(message())
}
