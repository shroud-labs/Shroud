package com.shroudlabs.shroud.engine.runtime.eval

import com.shroudlabs.shroud.engine.runtime.Program
import com.shroudlabs.shroud.engine.runtime.ast.Call
import com.shroudlabs.shroud.engine.runtime.ast.ExprStmt
import com.shroudlabs.shroud.engine.runtime.ast.ForStmt
import com.shroudlabs.shroud.engine.runtime.ast.IfExpr
import com.shroudlabs.shroud.engine.runtime.ast.Name
import com.shroudlabs.shroud.engine.runtime.ast.Stmt
import com.shroudlabs.shroud.engine.runtime.ast.WhileStmt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/**
 * Runs a `LaunchedEffect` body. `delay(ms)` is the only suspension point; it may appear at statement
 * level, also inside `if`, `for` and `while`. Each stretch of code between delays gets a fresh budget,
 * so a ticking `while (true) { delay(1000); ... }` is fine but a loop without a delay is stopped.
 */
internal class EffectRunner(private val program: Program) {
    private var ev = fresh()

    private fun fresh() = Evaluator(program, Budget.EFFECT_SEGMENT.budget(), allowStateWrites = true)

    suspend fun run(stmts: List<Stmt>, env: Env) {
        block(stmts, Env(env))
    }

    private suspend fun block(stmts: List<Stmt>, env: Env) {
        for (s in stmts) {
            currentCoroutineContext().ensureActive()
            statement(s, env)
        }
    }

    private suspend fun statement(s: Stmt, env: Env) {
        val expr = (s as? ExprStmt)?.expr
        when {
            expr is Call && isDelay(expr, env) -> {
                val ms = ev.positional(expr, env).singleOrNull() as? Number
                    ?: throw EvalException("delay needs a number of milliseconds", expr.span)
                delay(ms.toLong())
                ev = fresh()
            }
            expr is IfExpr -> when {
                ev.condition(expr.condition, env) -> block(expr.then, Env(env))
                expr.otherwise != null -> block(expr.otherwise, Env(env))
            }
            s is WhileStmt -> while (ev.condition(s.condition, env)) block(s.body, Env(env))
            s is ForStmt -> for (item in ev.iterate(ev.eval(s.iterable, env), s.iterable.span)) {
                val loopEnv = Env(env)
                loopEnv.defineVal(s.variable, item)
                block(s.body, loopEnv)
            }
            else -> ev.execOne(s, env)
        }
    }

    private fun isDelay(c: Call, env: Env) = (c.callee as? Name)?.id == "delay" && !env.has("delay")
}
