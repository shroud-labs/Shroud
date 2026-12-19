package com.shroudlabs.shroud.engine.agent

import com.shroudlabs.shroud.core.domain.FileChange
import com.shroudlabs.shroud.core.domain.FileChangeKind
import java.io.File

/**
 * The text editor tool's file operations, confined to one checkout. Paths come from the model and
 * are untrusted: they must resolve inside [root] and stay out of [FORBIDDEN_DIRS]. Remembers each
 * file's original content so [changes] reports only real edits.
 */
internal class ProjectFiles(root: File) {
    private val root: File = root.canonicalFile
    private val originals = linkedMapOf<String, String?>()

    sealed interface Result {
        data class Ok(val output: String) : Result

        data class Error(val message: String) : Result
    }

    fun view(path: String, range: List<Int>?): Result {
        val file = resolve(path) ?: return outside(path)
        return when {
            file.isDirectory -> Result.Ok(listDirectory(file))
            !file.isFile -> Result.Error("File not found: $path")
            file.length() > MAX_FILE_BYTES -> Result.Error("$path is too large to open")
            else -> numbered(file.readText(), range)
        }
    }

    fun create(path: String, text: String): Result {
        val file = resolve(path) ?: return outside(path)
        if (file.isDirectory) return Result.Error("$path is a directory")
        if (text.length > MAX_FILE_BYTES) return Result.Error("File text is too large")
        remember(file)
        file.parentFile?.mkdirs()
        file.writeText(text)
        return Result.Ok("Created $path")
    }

    fun replace(path: String, old: String, new: String): Result {
        val file = existing(path) ?: return missing(path)
        val text = file.readText()
        if (old.isEmpty()) return Result.Error("old_str must not be empty")
        val first = text.indexOf(old)
        if (first < 0) return Result.Error("No match for old_str in $path. View the file and copy the text exactly.")
        if (text.indexOf(old, first + 1) >= 0) {
            return Result.Error("old_str matches more than once in $path. Include more surrounding lines.")
        }
        remember(file)
        file.writeText(text.replaceRange(first, first + old.length, new))
        return Result.Ok("Edited $path")
    }

    fun insert(path: String, afterLine: Int, insertText: String): Result {
        val file = existing(path) ?: return missing(path)
        val lines = file.readText().split('\n').toMutableList()
        if (afterLine !in 0..lines.size) return Result.Error("insert_line must be between 0 and ${lines.size}")
        remember(file)
        lines.addAll(afterLine, insertText.split('\n'))
        file.writeText(lines.joinToString("\n"))
        return Result.Ok("Inserted into $path after line $afterLine")
    }

    fun readText(path: String): String? = existing(path)?.takeIf { it.length() <= MAX_FILE_BYTES }?.readText()

    /** Files whose content differs from before the first edit, in first-touched order. */
    fun changes(): List<FileChange> = originals.mapNotNull { (path, before) ->
        val file = File(root, path)
        val after = if (file.isFile) file.readText() else null
        when {
            before == after -> null
            before == null -> FileChange(path, FileChangeKind.Added)
            after == null -> FileChange(path, FileChangeKind.Deleted)
            else -> FileChange(path, FileChangeKind.Modified)
        }
    }

    /** Canonical file for [path] inside the root, or null when it escapes or hits a forbidden dir. */
    fun resolve(path: String): File? {
        val trimmed = path.trim().removePrefix("./")
        if (trimmed.isEmpty() || '\u0000' in trimmed || '%' in trimmed) return null
        val candidate = File(trimmed).let { if (it.isAbsolute) it else File(root, trimmed) }.canonicalFile
        if (candidate != root && !candidate.path.startsWith(root.path + File.separator)) return null
        val relative = relative(candidate)
        if (relative.split('/').any { it in FORBIDDEN_DIRS }) return null
        return candidate
    }

    fun relative(file: File): String = file.canonicalFile.relativeTo(root).invariantSeparatorsPath

    private fun existing(path: String): File? = resolve(path)?.takeIf { it.isFile }

    private fun remember(file: File) {
        val key = relative(file)
        if (key !in originals) originals[key] = if (file.isFile) file.readText() else null
    }

    private fun listDirectory(dir: File): String {
        val entries = dir.walkTopDown()
            .maxDepth(2)
            .onEnter { it == dir || it.name !in FORBIDDEN_DIRS }
            .filter { it != dir && it.name !in FORBIDDEN_DIRS }
            .take(MAX_LISTING)
            .map { relative(it) + if (it.isDirectory) "/" else "" }
            .sorted()
            .toList()
        return entries.joinToString("\n").ifEmpty { "(empty directory)" }
    }

    private fun numbered(text: String, range: List<Int>?): Result {
        val lines = text.split('\n')
        val (from, to) = when {
            range == null -> 1 to lines.size
            range.size != 2 -> return Result.Error("view_range needs two numbers")
            else -> range[0] to if (range[1] == -1) lines.size else range[1]
        }
        if (from < 1 || to < from || from > lines.size) return Result.Error("view_range out of bounds (file has ${lines.size} lines)")
        val shown = (from..minOf(to, lines.size)).joinToString("\n") { "$it\t${lines[it - 1]}" }
        return Result.Ok(shown)
    }

    private fun outside(path: String) = Result.Error("$path is outside the project or not editable")

    private fun missing(path: String) =
        if (resolve(path) == null) outside(path) else Result.Error("File not found: $path. Use create for new files.")

    companion object {
        const val MAX_FILE_BYTES = 256 * 1024
        private const val MAX_LISTING = 500
        val FORBIDDEN_DIRS = setOf(".git", ".gradle", ".idea", ".kotlin", "build", "xcuserdata", "DerivedData", "Pods")
    }
}
