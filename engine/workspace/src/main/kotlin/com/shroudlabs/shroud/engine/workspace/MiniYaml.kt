package com.shroudlabs.shroud.engine.workspace

/**
 * Reads the small YAML subset `shroud.yaml` uses: nested maps, lists of scalars, plain or
 * quoted scalars and comments. Anything else (anchors, flow style, multi-line strings, tabs)
 * is rejected instead of guessed, so a file the agent breaks fails loudly.
 */
internal sealed interface YamlNode {
    data class Scalar(val value: String) : YamlNode

    data class Sequence(val items: List<String>) : YamlNode

    data class Mapping(val entries: Map<String, YamlNode>) : YamlNode
}

internal class YamlException(val line: Int, message: String) : Exception(message)

internal object MiniYaml {
    fun parse(text: String): YamlNode.Mapping {
        val lines = text.lines().mapIndexedNotNull { index, raw -> toLine(index + 1, raw) }
        val cursor = Cursor(lines)
        val root = readMapping(cursor, indent = 0)
        cursor.peek()?.let { throw YamlException(it.number, "Unexpected indentation") }
        return root
    }

    private class Line(val number: Int, val indent: Int, val content: String)

    private class Cursor(private val lines: List<Line>) {
        private var position = 0

        fun peek(): Line? = lines.getOrNull(position)

        fun next(): Line = lines[position++]
    }

    private fun toLine(number: Int, raw: String): Line? {
        if ('\t' in raw.takeWhile { it == ' ' || it == '\t' }) {
            throw YamlException(number, "Tabs are not allowed for indentation")
        }
        val content = stripComment(raw, number).trimEnd()
        if (content.isBlank()) return null
        return Line(number, content.length - content.trimStart().length, content.trim())
    }

    private fun stripComment(raw: String, number: Int): String {
        var quote: Char? = null
        raw.forEachIndexed { i, c ->
            when {
                quote != null -> if (c == quote) quote = null
                c == '"' || c == '\'' -> quote = c
                c == '#' && (i == 0 || raw[i - 1] == ' ') -> return raw.substring(0, i)
            }
        }
        if (quote != null) throw YamlException(number, "Unclosed quote")
        return raw
    }

    private fun readMapping(cursor: Cursor, indent: Int): YamlNode.Mapping {
        val entries = LinkedHashMap<String, YamlNode>()
        while (true) {
            val line = cursor.peek() ?: break
            if (line.indent < indent) break
            if (line.indent > indent) throw YamlException(line.number, "Unexpected indentation")
            if (line.content.startsWith("- ")) throw YamlException(line.number, "List item outside a list")
            cursor.next()
            val colon = line.content.indexOf(':')
            if (colon <= 0) throw YamlException(line.number, "Expected `key: value`")
            val key = line.content.substring(0, colon).trim()
            if (!KEY.matches(key)) throw YamlException(line.number, "Invalid key `$key`")
            if (key in entries) throw YamlException(line.number, "Duplicate key `$key`")
            val rest = line.content.substring(colon + 1)
            if (rest.isNotEmpty() && !rest.startsWith(' ')) throw YamlException(line.number, "Expected a space after `:`")
            entries[key] = if (rest.isBlank()) readBlock(cursor, indent, line.number) else YamlNode.Scalar(scalar(rest.trim(), line.number))
        }
        return YamlNode.Mapping(entries)
    }

    private fun readBlock(cursor: Cursor, parentIndent: Int, keyLine: Int): YamlNode {
        val first = cursor.peek()
        if (first == null || first.indent <= parentIndent) throw YamlException(keyLine, "Missing value")
        return if (first.content == "-" || first.content.startsWith("- ")) {
            readSequence(cursor, first.indent)
        } else {
            readMapping(cursor, first.indent)
        }
    }

    private fun readSequence(cursor: Cursor, indent: Int): YamlNode.Sequence {
        val items = mutableListOf<String>()
        while (true) {
            val line = cursor.peek() ?: break
            if (line.indent < indent) break
            if (line.indent > indent || !line.content.startsWith("- ")) {
                throw YamlException(line.number, "Only lists of plain values are supported")
            }
            cursor.next()
            items += scalar(line.content.removePrefix("- ").trim(), line.number)
        }
        return YamlNode.Sequence(items)
    }

    private fun scalar(raw: String, number: Int): String {
        if (raw.length >= 2 && (raw.first() == '"' || raw.first() == '\'') && raw.last() == raw.first()) {
            return raw.substring(1, raw.length - 1)
        }
        if (raw.first() in UNSUPPORTED_STARTS) throw YamlException(number, "Unsupported value `$raw`")
        if (": " in raw) throw YamlException(number, "Nested `key: value` on one line is not supported")
        return raw
    }

    private val KEY = Regex("[A-Za-z_][A-Za-z0-9_-]*")
    private val UNSUPPORTED_STARTS = setOf('&', '*', '!', '|', '>', '{', '[', '"', '\'', '@', '`')
}
