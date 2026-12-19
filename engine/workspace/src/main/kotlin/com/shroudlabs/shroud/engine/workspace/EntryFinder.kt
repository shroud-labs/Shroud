package com.shroudlabs.shroud.engine.workspace

import java.io.File

/** A compiled top-level `@Composable fun X()`: JVM class (file facade) and method name. */
data class EntryPoint(val className: String, val methodName: String)

sealed interface EntryResult {
    data class Found(val entry: EntryPoint, val source: Source) : EntryResult

    data class NotFound(val detail: String) : EntryResult

    enum class Source { ShroudYaml, MainActivity }
}

/**
 * Finds the composable Shroud runs embedded: `entry:` in `shroud.yaml` (fully qualified, e.g.
 * `com.example.App`), else the call inside `setContent { … }` of the app's Activity. The function
 * must be a parameterless top-level composable in `commonMain` or `androidMain`.
 */
object EntryFinder {
    private val YAML_ENTRY = Regex("""(?m)^entry:\s*["']?([\w.]+)["']?\s*(#.*)?$""")
    // ART's ICU regex needs `}` escaped where the JVM doesn't.
    private val SET_CONTENT = Regex("""setContent\s*\{\s*([\w.]+)\s*\(\s*\)\s*\}""")
    private val PACKAGE = Regex("""(?m)^\s*package\s+([\w.]+)""")
    private val JVM_NAME = Regex("""@file:JvmName\(\s*"([^"]+)"\s*\)""")
    private val SKIPPED_DIRS = setOf("build", ".git", ".gradle", ".idea", ".kotlin")

    fun find(checkout: File): EntryResult {
        val sources = kotlinFiles(checkout)
        val yaml = File(checkout, "shroud.yaml").takeIf { it.isFile }?.readText()
        yaml?.let { YAML_ENTRY.find(it) }?.let { match ->
            val name = match.groupValues[1]
            return locate(name, sources, checkout, EntryResult.Source.ShroudYaml)
                ?: EntryResult.NotFound("shroud.yaml names $name, but no parameterless top-level fun ${name.substringAfterLast('.')}() was found")
        }
        for (file in sources) {
            val text = file.readText()
            val call = SET_CONTENT.find(text)?.groupValues?.get(1) ?: continue
            val name = qualify(call, text)
            return locate(name, sources, checkout, EntryResult.Source.MainActivity)
                ?: EntryResult.NotFound("setContent calls $call(), but no parameterless top-level fun $call() was found in commonMain or androidMain")
        }
        return EntryResult.NotFound("no `entry:` in shroud.yaml and no setContent { App() } call")
    }

    private fun qualify(call: String, text: String): String {
        if ('.' in call) return call
        Regex("""(?m)^\s*import\s+((?:[\w.]+\.)?$call)\s*$""").find(text)?.let { return it.groupValues[1] }
        val pkg = PACKAGE.find(text)?.groupValues?.get(1)
        return if (pkg == null) call else "$pkg.$call"
    }

    private fun locate(qualified: String, sources: List<File>, checkout: File, source: EntryResult.Source): EntryResult.Found? {
        val pkg = qualified.substringBeforeLast('.', missingDelimiterValue = "")
        val name = qualified.substringAfterLast('.')
        // Annotations may share the line: `@Composable fun MainView() = App()`.
        val declaration = Regex("""(?m)^(?:@[\w.]+(?:\([^)]*\))?\s+)*(?:public\s+)?fun\s+${Regex.escape(name)}\s*\(\s*\)""")
        val file = sources.filter { it.isShared(checkout) }.firstOrNull { f ->
            val text = f.readText()
            PACKAGE.find(text)?.groupValues?.get(1).orEmpty() == pkg && declaration.containsMatchIn(text)
        } ?: return null
        val facade = JVM_NAME.find(file.readText())?.groupValues?.get(1) ?: facadeName(file.name)
        val className = if (pkg.isEmpty()) facade else "$pkg.$facade"
        return EntryResult.Found(EntryPoint(className, name), source)
    }

    /** Kotlin's file facade name: `App.kt` → `AppKt`, `App.android.kt` → `App_androidKt`. */
    internal fun facadeName(fileName: String): String {
        val base = fileName.removeSuffix(".kt").replace(Regex("[^A-Za-z0-9_]"), "_")
        return base.replaceFirstChar { it.uppercaseChar() } + "Kt"
    }

    private fun File.isShared(checkout: File): Boolean {
        val parts = relativeTo(checkout).invariantSeparatorsPath.split('/')
        return "commonMain" in parts || "androidMain" in parts
    }

    private fun kotlinFiles(root: File): List<File> = root.walkTopDown()
        .onEnter { it == root || it.name !in SKIPPED_DIRS }
        .filter { it.isFile && it.extension == "kt" }
        .sortedBy { it.path }
        .toList()
}
