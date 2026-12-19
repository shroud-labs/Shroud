package com.shroudlabs.shroud.engine.runtime.check

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.engine.runtime.Program
import com.shroudlabs.shroud.engine.runtime.ast.Call
import com.shroudlabs.shroud.engine.runtime.ast.Expr
import com.shroudlabs.shroud.engine.runtime.ast.ForStmt
import com.shroudlabs.shroud.engine.runtime.ast.FunDecl
import com.shroudlabs.shroud.engine.runtime.ast.Lambda
import com.shroudlabs.shroud.engine.runtime.ast.Member
import com.shroudlabs.shroud.engine.runtime.ast.Name
import com.shroudlabs.shroud.engine.runtime.ast.Node
import com.shroudlabs.shroud.engine.runtime.ast.PropDecl
import com.shroudlabs.shroud.engine.runtime.ast.Span
import com.shroudlabs.shroud.engine.runtime.ast.Stmt

/**
 * Static pass over a parsed program: reports names, calls, modifiers and arguments outside the
 * preview subset, so the agent can fix them before anything renders. It is deliberately permissive
 * about types; the evaluator reports type mistakes on the node that hits them.
 */
class SubsetChecker(private val program: Program) {
    private val out = mutableListOf<Diagnostic>()

    fun check(): List<Diagnostic> {
        checkEntry()
        for (fn in program.files.flatMap { it.functions }) {
            fn.params.forEach { p -> p.default?.let { expr(it, Scope(null)) } }
            block(fn.body, Scope(null).apply { fn.params.forEach { define(it.name) } })
        }
        for (dc in program.files.flatMap { it.dataClasses }) {
            dc.fields.forEach { f -> f.default?.let { expr(it, Scope(null)) } }
        }
        return out
    }

    private fun checkEntry() {
        val entry = program.entry
        val fn: FunDecl? = program.function(entry)
        when {
            fn == null -> error("The preview entry '$entry' wasn't found", null)
            !fn.isComposable -> error("The preview entry '$entry' must be @Composable", fn.span)
            fn.params.isNotEmpty() -> error("The preview entry '$entry' must take no parameters", fn.span)
        }
    }

    private class Scope(private val parent: Scope?) {
        private val names = HashSet<String>()
        fun define(name: String) { names += name }
        fun has(name: String): Boolean = name in names || parent?.has(name) == true
    }

    private fun block(stmts: List<Stmt>, scope: Scope) {
        for (s in stmts) when (s) {
            is PropDecl -> {
                expr(s.init, scope)
                scope.define(s.name)
            }
            is ForStmt -> {
                expr(s.iterable, scope)
                block(s.body, Scope(scope).apply { define(s.variable) })
            }
            else -> children(s).forEach { node(it, scope) }
        }
    }

    private fun node(n: Node, scope: Scope) {
        if (n is Expr) expr(n, scope) else block(listOf(n as Stmt), scope)
    }

    private fun expr(e: Expr, scope: Scope) {
        when (e) {
            is Name -> if (!scope.has(e.id) && e.id !in Builtins.NAMESPACES && e.id != "Unit") error(unknownName(e.id), e.span)
            is Lambda -> block(e.body, Scope(scope).apply {
                if (e.params.isEmpty()) define("it") else e.params.forEach { define(it) }
            })
            is Call -> call(e, scope)
            is Member -> member(e, scope)
            else -> children(e).forEach { node(it, scope) }
        }
    }

    private fun unknownName(id: String) =
        if (program.function(id) != null) "'$id' must be called, like $id()" else "Unknown name '$id'"

    private fun member(e: Member, scope: Scope) {
        val path = namespacePath(e.target)
        if (path != null && !scope.has(path.substringBefore('.'))) {
            if (!namespaceKnown(path, e.name)) error("Unknown '$path.${e.name}'", e.span)
            return
        }
        expr(e.target, scope)
    }

    private fun call(c: Call, scope: Scope) {
        c.args.forEach { expr(it.value, scope) }
        c.trailing?.let { expr(it, scope) }
        when (val callee = c.callee) {
            is Name -> callByName(callee.id, c, scope)
            is Member -> {
                if (isModifierChain(callee.target) && callee.name !in Builtins.MODIFIERS) {
                    error("Modifier.${callee.name} isn't supported in the preview yet", callee.span)
                }
                if (namespacePath(callee.target) == null) expr(callee.target, scope)
            }
            else -> expr(callee, scope)
        }
    }

    private fun callByName(name: String, c: Call, scope: Scope) {
        if (scope.has(name)) return
        val params: List<String>? = program.function(name)?.params?.map { it.name }
            ?: program.dataClass(name)?.fields?.map { it.name }
            ?: Builtins.COMPOSABLES[name]
        when {
            params != null -> c.args.mapNotNull { it.name }.filter { it !in params }.forEach {
                error("'$name' has no parameter '$it'", c.span)
            }
            name == Builtins.LAUNCHED_EFFECT || name in Builtins.FUNCTIONS || name in Builtins.LAZY_DSL -> Unit
            else -> error("Shroud can't preview '$name' yet", c.span)
        }
    }

    private fun isModifierChain(e: Expr): Boolean = when (e) {
        is Name -> e.id == "Modifier"
        is Call -> (e.callee as? Member)?.let { isModifierChain(it.target) } == true
        else -> false
    }

    /** `Color`, `MaterialTheme.colorScheme`, `Res.drawable`, ... when [e] names a builtin namespace. */
    private fun namespacePath(e: Expr): String? = when (e) {
        is Name -> e.id.takeIf { it in Builtins.NAMESPACES && it != "Modifier" && it != "CircleShape" }
        is Member -> namespacePath(e.target)?.let { "$it.${e.name}" }
        else -> null
    }

    private fun namespaceKnown(path: String, name: String): Boolean = when (path) {
        "Color" -> name in Builtins.COLORS
        "MaterialTheme" -> name == "colorScheme" || name == "typography"
        "MaterialTheme.colorScheme" -> name in Builtins.COLOR_ROLES
        "MaterialTheme.typography" -> name in Builtins.TYPOGRAPHY
        "Arrangement" -> name in Builtins.ARRANGEMENTS || name == "spacedBy"
        "Alignment" -> name in Builtins.ALIGNMENTS
        "FontWeight" -> name in Builtins.FONT_WEIGHTS
        "TextAlign" -> name in Builtins.TEXT_ALIGNS
        "Res" -> name == "drawable"
        "Res.drawable" -> true
        else -> false
    }

    private fun error(message: String, span: Span?) {
        out += Diagnostic(Severity.Error, message, span?.toSourceRange())
    }
}
