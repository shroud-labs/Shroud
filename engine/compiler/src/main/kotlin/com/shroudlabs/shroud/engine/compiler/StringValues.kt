package com.shroudlabs.shroud.engine.compiler

import java.io.File
import java.util.Base64
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** One entry of a strings file in a `values` folder: `string`, `string-array` or `plurals`. */
internal sealed interface StringValue {
    val key: String

    data class Text(override val key: String, val value: String) : StringValue

    data class Array(override val key: String, val items: List<String>) : StringValue

    data class Plurals(override val key: String, val items: Map<String, String>) : StringValue
}

/** Where one value ended up in the converted file: the byte range the runtime reads. */
internal class StringEntry(val value: StringValue, val offset: Long, val size: Long)

/**
 * Converts the XML files of `values` folders to the `.cvr` text the Compose resources runtime reads: one line per
 * value, `type|key|base64`, arrays as comma-separated base64, plurals as `quantity:base64`. The
 * runtime reads a value by byte offset and size, so each entry records its line's range.
 */
internal object StringValues {
    fun parse(file: File): List<StringValue> {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
        }
        val root = factory.newDocumentBuilder().parse(file).documentElement
        return root.children().mapNotNull { element ->
            val key = element.getAttribute("name").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            when (element.tagName) {
                "string" -> StringValue.Text(key, element.text())
                "string-array" -> StringValue.Array(key, element.children().filter { it.tagName == "item" }.map { it.text() })
                "plurals" -> StringValue.Plurals(
                    key,
                    element.children().filter { it.tagName == "item" && it.hasAttribute("quantity") }
                        .associate { it.getAttribute("quantity") to it.text() },
                )
                else -> null
            }
        }
    }

    /** Writes [values] to [to] and returns where each one is. */
    fun write(values: List<StringValue>, to: File): List<StringEntry> {
        val entries = mutableListOf<StringEntry>()
        to.parentFile?.mkdirs()
        to.outputStream().buffered().use { out ->
            var offset = 0L
            for (value in values) {
                val line = line(value).toByteArray()
                out.write(line)
                out.write('\n'.code)
                entries += StringEntry(value, offset, line.size.toLong())
                offset += line.size + 1
            }
        }
        return entries
    }

    private fun line(value: StringValue): String = when (value) {
        is StringValue.Text -> "string|${value.key}|${encode(value.value)}"
        is StringValue.Array -> "string-array|${value.key}|${value.items.joinToString(",") { encode(it) }}"
        is StringValue.Plurals -> "plurals|${value.key}|${value.items.entries.joinToString(",") { "${it.key}:${encode(it.value)}" }}"
    }

    private fun encode(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray())

    private fun Element.children(): List<Element> {
        val nodes = childNodes
        return (0 until nodes.length).mapNotNull { nodes.item(it) as? Element }
    }

    /** Android string escapes, as the Compose resources plugin applies them. */
    private fun Element.text(): String {
        val raw = textContent.orEmpty()
        val unquoted = if (raw.length >= 2 && raw.startsWith('"') && raw.endsWith('"')) raw.substring(1, raw.length - 1) else raw
        return UNICODE.replace(unquoted) { it.groupValues[1].toInt(16).toChar().toString() }
            .replace(ESCAPE) { match ->
                when (val c = match.groupValues[1]) {
                    "n" -> "\n"
                    "t" -> "\t"
                    else -> c
                }
            }
    }

    private val UNICODE = Regex("""\\u([0-9a-fA-F]{4})""")
    private val ESCAPE = Regex("""\\([nt'"\\@?])""")
}
