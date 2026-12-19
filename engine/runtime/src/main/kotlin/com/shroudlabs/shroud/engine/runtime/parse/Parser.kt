package com.shroudlabs.shroud.engine.runtime.parse

import com.shroudlabs.shroud.engine.runtime.ast.Arg
import com.shroudlabs.shroud.engine.runtime.ast.Assign
import com.shroudlabs.shroud.engine.runtime.ast.Binary
import com.shroudlabs.shroud.engine.runtime.ast.BoolLit
import com.shroudlabs.shroud.engine.runtime.ast.Call
import com.shroudlabs.shroud.engine.runtime.ast.DataClassDecl
import com.shroudlabs.shroud.engine.runtime.ast.DoubleLit
import com.shroudlabs.shroud.engine.runtime.ast.Expr
import com.shroudlabs.shroud.engine.runtime.ast.ExprStmt
import com.shroudlabs.shroud.engine.runtime.ast.FloatLit
import com.shroudlabs.shroud.engine.runtime.ast.ForStmt
import com.shroudlabs.shroud.engine.runtime.ast.FunDecl
import com.shroudlabs.shroud.engine.runtime.ast.IfExpr
import com.shroudlabs.shroud.engine.runtime.ast.Index
import com.shroudlabs.shroud.engine.runtime.ast.IntLit
import com.shroudlabs.shroud.engine.runtime.ast.KFile
import com.shroudlabs.shroud.engine.runtime.ast.Lambda
import com.shroudlabs.shroud.engine.runtime.ast.LongLit
import com.shroudlabs.shroud.engine.runtime.ast.Member
import com.shroudlabs.shroud.engine.runtime.ast.Name
import com.shroudlabs.shroud.engine.runtime.ast.Param
import com.shroudlabs.shroud.engine.runtime.ast.PropDecl
import com.shroudlabs.shroud.engine.runtime.ast.Stmt
import com.shroudlabs.shroud.engine.runtime.ast.ThrowExpr
import com.shroudlabs.shroud.engine.runtime.ast.TypeRef
import com.shroudlabs.shroud.engine.runtime.ast.Unary
import com.shroudlabs.shroud.engine.runtime.ast.WhenBranch
import com.shroudlabs.shroud.engine.runtime.ast.WhenExpr
import com.shroudlabs.shroud.engine.runtime.ast.WhileStmt

class ParseResult(val file: KFile, val errors: List<ParseException>)

/**
 * Recursive-descent parser for the preview subset. Anything outside the subset is a [ParseException]
 * with a range. A broken top-level declaration is skipped so the rest of the file still parses.
 */
object Parser {
    fun parse(path: String, source: String): ParseResult {
        val lines = LineIndex(path, source)
        val tokens = try {
            Lexer.lex(source, lines)
        } catch (e: ParseException) {
            return ParseResult(KFile(path, emptyList(), emptyList()), listOf(e))
        }
        return Impl(path, source, lines, tokens).file()
    }

    private val TOP_LEVEL_STARTS = setOf("@", "fun", "data", "private", "internal", "public", "class", "val", "var", "object")
    private val ASSIGN_OPS = listOf("=", "+=", "-=", "*=", "/=", "%=")

    private class Impl(val path: String, val src: String, val lines: LineIndex, val toks: List<Tok>) {
        private var p = 0
        private val cur get() = toks[p]
        private fun prev() = toks[p - 1]
        private fun peek(n: Int = 1) = toks[minOf(p + n, toks.lastIndex)]
        private fun at(text: String) = cur.text == text && cur.type != T.STRING
        private fun accept(text: String): Boolean = if (at(text)) { p++; true } else false
        private fun expect(text: String): Tok = if (at(text)) toks[p++] else fail("Expected '$text' but found '${shown()}'")
        private fun ident(): Tok = if (cur.type == T.IDENT) toks[p++] else fail("Expected a name but found '${shown()}'")
        private fun shown() = if (cur.type == T.EOF) "end of file" else cur.text
        private fun fail(msg: String, tok: Tok = cur): Nothing = throw ParseException(msg, lines.span(tok.start, tok.end))
        private fun span(start: Int) = lines.span(start, prev().end)

        fun file(): ParseResult {
            val errors = mutableListOf<ParseException>()
            val funs = mutableListOf<FunDecl>()
            val classes = mutableListOf<DataClassDecl>()
            try {
                if (accept("package")) qualifiedName()
                while (accept("import")) {
                    qualifiedName()
                    if (accept(".")) expect("*")
                    if (accept("as")) ident()
                }
            } catch (e: ParseException) {
                errors += e
                recover()
            }
            while (cur.type != T.EOF) {
                val before = p
                try {
                    declaration(funs, classes)
                } catch (e: ParseException) {
                    errors += e
                    if (p == before) p++
                    recover()
                }
            }
            return ParseResult(KFile(path, funs, classes), errors)
        }

        private fun recover() {
            while (cur.type != T.EOF && !(cur.atLineStart && cur.text in TOP_LEVEL_STARTS)) p++
        }

        private fun qualifiedName() {
            ident()
            while (at(".") && peek().type == T.IDENT) { p++; ident() }
        }

        private fun declaration(funs: MutableList<FunDecl>, classes: MutableList<DataClassDecl>) {
            val start = cur.start
            var composable = false
            while (accept("@")) {
                if (ident().text == "Composable") composable = true
                if (at("(") && !cur.newlineBefore) skipBalanced("(", ")")
            }
            while (cur.text in setOf("private", "internal", "public")) p++
            when {
                accept("fun") -> funs += function(start, composable)
                accept("data") -> { expect("class"); classes += dataClass(start) }
                else -> fail("Only functions and data classes are supported at the top level, found '${shown()}'")
            }
        }

        private fun skipBalanced(open: String, close: String) {
            var depth = 0
            do {
                if (cur.type == T.EOF) fail("Missing '$close'")
                if (at(open)) depth++ else if (at(close)) depth--
                p++
            } while (depth > 0)
        }

        private fun function(start: Int, composable: Boolean): FunDecl {
            if (at("<")) fail("Generic functions aren't supported")
            val nameTok = ident()
            if (at(".")) fail("Extension functions aren't supported")
            val params = paramList { parameter() }
            if (accept(":")) type()
            val body = if (accept("=")) {
                val e = expr()
                listOf(ExprStmt(e, e.span))
            } else {
                block()
            }
            return FunDecl(nameTok.text, composable, params, body, span(start))
        }

        private fun dataClass(start: Int): DataClassDecl {
            val name = ident().text
            val fields = paramList {
                if (!accept("val")) { if (accept("var")) fail("Use 'val' in data classes", prev()) else fail("Expected 'val'") }
                parameter()
            }
            if (at("{") || at(":")) fail("Data classes can't have a body or supertypes here")
            return DataClassDecl(name, fields, span(start))
        }

        private fun <R> paramList(item: () -> R): List<R> {
            expect("(")
            val out = mutableListOf<R>()
            while (!at(")")) {
                out += item()
                if (!accept(",")) break
            }
            expect(")")
            return out
        }

        private fun parameter(): Param {
            val start = cur.start
            val name = ident().text
            expect(":")
            val type = type()
            val default = if (accept("=")) expr() else null
            return Param(name, type, default, span(start))
        }

        private fun type(): TypeRef {
            val start = cur.start
            while (accept("@")) ident()
            val isFunction = at("(")
            if (isFunction) {
                paramList { type() }
                expect("->")
                type()
            } else {
                qualifiedName()
                if (accept("<")) {
                    do { if (!accept("*")) type() } while (accept(","))
                    expect(">")
                }
            }
            accept("?")
            val s = span(start)
            return TypeRef(src.substring(start, prev().end), isFunction, s)
        }

        private fun block(): List<Stmt> {
            expect("{")
            val stmts = statements()
            expect("}")
            return stmts
        }

        private fun statements(): List<Stmt> {
            val stmts = mutableListOf<Stmt>()
            while (!at("}")) {
                if (cur.type == T.EOF) fail("Missing '}'")
                stmts += statement()
                if (!at("}") && !accept(";") && !cur.newlineBefore) fail("Put each statement on its own line")
                while (accept(";")) Unit
            }
            return stmts
        }

        private fun statement(): Stmt {
            val start = cur.start
            when {
                at("val") || at("var") -> {
                    val mutable = toks[p++].text == "var"
                    if (at("(")) fail("Destructuring isn't supported")
                    val name = ident().text
                    if (accept(":")) type()
                    val delegated = if (accept("by")) true else { expect("="); false }
                    return PropDecl(mutable, name, delegated, expr(), span(start))
                }
                accept("for") -> {
                    expect("(")
                    val variable = ident().text
                    expect("in")
                    val iterable = expr()
                    expect(")")
                    return ForStmt(variable, iterable, branch(), span(start))
                }
                accept("while") -> {
                    expect("(")
                    val condition = expr()
                    expect(")")
                    return WhileStmt(condition, branch(), span(start))
                }
                at("return") || at("break") || at("continue") -> fail("'${cur.text}' isn't supported yet")
                at("do") -> fail("do-while loops aren't supported")
            }
            val e = expr()
            if (e is Name || e is Member) {
                for (op in ASSIGN_OPS) if (accept(op)) return Assign(e, op, expr(), span(start))
                if (at("++") || at("--")) {
                    val op = if (toks[p++].text == "++") "+=" else "-="
                    return Assign(e, op, IntLit(1, lines.span(prev().start, prev().end)), span(start))
                }
            }
            return ExprStmt(e, e.span)
        }

        private fun branch(): List<Stmt> = if (at("{")) block() else listOf(statement())

        private fun expr(): Expr = disjunction()

        private fun binaryLevel(ops: Set<String>, next: () -> Expr, allowNewline: Boolean = true): Expr {
            var left = next()
            while (ops.any { at(it) } && (allowNewline || !cur.newlineBefore)) {
                val op = toks[p++].text
                if (op == "===" || op == "!==") fail("Use '==' or '!='", prev())
                val right = next()
                left = Binary(op, left, right, lines.span(left.span.startOffset, right.span.endOffset))
            }
            return left
        }

        private fun disjunction() = binaryLevel(setOf("||"), ::conjunction)
        private fun conjunction() = binaryLevel(setOf("&&"), ::equality)
        private fun equality() = binaryLevel(setOf("==", "!=", "===", "!=="), ::comparison)
        private fun comparison() = binaryLevel(setOf("<", ">", "<=", ">="), ::infix, allowNewline = false)

        private fun infix(): Expr {
            var left = range()
            while (cur.type == T.IDENT && cur.text in setOf("until", "downTo", "step") && !cur.newlineBefore) {
                val op = toks[p++].text
                val right = range()
                left = Binary(op, left, right, lines.span(left.span.startOffset, right.span.endOffset))
            }
            return left
        }

        private fun range() = binaryLevel(setOf("..", "..<"), ::additive, allowNewline = false)
        private fun additive() = binaryLevel(setOf("+", "-"), ::multiplicative, allowNewline = false)
        private fun multiplicative() = binaryLevel(setOf("*", "/", "%"), ::prefix, allowNewline = false)

        private fun prefix(): Expr {
            if (at("!") || at("-") || at("+")) {
                val tok = toks[p++]
                val operand = prefix()
                return Unary(tok.text, operand, lines.span(tok.start, operand.span.endOffset))
            }
            if (at("++") || at("--")) fail("Prefix '${cur.text}' isn't supported; use 'x += 1'")
            return postfix()
        }

        private fun postfix(): Expr {
            var e = primary()
            val start = e.span.startOffset
            while (true) {
                e = when {
                    at(".") -> { p++; Member(e, ident().text, span(start)) }
                    at("?.") || at("!!") || at("?:") -> fail("Nullable values aren't supported yet")
                    at("::") -> fail("Function references aren't supported")
                    at("<") && e is Name && !cur.newlineBefore && skipTypeArguments() -> e
                    at("(") && !cur.newlineBefore -> {
                        val args = arguments()
                        val trailing = if (at("{") && !cur.newlineBefore) lambda() else null
                        Call(e, args, trailing, span(start))
                    }
                    at("{") && !cur.newlineBefore && (e is Name || e is Member) -> Call(e, emptyList(), lambda(), span(start))
                    at("[") && !cur.newlineBefore -> { p++; val i = expr(); expect("]"); Index(e, i, span(start)) }
                    at("as") || at("is") -> fail("'${cur.text}' isn't supported")
                    else -> return e
                }
            }
        }

        /** `mutableStateOf<String>(...)`: skips the type arguments only when a call follows them. */
        private fun skipTypeArguments(): Boolean {
            val save = p
            try {
                p++
                do { if (!accept("*")) type() } while (accept(","))
                if (accept(">") && at("(")) return true
            } catch (_: ParseException) {
            }
            p = save
            return false
        }

        private fun arguments(): List<Arg> {
            expect("(")
            val args = mutableListOf<Arg>()
            while (!at(")")) {
                val named = cur.type == T.IDENT && peek().text == "=" && peek().type == T.OP
                val argName = if (named) ident().text.also { p++ } else null
                if (at("*")) fail("Spread arguments aren't supported")
                args += Arg(argName, expr())
                if (!accept(",")) break
            }
            expect(")")
            return args
        }

        private fun lambda(): Lambda {
            val start = cur.start
            expect("{")
            val params = mutableListOf<String>()
            if (cur.type == T.IDENT && (peek().text == "->" || peek().text == ",")) {
                val save = p
                do { params += ident().text } while (accept(","))
                if (!accept("->")) { p = save; params.clear() }
            }
            val body = statements()
            expect("}")
            return Lambda(params, body, span(start))
        }

        private fun primary(): Expr {
            val t = cur
            return when {
                t.type == T.NUMBER -> { p++; number(t) }
                t.type == T.STRING -> { p++; StringTemplates.parse(src, lines, t.start, t.end) { from, to -> nested(from, to) } }
                t.type == T.IDENT -> keywordOrName(t)
                at("(") -> { p++; expr().also { expect(")") } }
                at("{") -> lambda()
                else -> fail("Unexpected '${shown()}'")
            }
        }

        private fun keywordOrName(t: Tok): Expr {
            p++
            return when (t.text) {
                "true", "false" -> BoolLit(t.text == "true", span(t.start))
                "null" -> fail("null isn't supported yet", t)
                "if" -> ifExpr(t.start)
                "when" -> whenExpr(t.start)
                "throw" -> { val v = expr(); ThrowExpr(v, span(t.start)) }
                "object", "class", "fun", "try", "return" -> fail("'${t.text}' isn't supported here", t)
                else -> Name(t.text, span(t.start))
            }
        }

        private fun ifExpr(start: Int): IfExpr {
            expect("(")
            val condition = expr()
            expect(")")
            val then = branch()
            val save = p
            accept(";")
            val otherwise = if (accept("else")) branch() else { p = save; null }
            return IfExpr(condition, then, otherwise, span(start))
        }

        private fun whenExpr(start: Int): WhenExpr {
            val subject = if (accept("(")) expr().also { expect(")") } else null
            expect("{")
            val branches = mutableListOf<WhenBranch>()
            while (!at("}")) {
                if (cur.type == T.EOF) fail("Missing '}'")
                val bStart = cur.start
                val conditions = if (accept("else")) null else buildList<Expr> {
                    do {
                        if (at("in") || at("is")) fail("'${cur.text}' conditions aren't supported yet")
                        add(expr())
                    } while (accept(","))
                }
                expect("->")
                branches += WhenBranch(conditions, branch(), span(bStart))
                while (accept(";")) Unit
            }
            expect("}")
            return WhenExpr(subject, branches, span(start))
        }

        private fun nested(from: Int, to: Int): Expr {
            val inner = Impl(path, src, lines, Lexer.lex(src, lines, from, to))
            val e = inner.expr()
            if (inner.cur.type != T.EOF) inner.fail("Unexpected '${inner.cur.text}' in string template")
            return e
        }

        private fun number(t: Tok): Expr {
            val raw = t.text.replace("_", "")
            val s = span(t.start)
            return try {
                when {
                    raw.startsWith("0x") || raw.startsWith("0X") -> {
                        val digits = raw.drop(2).removeSuffix("L")
                        val v = digits.toLong(16)
                        if (raw.endsWith("L") || v > Int.MAX_VALUE) LongLit(v, s) else IntLit(v.toInt(), s)
                    }
                    raw.endsWith("L") -> LongLit(raw.dropLast(1).toLong(), s)
                    raw.endsWith("f") || raw.endsWith("F") -> FloatLit(raw.dropLast(1).toFloat(), s)
                    raw.contains('.') -> DoubleLit(raw.toDouble(), s)
                    else -> IntLit(raw.toInt(), s)
                }
            } catch (_: NumberFormatException) {
                fail("Invalid number '${t.text}'", t)
            }
        }
    }
}
