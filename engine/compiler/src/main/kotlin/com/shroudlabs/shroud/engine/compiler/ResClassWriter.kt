package com.shroudlabs.shroud.engine.compiler

/**
 * Writes the `Res` object with the same public shape as the Gradle plugin's output: nested
 * `drawable`/`string`/`array`/`plurals`/`font` objects and top-level extension properties
 * (`Res.drawable.logo`), so app code imports `<package>.Res` and `<package>.logo` as usual.
 */
internal object ResClassWriter {
    private val KEYWORDS = setOf(
        "as", "break", "class", "continue", "do", "else", "false", "for", "fun", "if", "in", "interface", "is",
        "null", "object", "package", "return", "super", "this", "throw", "true", "try", "typealias", "typeof",
        "val", "var", "when", "while",
    )

    private class Accessor(val group: String, val kotlinClass: String, val name: String, val id: String, val items: List<ResourceFile>)

    fun write(config: ResClassConfig, prefix: String, files: List<ResourceFile>): String {
        val visibility = if (config.isPublic) "public" else "internal"
        val res = config.className
        val accessors = accessors(files)
        return buildString {
            appendLine("@file:OptIn(InternalResourceApi::class, ExperimentalResourceApi::class)")
            appendLine("@file:Suppress(\"RedundantVisibilityModifier\", \"ObjectPropertyName\", \"ktlint\")")
            appendLine()
            appendLine("package ${config.packageName}")
            appendLine()
            IMPORTS.forEach { appendLine("import org.jetbrains.compose.resources.$it") }
            appendLine()
            appendLine("private const val MD: String = \"$prefix\"")
            appendLine()
            appendLine("$visibility object $res {")
            appendLine("    public suspend fun readBytes(path: String): ByteArray = readResourceBytes(MD + path)")
            appendLine()
            appendLine("    public fun getUri(path: String): String = getResourceUri(MD + path)")
            GROUPS.forEach { (group, _) -> appendLine("\n    public object $group") }
            appendLine("}")
            for ((group, kotlinClass) in GROUPS) {
                val inGroup = accessors.filter { it.group == group }
                appendLine()
                appendLine("private object ${holder(res, group)} {")
                inGroup.forEach { a -> appendLine("    val ${a.name}: $kotlinClass by lazy { ${construct(a)} }") }
                appendLine("}")
                inGroup.forEach { a ->
                    appendLine()
                    appendLine("$visibility val $res.$group.${a.name}: $kotlinClass")
                    appendLine("    get() = ${holder(res, group)}.${a.name}")
                }
                appendLine()
                appendLine("$visibility val $res.all${allName(group)}: Map<String, $kotlinClass>")
                append("    get() = mapOf(")
                append(inGroup.joinToString(", ") { "\"${it.name.trim('`')}\" to ${holder(res, group)}.${it.name}" })
                appendLine(")")
            }
        }
    }

    private fun accessors(files: List<ResourceFile>): List<Accessor> {
        val grouped = LinkedHashMap<Pair<String, String>, MutableList<ResourceFile>>()
        for (file in files) {
            val (group, key) = when (file) {
                is ResourceFile.Plain -> (file.type.accessor ?: continue) to file.name
                is ResourceFile.Value -> when (file.entry.value) {
                    is StringValue.Text -> "string" to file.entry.value.key
                    is StringValue.Array -> "array" to file.entry.value.key
                    is StringValue.Plurals -> "plurals" to file.entry.value.key
                }
            }
            grouped.getOrPut(group to key) { mutableListOf() } += file
        }
        return grouped.map { (groupKey, items) ->
            val (group, key) = groupKey
            // One file per qualifier set: a later source set (androidMain) overrides commonMain.
            val unique = items.associateBy { it.qualifiers.sorted() }.values.toList()
            Accessor(group, GROUPS.getValue(group), identifier(key), key, unique)
        }
    }

    private fun construct(a: Accessor): String {
        val items = a.items.joinToString(", ") { item ->
            val qualifiers = if (item.qualifiers.isEmpty()) "setOf()" else "setOf(${item.qualifiers.joinToString(", ")})"
            val (offset, size) = (item as? ResourceFile.Value)?.entry?.let { it.offset to it.size } ?: (-1L to -1L)
            "ResourceItem($qualifiers, MD + \"${item.path}\", $offset, $size)"
        }
        val id = "${idPrefix(a.group)}:${a.name.trim('`')}"
        return when (a.group) {
            "drawable", "font" -> "${a.kotlinClass}(\"$id\", setOf($items))"
            else -> "${a.kotlinClass}(\"$id\", \"${a.id}\", setOf($items))"
        }
    }

    private fun idPrefix(group: String): String = when (group) {
        "array" -> "string-array"
        else -> group
    }

    private fun holder(res: String, group: String) = "${res}_${group}_values"

    private fun allName(group: String) = when (group) {
        "drawable" -> "DrawableResources"
        "string" -> "StringResources"
        "array" -> "StringArrayResources"
        "plurals" -> "PluralStringResources"
        else -> "FontResources"
    }

    internal fun identifier(name: String): String {
        val cleaned = name.map { if (it.isLetterOrDigit() || it == '_') it else '_' }.joinToString("")
        return if (cleaned.firstOrNull()?.isDigit() == true || cleaned in KEYWORDS) "`$cleaned`" else cleaned
    }

    private val GROUPS = linkedMapOf(
        "drawable" to "DrawableResource",
        "string" to "StringResource",
        "array" to "StringArrayResource",
        "plurals" to "PluralStringResource",
        "font" to "FontResource",
    )

    private val IMPORTS = listOf(
        "DensityQualifier", "DrawableResource", "ExperimentalResourceApi", "FontResource", "InternalResourceApi",
        "LanguageQualifier", "PluralStringResource", "RegionQualifier", "ResourceItem", "StringArrayResource",
        "StringResource", "ThemeQualifier", "getResourceUri", "readResourceBytes",
    )
}
