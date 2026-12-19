package com.shroudlabs.shroud.engine.runtime.eval

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import com.shroudlabs.shroud.engine.runtime.Program
import com.shroudlabs.shroud.engine.runtime.ast.Arg
import com.shroudlabs.shroud.engine.runtime.ast.Assign
import com.shroudlabs.shroud.engine.runtime.ast.Binary
import com.shroudlabs.shroud.engine.runtime.ast.BoolLit
import com.shroudlabs.shroud.engine.runtime.ast.Call
import com.shroudlabs.shroud.engine.runtime.ast.DoubleLit
import com.shroudlabs.shroud.engine.runtime.ast.Expr
import com.shroudlabs.shroud.engine.runtime.ast.ExprStmt
import com.shroudlabs.shroud.engine.runtime.ast.FloatLit
import com.shroudlabs.shroud.engine.runtime.ast.FunDecl
import com.shroudlabs.shroud.engine.runtime.ast.ForStmt
import com.shroudlabs.shroud.engine.runtime.ast.IfExpr
import com.shroudlabs.shroud.engine.runtime.ast.Index
import com.shroudlabs.shroud.engine.runtime.ast.IntLit
import com.shroudlabs.shroud.engine.runtime.ast.Lambda
import com.shroudlabs.shroud.engine.runtime.ast.LongLit
import com.shroudlabs.shroud.engine.runtime.ast.Member
import com.shroudlabs.shroud.engine.runtime.ast.Name
import com.shroudlabs.shroud.engine.runtime.ast.PropDecl
import com.shroudlabs.shroud.engine.runtime.ast.Span
import com.shroudlabs.shroud.engine.runtime.ast.Stmt
import com.shroudlabs.shroud.engine.runtime.ast.StrExpr
import com.shroudlabs.shroud.engine.runtime.ast.StrLit
import com.shroudlabs.shroud.engine.runtime.ast.StrText
import com.shroudlabs.shroud.engine.runtime.ast.ThrowExpr
import com.shroudlabs.shroud.engine.runtime.ast.Unary
import com.shroudlabs.shroud.engine.runtime.ast.WhenExpr
import com.shroudlabs.shroud.engine.runtime.ast.WhileStmt
import com.shroudlabs.shroud.engine.runtime.check.Builtins

/**
 * Evaluates non-composable code. Every name resolves against the program or the fixed whitelist in
 * [Builtins]: no reflection, no JNI, no Android APIs (see brain/topics/play-policy.md).
 * [allowStateWrites] is false while composing, because writing state during composition loops.
 */
class Evaluator(
    val program: Program,
    val budget: Budget,
    private val allowStateWrites: Boolean,
) {
    private val members = Members(this)

    fun eval(e: Expr, env: Env): Any? {
        budget.tick(e.span)
        return when (e) {
            is IntLit -> e.value
            is LongLit -> e.value
            is FloatLit -> e.value
            is DoubleLit -> e.value
            is BoolLit -> e.value
            is StrLit -> buildString {
                for (part in e.parts) when (part) {
                    is StrText -> append(part.text)
                    is StrExpr -> append(display(eval(part.expr, env)))
                }
            }
            is Name -> name(e, env)
            is Member -> members.property(eval(e.target, env), e.name, e.span)
            is Index -> members.index(eval(e.target, env), eval(e.index, env), e.span)
            is Binary -> binary(e, env)
            is Unary -> unary(e.op, eval(e.operand, env), e.span)
            is Call -> call(e, env)
            is Lambda -> LambdaValue(e, env)
            is IfExpr -> if (condition(e.condition, env)) exec(e.then, Env(env)) else e.otherwise?.let { exec(it, Env(env)) } ?: Unit
            is WhenExpr -> whenExpr(e, env)
            is ThrowExpr -> throw InterpretedThrow(
                (eval(e.value, env) as? ExceptionValue)?.message ?: throw EvalException("Only exceptions can be thrown", e.value.span),
                e.span,
            )
        }
    }

    /** Runs statements and returns the last expression's value, like a Kotlin block. */
    fun exec(stmts: List<Stmt>, env: Env): Any? {
        var last: Any? = Unit
        for (s in stmts) last = execOne(s, env)
        return last
    }

    fun execOne(s: Stmt, env: Env): Any? {
        budget.tick(s.span)
        when (s) {
            is ExprStmt -> return eval(s.expr, env)
            is PropDecl -> {
                if (s.delegated) throw EvalException("'by remember' is only allowed directly in a composable", s.span)
                val v = eval(s.init, env)
                if (s.mutable) env.defineVar(s.name, v) else env.defineVal(s.name, v)
            }
            is Assign -> assign(s, env)
            is ForStmt -> for (item in iterate(eval(s.iterable, env), s.iterable.span)) {
                val loopEnv = Env(env)
                loopEnv.defineVal(s.variable, item)
                exec(s.body, loopEnv)
            }
            is WhileStmt -> while (condition(s.condition, env)) exec(s.body, Env(env))
        }
        return Unit
    }

    fun condition(e: Expr, env: Env): Boolean =
        eval(e, env) as? Boolean ?: throw EvalException("A condition must be true or false", e.span)

    fun iterate(v: Any?, span: Span): Iterable<Any?> = when (v) {
        is List<*> -> v
        is IntProgression -> v
        is String -> v.map { it.toString() }
        else -> throw EvalException("Can't loop over this value", span)
    }

    fun invoke(fn: LambdaValue, args: List<Any?>, span: Span): Any? = budget.nested(span) {
        val lambdaEnv = Env(fn.env)
        val params = fn.lambda.params
        when {
            params.isEmpty() && args.size == 1 -> lambdaEnv.defineVal("it", args[0])
            params.size == args.size -> params.forEachIndexed { i, p -> if (p != "_") lambdaEnv.defineVal(p, args[i]) }
            params.isNotEmpty() -> throw EvalException("This function takes ${params.size} values, got ${args.size}", span)
        }
        exec(fn.lambda.body, lambdaEnv)
    }

    private fun name(e: Name, env: Env): Any? = when {
        env.has(e.id) -> env.get(e.id, e.span)
        e.id == "Unit" -> Unit
        e.id == "Modifier" -> ModifierValue()
        e.id == "CircleShape" -> ShapeValue.Circle
        e.id in Builtins.NAMESPACES -> Namespace(e.id)
        else -> throw EvalException("Unknown name '${e.id}'", e.span)
    }

    private fun assign(s: Assign, env: Env) {
        val target = s.target
        fun combined(old: () -> Any?): Any? {
            val rhs = eval(s.value, env)
            return if (s.op == "=") rhs else arithmetic(s.op.dropLast(1), old(), rhs, s.span)
        }
        when (target) {
            is Name -> {
                if (!allowStateWrites && env.isState(target.id)) throw stateWriteInComposition(s.span)
                env.set(target.id, combined { env.get(target.id, target.span) }, s.span)
            }
            is Member -> {
                val owner = eval(target.target, env)
                @Suppress("UNCHECKED_CAST")
                val state = owner as? MutableState<Any?>
                if (state == null || target.name != "value") throw EvalException("Only state values can be changed here", s.span)
                if (!allowStateWrites) throw stateWriteInComposition(s.span)
                state.value = combined { state.value }
            }
            else -> throw EvalException("Can't assign to this", s.span)
        }
    }

    private fun stateWriteInComposition(span: Span) =
        EvalException("Changing state while drawing isn't allowed; change it in onClick or LaunchedEffect", span)

    private fun whenExpr(e: WhenExpr, env: Env): Any? {
        val subject = e.subject?.let { eval(it, env) }
        for (branch in e.branches) {
            val matches = branch.conditions == null || branch.conditions.any { c ->
                if (e.subject == null) condition(c, env) else eval(c, env) == subject
            }
            if (matches) return exec(branch.body, Env(env))
        }
        return Unit
    }

    fun call(c: Call, env: Env): Any? {
        val callee = c.callee
        if (callee is Member) return members.method(callee, c, env)
        val name = (callee as? Name)?.id ?: throw EvalException("Shroud can't run this call", c.span)
        if (env.has(name)) {
            val fn = env.get(name, callee.span) as? LambdaValue ?: throw EvalException("'$name' isn't a function", c.span)
            return invoke(fn, positional(c, env), c.span)
        }
        program.dataClass(name)?.let { decl ->
            val values = bindArgs(decl.fields.map { it.name }, c, env, name)
            return DataValue(name, decl.fields.map { f ->
                f.name to (values[f.name] ?: f.default?.let { eval(it, env) } ?: throw EvalException("Missing value for '${f.name}'", c.span))
            })
        }
        program.function(name)?.let { fn ->
            if (fn.isComposable) throw EvalException("'$name' draws UI; call it directly inside a composable", c.span)
            return budget.nested(c.span) { exec(fn.body, bindFunction(fn, c, env)) }
        }
        return BuiltinFunctions.call(this, name, c, env)
    }

    /** A fresh top-level scope for [fn] with its parameters bound; defaults may use earlier parameters. */
    fun bindFunction(fn: FunDecl, c: Call, env: Env): Env {
        val values = bindArgs(fn.params.map { it.name }, c, env, fn.name)
        val fnEnv = Env(null)
        for (p in fn.params) {
            val v = if (p.name in values) values[p.name] else p.default?.let { eval(it, fnEnv) }
                ?: throw EvalException("Missing value for '${p.name}'", c.span)
            fnEnv.defineVal(p.name, v)
        }
        return fnEnv
    }

    fun positional(c: Call, env: Env): List<Any?> {
        if (c.args.any { it.name != null }) throw EvalException("Named arguments aren't supported here", c.span)
        return c.args.map { eval(it.value, env) } + listOfNotNull(c.trailing?.let { LambdaValue(it, env) })
    }

    /** Binds positional and named arguments (plus a trailing lambda as the last parameter) to [params]. */
    fun bindArgs(params: List<String>, c: Call, env: Env, what: String): Map<String, Any?> =
        bindExprs(params, c.args, c.trailing, c.span, what).mapValues { (_, e) -> eval(e, env) }

    private fun binary(e: Binary, env: Env): Any? {
        when (e.op) {
            "&&" -> return condition(e.left, env) && condition(e.right, env)
            "||" -> return condition(e.left, env) || condition(e.right, env)
        }
        val l = eval(e.left, env)
        val r = eval(e.right, env)
        return when (e.op) {
            "==" -> numericEquals(l, r)
            "!=" -> !numericEquals(l, r)
            "<", ">", "<=", ">=" -> compare(e.op, l, r, e.span)
            "..", "..<", "until", "downTo", "step" -> ranges(e.op, l, r, e.span)
            else -> arithmetic(e.op, l, r, e.span)
        }
    }

    private fun unary(op: String, v: Any?, span: Span): Any? = when {
        op == "!" && v is Boolean -> !v
        op == "-" && v is Int -> -v
        op == "-" && v is Long -> -v
        op == "-" && v is Float -> -v
        op == "-" && v is Double -> -v
        op == "+" && v is Number -> v
        else -> throw EvalException("Can't apply '$op' to this value", span)
    }
}

internal fun bindExprs(params: List<String>, args: List<Arg>, trailing: Lambda?, span: Span, what: String): Map<String, Expr> {
    val out = LinkedHashMap<String, Expr>()
    var position = 0
    for (arg in args) {
        val key = arg.name ?: params.getOrNull(position++) ?: throw EvalException("Too many arguments for '$what'", span)
        if (key !in params) throw EvalException("'$what' has no parameter '$key'", arg.value.span)
        if (key in out) throw EvalException("'$key' is given twice", arg.value.span)
        out[key] = arg.value
    }
    if (trailing != null) {
        val last = params.lastOrNull { it !in out } ?: throw EvalException("'$what' doesn't take a trailing block", trailing.span)
        out[last] = trailing
    }
    return out
}

internal fun newState(initial: Any?): MutableState<Any?> = mutableStateOf(initial)
