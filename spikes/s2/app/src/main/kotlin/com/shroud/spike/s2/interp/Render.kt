package com.shroud.spike.s2.interp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.shroud.spike.s2.ast.Assign
import com.shroud.spike.s2.ast.Call
import com.shroud.spike.s2.ast.Expr
import com.shroud.spike.s2.ast.ExprStmt
import com.shroud.spike.s2.ast.FunDecl
import com.shroud.spike.s2.ast.KFile
import com.shroud.spike.s2.ast.Lambda
import com.shroud.spike.s2.ast.Name
import com.shroud.spike.s2.ast.PropDecl
import com.shroud.spike.s2.ast.SourceRange
import com.shroud.spike.s2.ast.Stmt
import kotlin.coroutines.cancellation.CancellationException

/** Node resolved outside composition (where try/catch is allowed), then rendered with Shroud-owned composables. */
internal sealed interface Resolved
internal class RText(val text: String, val modifier: ModifierValue) : Resolved
internal class RButton(val onClick: () -> Unit, val modifier: ModifierValue, val content: Lambda?, val env: Env) : Resolved
internal class RLayout(val kind: String, val modifier: ModifierValue, val content: Lambda?, val env: Env) : Resolved
internal class RUserFn(val fn: FunDecl, val env: Env) : Resolved
internal class RError(val message: String, val range: SourceRange) : Resolved

class Interpreter(
    file: KFile,
    val tracker: NodeTracker,
    private val onRuntimeError: (String) -> Unit,
) {
    private val functions = file.functions.associateBy { it.name }

    fun function(name: String): FunDecl? = functions[name]

    internal fun <T> guard(range: SourceRange, block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: StackOverflowError) {
        Result.failure(EvalException("Too much recursion", range))
    } catch (e: Exception) {
        Result.failure(e)
    }

    internal fun runLambda(lambda: LambdaValue) {
        guard(lambda.lambda.range) { Evaluator().exec(lambda.lambda.body, Env(lambda.env)) }
            .onFailure { onRuntimeError(describe(it, lambda.lambda.range)) }
    }

    internal fun resolve(call: Call, env: Env, depth: Int): Resolved {
        val result = guard(call.range) { resolveUnguarded(call, env, depth) }
        return result.getOrElse { RError(describe(it, call.range), call.range) }
    }

    private fun resolveUnguarded(call: Call, env: Env, depth: Int): Resolved {
        val name = (call.callee as? Name)?.id
            ?: throw EvalException("Shroud can't preview this call", call.range)
        val ev = Evaluator()
        fun arg(argName: String, position: Int): Expr? =
            call.args.firstOrNull { it.name == argName }?.value
                ?: call.args.getOrNull(position)?.takeIf { it.name == null }?.value
        fun modifier(): ModifierValue = arg("modifier", -1)?.let {
            ev.eval(it, env) as? ModifierValue ?: throw EvalException("modifier must be a Modifier", it.range)
        } ?: ModifierValue()
        fun content(): Lambda? = call.trailing ?: (arg("content", -1) as? Lambda)

        return when (name) {
            "Text" -> {
                val e = arg("text", 0) ?: throw EvalException("Text needs text", call.range)
                val v = ev.eval(e, env) as? String ?: throw EvalException("Text needs a String", e.range)
                RText(v, modifier())
            }
            "Button" -> {
                val e = arg("onClick", 0) ?: throw EvalException("Button needs onClick", call.range)
                val lambda = ev.eval(e, env) as? LambdaValue ?: throw EvalException("onClick must be a lambda", e.range)
                RButton({ runLambda(lambda) }, modifier(), content(), env)
            }
            "Column", "Row" -> RLayout(name, modifier(), content(), env)
            else -> {
                val fn = functions[name]?.takeIf { it.isComposable }
                    ?: throw EvalException("Shroud can't preview '$name' yet", call.range)
                if (depth > MAX_DEPTH) throw EvalException("Too many nested composables", call.range)
                val fnEnv = Env(null)
                fn.params.forEach { p ->
                    val e = call.args.firstOrNull { it.name == p.name }?.value
                        ?: call.args.getOrNull(fn.params.indexOf(p))?.takeIf { it.name == null }?.value
                        ?: throw EvalException("Missing argument '${p.name}'", call.range)
                    fnEnv.defineVal(p.name, ev.eval(e, env))
                }
                RUserFn(fn, fnEnv)
            }
        }
    }

    internal fun describe(t: Throwable, fallback: SourceRange): String = when (t) {
        is EvalException -> "${t.message} (${(t.range ?: fallback).label()})"
        is BudgetExceeded -> "Took too long to run (${(t.at ?: fallback).label()})"
        else -> "${t::class.simpleName}: ${t.message} (${fallback.label()})"
    }

    companion object {
        const val MAX_DEPTH = 32
    }
}

@Composable
fun RenderEntry(interp: Interpreter, entry: String, modifier: Modifier = Modifier) {
    val fn = interp.function(entry)
    Column(modifier) {
        if (fn == null) {
            ErrorNode("No @Composable fun $entry() found", Modifier)
        } else {
            RenderBlock(interp, fn.body, Env(null), depth = 0)
        }
    }
}

@Composable
private fun RenderBlock(interp: Interpreter, stmts: List<Stmt>, parent: Env, depth: Int) {
    val env = Env(parent)
    for (s in stmts) RenderStmt(interp, s, env, depth)
}

@Composable
private fun RenderStmt(interp: Interpreter, s: Stmt, env: Env, depth: Int) {
    when (s) {
        is PropDecl -> DeclareProperty(interp, s, env)
        is ExprStmt -> {
            val call = s.expr as? Call
            if (call == null) {
                ErrorNode("Shroud can't preview this expression", interp.tracker.track(s.range))
            } else {
                RenderCall(interp, call, env, depth)
            }
        }
        is Assign -> ErrorNode("Changing state while drawing isn't allowed", interp.tracker.track(s.range))
    }
}

@Composable
private fun DeclareProperty(interp: Interpreter, s: PropDecl, env: Env) {
    if (s.delegated) {
        val state: Result<MutableState<Any?>> = remember(s) {
            interp.guard(s.range) { Evaluator().rememberedState(s.init, env) }
        }
        state.fold(
            onSuccess = { env.defineState(s.name, it) },
            onFailure = {
                val msg = interp.describe(it, s.range)
                env.defineBroken(s.name, msg)
                ErrorNode(msg, interp.tracker.track(s.range))
            },
        )
    } else {
        interp.guard(s.range) { Evaluator().eval(s.init, env) }.fold(
            onSuccess = { if (s.mutable) env.defineVar(s.name, it) else env.defineVal(s.name, it) },
            onFailure = {
                val msg = interp.describe(it, s.range)
                env.defineBroken(s.name, msg)
                ErrorNode(msg, interp.tracker.track(s.range))
            },
        )
    }
}

@Composable
private fun RenderCall(interp: Interpreter, call: Call, env: Env, depth: Int) {
    val tracked = interp.tracker.track(call.range)
    when (val r = interp.resolve(call, env, depth)) {
        is RText -> Text(r.text, modifier = r.modifier.toCompose().then(tracked))
        is RButton -> Button(onClick = r.onClick, modifier = r.modifier.toCompose().then(tracked)) {
            r.content?.let { RenderBlock(interp, it.body, r.env, depth) }
        }
        is RLayout -> if (r.kind == "Row") {
            Row(r.modifier.toCompose().then(tracked)) { r.content?.let { RenderBlock(interp, it.body, r.env, depth) } }
        } else {
            Column(r.modifier.toCompose().then(tracked)) { r.content?.let { RenderBlock(interp, it.body, r.env, depth) } }
        }
        is RUserFn -> RenderBlock(interp, r.fn.body, r.env, depth + 1)
        is RError -> ErrorNode(r.message, tracked)
    }
}

@Composable
private fun ErrorNode(message: String, modifier: Modifier) {
    Text(
        text = "Shroud can't preview this part. $message",
        color = MaterialTheme.colorScheme.onErrorContainer,
        style = MaterialTheme.typography.bodySmall,
        modifier = modifier
            .background(MaterialTheme.colorScheme.errorContainer)
            .border(1.dp, Color(0xFFB3261E))
            .padding(8.dp),
    )
}

private fun ModifierValue.toCompose(): Modifier = ops.fold(Modifier as Modifier) { m, op ->
    when (op) {
        is PaddingOp -> m.padding(op.dp.dp)
        FillMaxWidthOp -> m.fillMaxWidth()
        FillMaxSizeOp -> m.fillMaxSize()
    }
}
