package com.shroud.spike.s2.parse

import com.itsaky.androidide.treesitter.TSNode
import com.itsaky.androidide.treesitter.TSParser
import com.itsaky.androidide.treesitter.TreeSitter
import com.itsaky.androidide.treesitter.kotlin.TSLanguageKotlin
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
import com.shroud.spike.s2.ast.SourceRange
import com.shroud.spike.s2.ast.Stmt
import com.shroud.spike.s2.ast.StrExpr
import com.shroud.spike.s2.ast.StrLit
import com.shroud.spike.s2.ast.StrPart
import com.shroud.spike.s2.ast.StrText

/** tree-sitter-kotlin (fwcd grammar) via the prebuilt AndroidIDE JNI bindings. */
class TreeSitterParser : SourceParser {
    override val name = "tree-sitter"

    private val parser: TSParser by lazy {
        TreeSitter.loadLibrary()
        TSParser().apply { language = TSLanguageKotlin.getInstance() }
    }

    override fun parse(file: String, source: String): KFile {
        val tree = parser.parseString(source)
        try {
            val root = tree.rootNode
            val scale = if (root.endByte >= source.length * 2 && source.isNotEmpty()) 2 else 1
            return Converter(source, LineIndex(file, source), scale).file(root)
        } finally {
            tree.close()
        }
    }

    override fun dump(source: String): String {
        val tree = parser.parseString(source)
        try { return tree.rootNode.nodeString } finally { tree.close() }
    }

    private class Converter(private val src: String, private val lines: LineIndex, private val scale: Int) {
        private fun TSNode.start() = startByte / scale
        private fun TSNode.end() = endByte / scale
        private fun TSNode.text() = src.substring(start(), end())
        private fun TSNode.range(): SourceRange = lines.range(start(), end())
        private fun TSNode.children(): List<TSNode> = List(childCount) { getChild(it) }
        private fun TSNode.named(): List<TSNode> = List(namedChildCount) { getNamedChild(it) }.filter { it.type != "comment" && it.type != "line_comment" && it.type != "multiline_comment" }
        private fun TSNode.child(type: String): TSNode? = named().firstOrNull { it.type == type }
        private fun fail(n: TSNode, msg: String): Nothing = throw ParseException(msg, n.range())

        fun file(root: TSNode): KFile {
            if (root.hasErrors()) {
                val err = findError(root)
                throw ParseException("Syntax error", err?.range())
            }
            return KFile(root.named().filter { it.type == "function_declaration" }.map(::function))
        }

        private fun findError(n: TSNode): TSNode? {
            if (n.isError || n.isMissing) return n
            return n.children().firstNotNullOfOrNull(::findError)
        }

        private fun function(n: TSNode): FunDecl {
            val composable = n.child("modifiers")?.text()?.contains("@Composable") == true
            val name = n.child("simple_identifier")?.text() ?: fail(n, "Function without name")
            val params = n.child("function_value_parameters")?.named()
                ?.filter { it.type == "parameter" }
                ?.map { p -> Param(p.child("simple_identifier")!!.text(), p.named().last().text()) }
                .orEmpty()
            val body = n.child("function_body") ?: fail(n, "Function without body")
            return FunDecl(name, composable, params, block(body), n.range())
        }

        /** function_body / lambda_literal / control_structure_body -> statements. */
        private fun block(n: TSNode): List<Stmt> {
            val holder = n.child("statements") ?: n.child("block")?.child("statements")
            return holder?.named()?.map(::statement).orEmpty()
        }

        private fun statement(n: TSNode): Stmt = when (n.type) {
            "property_declaration" -> {
                val kind = n.child("binding_pattern_kind")?.text() ?: n.children().first().text()
                val name = n.child("variable_declaration")?.child("simple_identifier")?.text() ?: fail(n, "Property without name")
                val delegate = n.child("property_delegate")
                val init = if (delegate != null) {
                    expr(delegate.named().first())
                } else {
                    val v = n.named().lastOrNull { it.type != "variable_declaration" && it.type != "binding_pattern_kind" && it.type != "modifiers" }
                        ?: fail(n, "Property without initializer")
                    expr(v)
                }
                PropDecl(kind == "var", name, delegate != null, init, n.range())
            }
            "assignment" -> {
                val target = n.named().first()
                val op = n.children().first { !it.isNamed || it.type == "assignment_and_operator" }.text()
                Assign(target.text().trim(), op, expr(n.named().last()), n.range())
            }
            "postfix_expression" -> {
                val op = n.children().last().text()
                val target = n.named().first()
                if ((op == "++" || op == "--") && target.type == "simple_identifier") {
                    val one = n.children().last()
                    Assign(target.text(), if (op == "++") "+=" else "-=", IntLit(1, one.range()), n.range())
                } else {
                    ExprStmt(expr(n), n.range())
                }
            }
            else -> expr(n).let { ExprStmt(it, it.range) }
        }

        private fun expr(n: TSNode): Expr = when (n.type) {
            "integer_literal" -> IntLit(n.text().replace("_", "").toInt(), n.range())
            "string_literal" -> string(n)
            "simple_identifier" -> Name(n.text(), n.range())
            "parenthesized_expression" -> expr(n.named().single())
            "navigation_expression" -> {
                val suffix = n.child("navigation_suffix") ?: fail(n, "Bad member access")
                Member(expr(n.named().first()), suffix.child("simple_identifier")!!.text(), n.range())
            }
            "additive_expression", "multiplicative_expression" -> {
                val op = n.children().first { !it.isNamed }.text()
                Binary(op, expr(n.named().first()), expr(n.named().last()), n.range())
            }
            "call_expression" -> call(n)
            "lambda_literal", "annotated_lambda" -> lambda(n)
            else -> fail(n, "Unsupported syntax '${n.type}'")
        }

        private fun call(n: TSNode): Call {
            val calleeNode = n.named().first()
            val suffix = n.child("call_suffix") ?: fail(n, "Bad call")
            val args = suffix.child("value_arguments")?.named()
                ?.filter { it.type == "value_argument" }
                ?.map { a ->
                    val parts = a.named()
                    val hasName = a.children().any { !it.isNamed && it.text() == "=" }
                    Arg(if (hasName) parts.first().text() else null, expr(parts.last()))
                }
            val trailing = suffix.child("annotated_lambda")?.let(::lambda)
            // The grammar nests `f(args) { }` as call(call(f, args), lambda); flatten it to one call.
            if (args == null && trailing != null && calleeNode.type == "call_expression") {
                val inner = call(calleeNode)
                if (inner.trailing == null) return Call(inner.callee, inner.args, trailing, n.range())
            }
            return Call(expr(calleeNode), args.orEmpty(), trailing, n.range())
        }

        private fun lambda(n: TSNode): Lambda {
            val lit = if (n.type == "lambda_literal") n else n.child("lambda_literal") ?: fail(n, "Bad lambda")
            return Lambda(block(lit), lit.range())
        }

        /** String content is anonymous in this grammar, so literal text is read from the gaps between interpolations. */
        private fun string(n: TSNode): StrLit {
            val parts = mutableListOf<StrPart>()
            var cursor = n.start() + 1
            fun literal(until: Int) {
                var t = src.substring(cursor, until)
                if (t.endsWith("\${")) t = t.dropLast(2) else if (t.endsWith("$")) t = t.dropLast(1)
                if (t.isNotEmpty()) parts += StrText(unescape(t))
            }
            for (c in n.named()) {
                literal(c.start())
                parts += when (c.type) {
                    "interpolated_identifier" -> StrExpr(Name(c.text(), c.range()))
                    "interpolated_expression" -> StrExpr(expr(c.named().single()))
                    else -> fail(c, "Unsupported string part '${c.type}'")
                }
                cursor = c.end()
                if (c.type == "interpolated_expression" && src[cursor] == '}') cursor++
            }
            literal(n.end() - 1)
            return StrLit(parts, n.range())
        }

        private fun unescape(s: String): String = buildString {
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    append(when (val e = s[i + 1]) { 'n' -> '\n'; 't' -> '\t'; else -> e })
                    i += 2
                } else {
                    append(c); i++
                }
            }
        }
    }
}
