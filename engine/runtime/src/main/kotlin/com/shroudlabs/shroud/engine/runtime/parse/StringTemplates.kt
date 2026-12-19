package com.shroudlabs.shroud.engine.runtime.parse

import com.shroudlabs.shroud.engine.runtime.ast.Expr
import com.shroudlabs.shroud.engine.runtime.ast.Name
import com.shroudlabs.shroud.engine.runtime.ast.StrExpr
import com.shroudlabs.shroud.engine.runtime.ast.StrLit
import com.shroudlabs.shroud.engine.runtime.ast.StrPart
import com.shroudlabs.shroud.engine.runtime.ast.StrText

internal object StringTemplates {
    private val ESCAPES = mapOf('n' to '\n', 't' to '\t', 'r' to '\r', '"' to '"', '\\' to '\\', '$' to '$', '\'' to '\'')

    /** [start, end) covers the literal including its quotes. */
    fun parse(src: String, lines: LineIndex, start: Int, end: Int, nested: (Int, Int) -> Expr): StrLit {
        val parts = mutableListOf<StrPart>()
        val text = StringBuilder()
        fun flush() {
            if (text.isNotEmpty()) { parts += StrText(text.toString()); text.clear() }
        }
        var i = start + 1
        val last = end - 1
        while (i < last) {
            val c = src[i]
            when {
                c == '\\' && i + 1 < last -> {
                    val next = src[i + 1]
                    if (next == 'u' && i + 6 <= last) {
                        val code = src.substring(i + 2, i + 6).toIntOrNull(16)
                            ?: throw ParseException("Invalid unicode escape", lines.span(i, i + 6))
                        text.append(code.toChar()); i += 6
                    } else {
                        text.append(ESCAPES[next] ?: throw ParseException("Invalid escape '\\$next'", lines.span(i, i + 2)))
                        i += 2
                    }
                }
                src.startsWith("\${", i) -> {
                    flush()
                    val close = matchingBrace(src, i + 1, last)
                        ?: throw ParseException("Unclosed '\${'", lines.span(i, i + 2))
                    parts += StrExpr(nested(i + 2, close))
                    i = close + 1
                }
                c == '$' && i + 1 < last && (src[i + 1].isLetter() || src[i + 1] == '_') -> {
                    flush()
                    var j = i + 1
                    while (j < last && (src[j].isLetterOrDigit() || src[j] == '_')) j++
                    parts += StrExpr(Name(src.substring(i + 1, j), lines.span(i + 1, j)))
                    i = j
                }
                else -> { text.append(c); i++ }
            }
        }
        flush()
        return StrLit(parts, lines.span(start, end))
    }

    private fun matchingBrace(src: String, open: Int, limit: Int): Int? {
        var depth = 0
        for (i in open until limit) {
            if (src[i] == '{') depth++
            if (src[i] == '}' && --depth == 0) return i
        }
        return null
    }
}
