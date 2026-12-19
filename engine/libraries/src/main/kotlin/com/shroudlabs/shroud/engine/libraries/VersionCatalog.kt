package com.shroudlabs.shroud.engine.libraries

/**
 * The parts of a `gradle/libs.versions.toml` the report needs, read as text. Keys are Gradle
 * accessor paths (`compose-material3` → `compose.material3`), so build files can be matched by
 * their `libs.…` references.
 */
internal class VersionCatalog(
    val libraries: Map<String, DeclaredLibrary>,
    val bundles: Map<String, List<String>>,
    /** Plugin id → version. */
    val plugins: Map<String, String?>,
) {
    companion object {
        val EMPTY = VersionCatalog(emptyMap(), emptyMap(), emptyMap())

        private val SECTION = Regex("""^\[([\w.-]+)]\s*$""")
        private val ENTRY = Regex("""^([\w.-]+)\s*=\s*(.+)$""")
        private val QUOTED = Regex(""""([^"]*)"""")

        fun parse(text: String): VersionCatalog {
            val sections = entries(text)
            val versions = sections["versions"].orEmpty().mapValues { (_, value) -> QUOTED.find(value)?.groupValues?.get(1) }
            fun version(value: String): String? =
                field(value, "version\\.ref")?.let { versions[it] } ?: field(value, "version")
            val libraries = sections["libraries"].orEmpty().mapNotNull { (alias, value) ->
                library(value, ::version)?.let { accessor(alias) to it }
            }.toMap()
            val bundles = sections["bundles"].orEmpty().map { (alias, value) ->
                accessor(alias) to QUOTED.findAll(value).map { accessor(it.groupValues[1]) }.toList()
            }.toMap()
            val plugins = sections["plugins"].orEmpty().mapNotNull { (_, value) ->
                if (value.trimStart().startsWith("\"")) {
                    val notation = QUOTED.find(value)?.groupValues?.get(1) ?: return@mapNotNull null
                    notation.substringBefore(':') to notation.substringAfter(':', "").ifEmpty { null }
                } else {
                    field(value, "id")?.let { it to version(value) }
                }
            }.toMap()
            return VersionCatalog(libraries, bundles, plugins)
        }

        fun accessor(alias: String): String = alias.replace('-', '.').replace('_', '.').lowercase()

        private fun library(value: String, version: (String) -> String?): DeclaredLibrary? {
            val trimmed = value.trim()
            if (trimmed.startsWith("\"")) {
                val parts = QUOTED.find(trimmed)?.groupValues?.get(1)?.split(':') ?: return null
                return if (parts.size >= 2) DeclaredLibrary(parts[0], parts[1], parts.getOrNull(2)) else null
            }
            val module = field(trimmed, "module")?.split(':')
            val group = module?.getOrNull(0) ?: field(trimmed, "group") ?: return null
            val name = module?.getOrNull(1) ?: field(trimmed, "name") ?: return null
            return DeclaredLibrary(group, name, version(trimmed))
        }

        private fun field(value: String, key: String): String? =
            Regex("""(?:^|[{,\s])$key\s*=\s*"([^"]*)"""").find(value)?.groupValues?.get(1)

        /** Section → (key → raw value). Multi-line arrays and inline tables are joined into one value. */
        private fun entries(text: String): Map<String, Map<String, String>> {
            val result = mutableMapOf<String, MutableMap<String, String>>()
            var section = ""
            var pendingKey: String? = null
            val pending = StringBuilder()
            for (raw in text.lines()) {
                val line = raw.substringBefore('#').trim()
                if (line.isEmpty()) continue
                if (pendingKey != null) {
                    pending.append(' ').append(line)
                    if (balanced(pending)) {
                        result.getOrPut(section) { mutableMapOf() }[pendingKey] = pending.toString()
                        pendingKey = null
                    }
                    continue
                }
                val header = SECTION.find(line)
                if (header != null) {
                    section = header.groupValues[1]
                    continue
                }
                val entry = ENTRY.find(line) ?: continue
                val (key, value) = entry.destructured
                if (balanced(value)) {
                    result.getOrPut(section) { mutableMapOf() }[key] = value
                } else {
                    pendingKey = key
                    pending.clear().append(value)
                }
            }
            return result
        }

        private fun balanced(value: CharSequence): Boolean =
            value.count { it == '[' || it == '{' } == value.count { it == ']' || it == '}' }
    }
}
