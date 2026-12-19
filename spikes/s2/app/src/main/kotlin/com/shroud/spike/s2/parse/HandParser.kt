package com.shroud.spike.s2.parse

import com.shroud.spike.s2.ast.Arg
import com.shroud.spike.s2.ast.Assign
import com.shroud.spike.s2.ast.Binary
import com.shroud.spike.s2.ast.Call
import com.shroud.spike.s2.ast.Expr
import com.shroud.spike.s2.ast.ExprStmt
import com.shroud.spike.s2.ast.FunDecl
import com.shroud.spike.s2.ast.IntLit
import com.shroud.spike.s2.ast.KFile
import com.shroud.spike.s2.ast.Lambda
import com.shroud.spike.s2.ast.Member
import com.shroud.spike.s2.ast.Name
import com.shroud.spike.s2.ast.Param
import com.shroud.spike.s2.ast.ParseException
import com.shroud.spike.s2.ast.PropDecl
import com.shroud.spike.s2.ast.Stmt
import com.shroud.spike.s2.ast.StrExpr
import com.shroud.spike.s2.ast.StrLit
import com.shroud.spike.s2.ast.StrPart
import com.shroud.spike.s2.ast.StrText

/** Pure-Kotlin recursive-descent parser for the S2 subset. Baseline for the parser comparison. */
class HandParser : SourceParser {
    override val name = "hand-written"

    override fun parse(file: String, source: String): KFile {
        val lines = LineIndex(file, source)
        return Impl(source, lines, lex(source, lines, 0, source.length)).file()
    }

    private enum class T { IDENT, INT, STRING, OP, EOF }

    private data class Tok(val type: T, val text: String, val start: Int, val end: Int, val newlineBefore: Boolean)

    private companion object {
        val TWO_CHAR_OPS = setOf("++", "--", "+=", "-=", "*=", "/=", "==", "!=", "->", "<=", ">=", "&&", "||")
        val ASSIGN_OPS = listOf("=", "+=", "-=", "*=", "/=")
        val ESCAPES = mapOf('n' to '\n', 't' to '\t', '"' to '"', '\\' to '\\', '$' to '$')

        fun lex(src: String, lines: LineIndex, from: Int, to: Int): List<Tok> {
            val out = mutableListOf<Tok>()
            var i = from
            var nl = false
            while (i < to) {
                val c = src[i]
                when {
                    c == '\n' -> { nl = true; i++ }
                    c.isWhitespace() -> i++
                    src.startsWith("//", i) -> while (i < to && src[i] != '\n') i++
                    src.startsWith("/*", i) -> {
                        val e = src.indexOf("*/", i + 2)
                        i = if (e < 0) to else e + 2
                    }
                    c.isLetter() || c == '_' -> {
                        val s = i
                        while (i < to && (src[i].isLetterOrDigit() || src[i] == '_')) i++
                        out += Tok(T.IDENT, src.substring(s, i), s, i, nl); nl = false
                    }
                    c.isDigit() -> {
                        val s = i
                        while (i < to && src[i].isDigit()) i++
                        out += Tok(T.INT, src.substring(s, i), s, i, nl); nl = false
                    }
                    c == '"' -> {
                        val s = i
                        i++
                        var depth = 0
                        while (i < to) {
                            val ch = src[i]
                            if (ch == '\\') { i += 2; continue }
                            if (depth == 0 && ch == '"') break
                            if (src.startsWith("\${", i)) { depth++; i += 2; continue }
                            if (depth > 0 && ch == '}') depth--
                            i++
                        }
                        if (i >= to) throw ParseException("Unterminated string", lines.range(s, i))
                        i++
                        out += Tok(T.STRING, src.substring(s, i), s, i, nl); nl = false
                    }
                    else -> {
                        val two = if (i + 1 < to) src.substring(i, i + 2) else ""
                        val len = if (two in TWO_CHAR_OPS) 2 else 1
                        out += Tok(T.OP, src.substring(i, i + len), i, i + len, nl); nl = false
                        i += len
                    }
                }
            }
            out += Tok(T.EOF, "", to, to, nl)
            return out
        }
    }

    private class Impl(private val src: String, private val lines: LineIndex, private val toks: List<Tok>) {
        private var p = 0

        private val cur get() = toks[p]
        private fun prev() = toks[p - 1]
        private fun at(text: String) = cur.text == text && cur.type != T.STRING
        private fun accept(text: String): Boolean = if (at(text)) { p++; true } else false
        private fun expect(text: String): Tok {
            if (!at(text)) fail("Expected '$text' but found '${cur.text}'")
            return toks[p++]
        }
        private fun ident(): Tok {
            if (cur.type != T.IDENT) fail("Expected identifier but found '${cur.text}'")
            return toks[p++]
        }
        private fun fail(msg: String): Nothing = throw ParseException(msg, lines.range(cur.start, cur.end))
        private fun range(start: Int) = lines.range(start, prev().end)

        fun file(): KFile {
            if (accept("package")) qualifiedName()
            while (accept("import")) {
                qualifiedName()
                if (accept(".")) expect("*")
            }
            val funs = mutableListOf<FunDecl>()
            while (cur.type != T.EOF) funs += function()
            return KFile(funs)
        }

        private fun qualifiedName() {
            ident()
            while (at(".") && toks[p + 1].type == T.IDENT) { p++; ident() }
        }

        private fun function(): FunDecl {
            val start = cur.start
            var composable = false
            while (accept("@")) if (ident().text == "Composable") composable = true
            expect("fun")
            val name = ident().text
            expect("(")
            val params = mutableListOf<Param>()
            while (!at(")")) {
                val pn = ident().text
                expect(":")
                params += Param(pn, type())
                if (!accept(",")) break
            }
            expect(")")
            if (accept(":")) type()
            val body = block()
            return FunDecl(name, composable, params, body, range(start))
        }

        private fun type(): String {
            val sb = StringBuilder(ident().text)
            while (accept(".")) sb.append('.').append(ident().text)
            if (accept("<")) { sb.append('<').append(type()); expect(">"); sb.append('>') }
            if (accept("?")) sb.append('?')
            return sb.toString()
        }

        private fun block(): List<Stmt> {
            expect("{")
            val stmts = mutableListOf<Stmt>()
            while (!at("}")) {
                if (cur.type == T.EOF) fail("Missing '}'")
                stmts += statement()
                accept(";")
            }
            expect("}")
            return stmts
        }

        private fun statement(): Stmt {
            val start = cur.start
            if (at("val") || at("var")) {
                val mutable = toks[p++].text == "var"
                val name = ident().text
                if (accept(":")) type()
                val delegated = if (accept("by")) true else { expect("="); false }
                val init = expr()
                return PropDecl(mutable, name, delegated, init, range(start))
            }
            val e = expr()
            if (e is Name) {
                for (op in ASSIGN_OPS) if (accept(op)) return Assign(e.id, op, expr(), range(start))
                if (accept("++")) return Assign(e.id, "+=", IntLit(1, range(prev().start)), range(start))
                if (accept("--")) return Assign(e.id, "-=", IntLit(1, range(prev().start)), range(start))
            }
            return ExprStmt(e, e.range)
        }

        private fun expr(): Expr = additive()

        private fun additive(): Expr {
            var left = multiplicative()
            while (at("+") || at("-")) {
                val op = toks[p++].text
                val right = multiplicative()
                left = Binary(op, left, right, lines.range(left.range.startOffset, right.range.endOffset))
            }
            return left
        }

        private fun multiplicative(): Expr {
            var left = postfix()
            while (at("*") || at("/") || at("%")) {
                val op = toks[p++].text
                val right = postfix()
                left = Binary(op, left, right, lines.range(left.range.startOffset, right.range.endOffset))
            }
            return left
        }

        private fun postfix(): Expr {
            var e = primary()
            val start = e.range.startOffset
            while (true) {
                e = when {
                    at(".") -> { p++; Member(e, ident().text, range(start)) }
                    at("(") && !cur.newlineBefore -> {
                        val args = arguments()
                        val trailing = if (at("{") && !cur.newlineBefore) lambda() else null
                        Call(e, args, trailing, range(start))
                    }
                    at("{") && !cur.newlineBefore && e !is IntLit && e !is StrLit -> Call(e, emptyList(), lambda(), range(start))
                    else -> return e
                }
            }
        }

        private fun arguments(): List<Arg> {
            expect("(")
            val args = mutableListOf<Arg>()
            while (!at(")")) {
                val named = cur.type == T.IDENT && toks[p + 1].text == "="
                val argName = if (named) ident().text.also { p++ } else null
                args += Arg(argName, expr())
                if (!accept(",")) break
            }
            expect(")")
            return args
        }

        private fun lambda(): Lambda {
            val start = cur.start
            val body = block()
            return Lambda(body, range(start))
        }

        private fun primary(): Expr {
            val t = cur
            return when {
                t.type == T.INT -> { p++; IntLit(t.text.toInt(), range(t.start)) }
                t.type == T.STRING -> { p++; string(t) }
                t.type == T.IDENT -> { p++; Name(t.text, range(t.start)) }
                at("(") -> { p++; expr().also { expect(")") } }
                at("{") -> lambda()
                else -> fail("Unexpected '${t.text}'")
            }
        }

        private fun string(t: Tok): StrLit {
            val parts = mutableListOf<StrPart>()
            val text = StringBuilder()
            var i = t.start + 1
            val end = t.end - 1
            fun flush() { if (text.isNotEmpty()) { parts += StrText(text.toString()); text.clear() } }
            while (i < end) {
                val c = src[i]
                when {
                    c == '\\' && i + 1 < end -> {
                        text.append(ESCAPES[src[i + 1]] ?: src[i + 1]); i += 2
                    }
                    src.startsWith("\${", i) -> {
                        flush()
                        val close = matchingBrace(i + 1)
                        val inner = Impl(src, lines, lex(src, lines, i + 2, close))
                        parts += StrExpr(inner.expr())
                        i = close + 1
                    }
                    c == '$' && i + 1 < end && (src[i + 1].isLetter() || src[i + 1] == '_') -> {
                        flush()
                        var j = i + 1
                        while (j < end && (src[j].isLetterOrDigit() || src[j] == '_')) j++
                        parts += StrExpr(Name(src.substring(i + 1, j), lines.range(i + 1, j)))
                        i = j
                    }
                    else -> { text.append(c); i++ }
                }
            }
            flush()
            return StrLit(parts, range(t.start))
        }

        private fun matchingBrace(open: Int): Int {
            var depth = 0
            for (i in open until src.length) {
                if (src[i] == '{') depth++
                if (src[i] == '}' && --depth == 0) return i
            }
            throw ParseException("Unclosed template", lines.range(open, open + 1))
        }
    }
}
