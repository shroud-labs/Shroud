package com.shroudlabs.shroud.engine.runtime.render

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import com.shroudlabs.shroud.engine.runtime.ast.Call
import com.shroudlabs.shroud.engine.runtime.ast.ExprStmt
import com.shroudlabs.shroud.engine.runtime.ast.ForStmt
import com.shroudlabs.shroud.engine.runtime.ast.IfExpr
import com.shroudlabs.shroud.engine.runtime.ast.Member
import com.shroudlabs.shroud.engine.runtime.ast.Name
import com.shroudlabs.shroud.engine.runtime.ast.PropDecl
import com.shroudlabs.shroud.engine.runtime.ast.Span
import com.shroudlabs.shroud.engine.runtime.ast.Stmt
import com.shroudlabs.shroud.engine.runtime.ast.WhenExpr
import com.shroudlabs.shroud.engine.runtime.eval.Budget
import com.shroudlabs.shroud.engine.runtime.eval.BudgetExceeded
import com.shroudlabs.shroud.engine.runtime.eval.Env
import com.shroudlabs.shroud.engine.runtime.eval.EvalException
import com.shroudlabs.shroud.engine.runtime.eval.Evaluator
import com.shroudlabs.shroud.engine.runtime.eval.LambdaValue

/**
 * Draws [host]'s program. Each node is resolved inside a guard, so a failing node becomes a
 * placeholder while its siblings keep rendering; nothing the wrapped app does can throw out of here.
 */
@Composable
fun InterpretedPreviewContent(host: RuntimeHost, modifier: Modifier = Modifier, darkTheme: Boolean = isSystemInDarkTheme()) {
    MaterialTheme(colorScheme = if (darkTheme) darkColorScheme() else lightColorScheme()) {
        Surface(modifier.fillMaxSize().onGloballyPositioned { host.tracker.setRoot(it) }) {
            val ctx = RenderCtx(host, MaterialTheme.colorScheme, MaterialTheme.typography)
            Box {
                val entry = host.program.entryFunction
                if (entry == null) {
                    ErrorNode(ctx, "There is no @Composable ${host.program.entry}() to preview", null)
                } else {
                    RenderBlock(ctx, entry.body, Env(null))
                }
            }
        }
    }
}

private fun RenderCtx.evaluator() = Evaluator(host.program, Budget.COMPOSITION.budget(), allowStateWrites = false)

@Composable
internal fun RenderBlock(ctx: RenderCtx, stmts: List<Stmt>, env: Env) {
    for (s in stmts) RenderStmt(ctx, s, env)
}

@Composable
internal fun RenderLambda(ctx: RenderCtx, fn: LambdaValue, args: List<Any?>) {
    val params = fn.lambda.params
    val env = Env(fn.env)
    when {
        params.isEmpty() && args.size == 1 -> env.defineVal("it", args[0])
        params.size == args.size -> params.forEachIndexed { i, p -> if (p != "_") env.defineVal(p, args[i]) }
        params.isNotEmpty() -> {
            ErrorNode(ctx, "This block takes ${params.size} values but gets ${args.size}", fn.lambda.span)
            return
        }
    }
    RenderBlock(ctx, fn.lambda.body, env)
}

@Composable
private fun RenderStmt(ctx: RenderCtx, s: Stmt, env: Env) {
    val expr = (s as? ExprStmt)?.expr
    when {
        s is PropDecl -> DeclareProperty(ctx, s, env)
        s is ForStmt -> Guarded(ctx, s.span, { ctx.evaluator().run { iterate(eval(s.iterable, env), s.iterable.span).toList() } }) { items ->
            items.forEachIndexed { i, item ->
                key(i) { RenderBlock(ctx, s.body, Env(env).apply { defineVal(s.variable, item) }) }
            }
        }
        expr is Call && isForEach(expr) -> RenderForEach(ctx, expr, env)
        expr is Call -> RenderCall(ctx, expr, env)
        expr is IfExpr -> Guarded(ctx, expr.span, { if (ctx.evaluator().condition(expr.condition, env)) 0 else 1 }) { branch ->
            val body = if (branch == 0) expr.then else expr.otherwise
            if (body != null) key(branch) { RenderBlock(ctx, body, Env(env)) }
        }
        expr is WhenExpr -> Guarded(ctx, expr.span, { chooseBranch(ctx, expr, env) }) { branch ->
            if (branch >= 0) key(branch) { RenderBlock(ctx, expr.branches[branch].body, Env(env)) }
        }
        else -> Guarded(ctx, s.span, { ctx.evaluator().execOne(s, env) }) { }
    }
}

private fun chooseBranch(ctx: RenderCtx, e: WhenExpr, env: Env): Int {
    val ev = ctx.evaluator()
    val subject = e.subject?.let { ev.eval(it, env) }
    return e.branches.indexOfFirst { b ->
        b.conditions == null || b.conditions.any { c ->
            if (e.subject == null) ev.condition(c, env) else ev.eval(c, env) == subject
        }
    }
}

private fun isForEach(c: Call): Boolean =
    (c.callee as? Member)?.name == "forEach" && c.trailing != null && c.args.isEmpty()

/** `items.forEach { Text(it) }` draws each item, unlike the evaluator's non-UI forEach. */
@Composable
private fun RenderForEach(ctx: RenderCtx, c: Call, env: Env) {
    val target = (c.callee as Member).target
    Guarded(ctx, c.span, { ctx.evaluator().run { iterate(eval(target, env), target.span).toList() } }) { items ->
        val block = LambdaValue(c.trailing!!, env)
        items.forEachIndexed { i, item -> key(i) { RenderLambda(ctx, block, listOf(item)) } }
    }
}

/** Runs [compute] in the guard; draws [content] with the result, or a placeholder for the failure. */
@Composable
private fun <T> Guarded(ctx: RenderCtx, span: Span, compute: () -> T, content: @Composable (T) -> Unit) {
    ctx.host.guard(compute).fold(
        onSuccess = { content(it) },
        onFailure = { ErrorNode(ctx, ctx.host.describe(it, span), span, hung = it is BudgetExceeded) },
    )
}

@Composable
private fun DeclareProperty(ctx: RenderCtx, s: PropDecl, env: Env) {
    val remembered = (s.init as? Call)?.takeIf { (it.callee as? Name)?.id == "remember" && !env.has("remember") }
    val result: Result<Any?> = when {
        remembered != null -> {
            val keys = ctx.host.guard { remembered.args.map { ctx.evaluator().eval(it.value, env) } }
            keys.fold(
                onSuccess = { k -> remember(*k.toTypedArray()) { ctx.host.guard { initRemembered(ctx, remembered, env) } } },
                onFailure = { Result.failure(it) },
            )
        }
        s.delegated -> Result.failure(EvalException("'by' needs remember { mutableStateOf(...) }", s.span))
        else -> ctx.host.guard { ctx.evaluator().eval(s.init, env) }
    }
    result.fold(
        onSuccess = { v ->
            @Suppress("UNCHECKED_CAST")
            val state = v as? MutableState<Any?>
            when {
                s.delegated && state == null -> FailedProperty(ctx, s, env, EvalException("'by remember' needs mutableStateOf(...)", s.span))
                s.delegated -> env.defineState(s.name, state!!)
                s.mutable -> env.defineVar(s.name, v)
                else -> env.defineVal(s.name, v)
            }
        },
        onFailure = { FailedProperty(ctx, s, env, it) },
    )
}

private fun initRemembered(ctx: RenderCtx, c: Call, env: Env): Any? {
    val body = c.trailing ?: throw EvalException("remember needs a { } block", c.span)
    return ctx.evaluator().exec(body.body, Env(env))
}

@Composable
private fun FailedProperty(ctx: RenderCtx, s: PropDecl, env: Env, t: Throwable) {
    val message = ctx.host.describe(t, s.span)
    env.defineBroken(s.name, message)
    ErrorNode(ctx, message, s.span, hung = t is BudgetExceeded)
}

@Composable
internal fun RenderCall(ctx: RenderCtx, call: Call, env: Env) {
    val broken = ctx.host.broken[call.span]
    if (broken != null) {
        ErrorNode(ctx, broken, call.span, report = false)
        return
    }
    val resolver = Resolver(ctx, env)
    ctx.host.guard { resolver.resolve(call) }.fold(
        onSuccess = { Draw(ctx, it, call.span, resolver.shroudId) },
        onFailure = { ErrorNode(ctx, ctx.host.describe(it, call.span), call.span, hung = it is BudgetExceeded) },
    )
}
