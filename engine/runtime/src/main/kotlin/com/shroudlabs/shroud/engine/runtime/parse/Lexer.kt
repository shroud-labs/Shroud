package com.shroudlabs.shroud.engine.runtime.parse

import com.shroudlabs.shroud.engine.runtime.ast.Span

internal enum class T { IDENT, NUMBER, STRING, OP, EOF }

internal data class Tok(
    val type: T,
    val text: String,
    val start: Int,
    val end: Int,
    val newlineBefore: Boolean,
    val atLineStart: Boolean,
)

class ParseException(message: String, val span: Span) : Exception(message)

/** Maps char offsets to 1-based line/column so every parser node gets the same range scheme. */
internal class LineIndex(private val file: String, source: String) {
    private val lineStarts: IntArray = buildList {
        add(0)
        source.forEachIndexed { i, c -> if (c == '\n') add(i + 1) }
    }.toIntArray()

    fun span(start: Int, end: Int): Span {
        val (sl, sc) = position(start)
        val (el, ec) = position(if (end > start) end - 1 else start)
        return Span(file, start, end, sl, sc, el, ec)
    }

    fun isLineStart(offset: Int): Boolean = lineStarts.binarySearch(offset) >= 0

    private fun position(offset: Int): Pair<Int, Int> {
        var idx = lineStarts.binarySearch(offset)
        if (idx < 0) idx = -idx - 2
        return (idx + 1) to (offset - lineStarts[idx] + 1)
    }
}

internal object Lexer {
    private val THREE_CHAR_OPS = setOf("..<", "===", "!==")
    private val TWO_CHAR_OPS = setOf(
        "++", "--", "+=", "-=", "*=", "/=", "%=", "==", "!=", "->", "<=", ">=", "&&", "||", "..", "?.", "?:", "::",
    )

    fun lex(src: String, lines: LineIndex, from: Int = 0, to: Int = src.length): List<Tok> {
        val out = mutableListOf<Tok>()
        var i = from
        var nl = from == 0
        fun add(type: T, s: Int, e: Int) {
            out += Tok(type, src.substring(s, e), s, e, nl, nl && lines.isLineStart(s))
            nl = false
        }
        while (i < to) {
            val c = src[i]
            when {
                c == '\n' -> { nl = true; i++ }
                c.isWhitespace() -> i++
                src.startsWith("//", i) -> while (i < to && src[i] != '\n') i++
                src.startsWith("/*", i) -> {
                    val e = src.indexOf("*/", i + 2)
                    if (e < 0) throw ParseException("Unclosed comment", lines.span(i, i + 2))
                    if (src.substring(i, e).contains('\n')) nl = true
                    i = e + 2
                }
                c.isLetter() || c == '_' -> {
                    val s = i
                    while (i < to && (src[i].isLetterOrDigit() || src[i] == '_')) i++
                    add(T.IDENT, s, i)
                }
                c == '`' -> throw ParseException("Backtick names aren't supported", lines.span(i, i + 1))
                c.isDigit() -> { val s = i; i = number(src, i, to); add(T.NUMBER, s, i) }
                c == '\'' -> throw ParseException("Char literals aren't supported", lines.span(i, i + 1))
                src.startsWith("\"\"\"", i) -> throw ParseException("Raw strings aren't supported", lines.span(i, i + 3))
                c == '"' -> { val s = i; i = stringEnd(src, i, to, lines); add(T.STRING, s, i) }
                else -> {
                    val len = when {
                        i + 3 <= to && src.substring(i, i + 3) in THREE_CHAR_OPS -> 3
                        i + 2 <= to && src.substring(i, i + 2) in TWO_CHAR_OPS -> 2
                        else -> 1
                    }
                    add(T.OP, i, i + len)
                    i += len
                }
            }
        }
        out += Tok(T.EOF, "", to, to, nl, false)
        return out
    }

    private fun number(src: String, start: Int, to: Int): Int {
        var i = start
        if (src.startsWith("0x", i) || src.startsWith("0X", i)) {
            i += 2
            while (i < to && (src[i].isLetterOrDigit() || src[i] == '_')) i++
            return i
        }
        while (i < to && (src[i].isDigit() || src[i] == '_')) i++
        if (i + 1 < to && src[i] == '.' && src[i + 1].isDigit()) {
            i++
            while (i < to && (src[i].isDigit() || src[i] == '_')) i++
        }
        if (i < to && src[i] in "fFL") i++
        return i
    }

    private fun stringEnd(src: String, start: Int, to: Int, lines: LineIndex): Int {
        var i = start + 1
        var depth = 0
        while (i < to) {
            val ch = src[i]
            when {
                ch == '\\' -> { i += 2; continue }
                depth == 0 && ch == '"' -> return i + 1
                depth == 0 && ch == '\n' -> break
                src.startsWith("\${", i) -> { depth++; i += 2; continue }
                depth > 0 && ch == '{' -> depth++
                depth > 0 && ch == '}' -> depth--
            }
            i++
        }
        throw ParseException("Unterminated string", lines.span(start, minOf(i, to)))
    }
}
