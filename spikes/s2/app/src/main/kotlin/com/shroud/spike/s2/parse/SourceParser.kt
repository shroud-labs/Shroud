package com.shroud.spike.s2.parse

import com.shroud.spike.s2.ast.KFile
import com.shroud.spike.s2.ast.SourceRange

interface SourceParser {
    val name: String
    fun parse(file: String, source: String): KFile
    fun dump(source: String): String? = null
}

/** Maps char offsets to 1-based line/column. Shared by all parsers so ranges are comparable. */
class LineIndex(private val file: String, source: String) {
    private val lineStarts: IntArray = buildList {
        add(0)
        source.forEachIndexed { i, c -> if (c == '\n') add(i + 1) }
    }.toIntArray()

    fun range(start: Int, end: Int): SourceRange {
        val (sl, sc) = position(start)
        val (el, ec) = position(end)
        return SourceRange(file, sl, sc, el, ec, start, end)
    }

    private fun position(offset: Int): Pair<Int, Int> {
        var idx = lineStarts.binarySearch(offset)
        if (idx < 0) idx = -idx - 2
        return (idx + 1) to (offset - lineStarts[idx] + 1)
    }
}
