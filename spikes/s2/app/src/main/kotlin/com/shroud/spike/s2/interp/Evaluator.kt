package com.shroud.spike.s2.interp

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import com.shroud.spike.s2.ast.Assign
import com.shroud.spike.s2.ast.Binary
import com.shroud.spike.s2.ast.Call
import com.shroud.spike.s2.ast.Expr
import com.shroud.spike.s2.ast.ExprStmt
import com.shroud.spike.s2.ast.IntLit
import com.shroud.spike.s2.ast.Lambda
import com.shroud.spike.s2.ast.Member
import com.shroud.spike.s2.ast.Name
import com.shroud.spike.s2.ast.PropDecl
import com.shroud.spike.s2.ast.SourceRange
import com.shroud.spike.s2.ast.Stmt
import com.shroud.spike.s2.ast.StrExpr
import com.shroud.spike.s2.ast.StrLit
import com.shroud.spike.s2.ast.StrText

/**
 * Evaluates non-composable expressions and statements. Every call resolves against the fixed
 * whitelist below: no reflection, no JNI, no Android APIs (see brain/topics/play-policy.md).
 */
class Evaluator(private var budget: Int = DEFAULT_BUDGET) {

    fun eval(e: Expr, env: Env): Any? {
        tick(e.range)
        return when (e) {
            is IntLit -> e.value
            is StrLit -> buildString {
                for (part in e.parts) when (part) {
                    is StrText -> append(part.text)
                    is StrExpr -> append(display(eval(part.expr, env)))
                }
            }
            is Name -> when {
                env.has(e.id) -> env.get(e.id, e.range)
                e.id == "Modifier" -> ModifierValue()
                else -> throw EvalException("Unknown name '${e.id}'", e.range)
            }
            is Member -> member(eval(e.target, env), e.name, e.range)
            is Binary -> binary(e.op, eval(e.left, env), eval(e.right, env), e.range)
            is Call -> call(e, env)
            is Lambda -> LambdaValue(e, env)
        }
    }

    fun exec(stmts: List<Stmt>, env: Env): Any? {
        var last: Any? = Unit
        for (s in stmts) {
            tick(s.range)
            last = when (s) {
                is ExprStmt -> eval(s.expr, env)
                is PropDecl -> {
                    if (s.delegated) throw EvalException("Delegated properties are only allowed in composables", s.range)
                    val v = eval(s.init, env)
                    if (s.mutable) env.defineVar(s.name, v) else env.defineVal(s.name, v)
                    Unit
                }
                is Assign -> {
                    val rhs = eval(s.value, env)
                    val v = if (s.op == "=") rhs else binary(s.op.dropLast(1), env.get(s.name, s.range), rhs, s.range)
                    env.set(s.name, v, s.range)
                    Unit
                }
            }
        }
        return last
    }

    /** Runs `remember { ... }`'s block; the result must be a MutableState for `by` delegation. */
    @Suppress("UNCHECKED_CAST")
    fun rememberedState(init: Expr, env: Env): MutableState<Any?> {
        val call = init as? Call
        if (call == null || (call.callee as? Name)?.id != "remember" || call.trailing == null) {
            throw EvalException("Only 'by remember { mutableStateOf(...) }' is supported", init.range)
        }
        val value = exec(call.trailing.body, Env(env))
        return value as? MutableState<Any?>
            ?: throw EvalException("remember { } must return mutableStateOf(...)", init.range)
    }

    private fun call(c: Call, env: Env): Any? {
        val callee = c.callee
        if (callee is Name) {
            return when (callee.id) {
                "mutableStateOf" -> mutableStateOf(eval(single(c), env))
                else -> throw EvalException("Shroud can't run '${callee.id}' here", c.range)
            }
        }
        if (callee is Member) {
            val target = eval(callee.target, env)
            if (target is ModifierValue) return modifier(target, callee.name, c, env)
        }
        throw EvalException("Unsupported call", c.range)
    }

    private fun modifier(m: ModifierValue, name: String, c: Call, env: Env): ModifierValue = when (name) {
        "padding" -> {
            val dp = eval(single(c), env) as? DpValue ?: throw EvalException("padding needs a dp value", c.range)
            m.copy(ops = m.ops + PaddingOp(dp.value))
        }
        "fillMaxWidth" -> m.copy(ops = m.ops + FillMaxWidthOp)
        "fillMaxSize" -> m.copy(ops = m.ops + FillMaxSizeOp)
        "shroudId" -> m.also { eval(single(c), env) as? String ?: throw EvalException("shroudId needs a String", c.range) }
        else -> throw EvalException("Modifier.$name isn't supported yet", c.range)
    }

    private fun member(target: Any?, name: String, range: SourceRange): Any? = when {
        target is Int && name == "dp" -> DpValue(target.toFloat())
        target is String && name == "length" -> target.length
        else -> throw EvalException("Unknown property '$name'", range)
    }

    private fun binary(op: String, l: Any?, r: Any?, range: SourceRange): Any? = when {
        l is Int && r is Int -> when (op) {
            "+" -> l + r
            "-" -> l - r
            "*" -> l * r
            "/" -> if (r == 0) throw EvalException("Division by zero", range) else l / r
            "%" -> if (r == 0) throw EvalException("Division by zero", range) else l % r
            else -> throw EvalException("Unsupported operator '$op'", range)
        }
        l is String && op == "+" -> l + display(r)
        else -> throw EvalException("Can't apply '$op' to these values", range)
    }

    private fun single(c: Call): Expr =
        c.args.singleOrNull()?.value ?: throw EvalException("Expected exactly one argument", c.range)

    private fun tick(range: SourceRange) {
        if (--budget < 0) throw BudgetExceeded(range)
    }

    companion object {
        const val DEFAULT_BUDGET = 10_000

        fun display(v: Any?): String = when (v) {
            is DpValue -> "${v.value}.dp"
            Unit -> "kotlin.Unit"
            else -> v.toString()
        }
    }
}
