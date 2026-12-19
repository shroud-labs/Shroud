package com.shroudlabs.shroud.engine.runtime.eval

import com.shroudlabs.shroud.engine.runtime.ast.Call
import com.shroudlabs.shroud.engine.runtime.ast.Span

internal object BuiltinFunctions {
    private val EXCEPTIONS = setOf("Exception", "RuntimeException", "IllegalStateException", "IllegalArgumentException")

    fun call(ev: Evaluator, name: String, c: Call, env: Env): Any? {
        val span = c.span
        return when (name) {
            "listOf" -> ev.positional(c, env)
            "emptyList" -> emptyList<Any?>()
            "mutableStateOf" -> newState(single(ev.positional(c, env), span))
            "remember" -> throw EvalException("'remember' is only allowed directly in a composable", span)
            "delay" -> throw EvalException("'delay' is only allowed in LaunchedEffect", span)
            "error" -> throw InterpretedThrow(display(single(ev.positional(c, env), span)), span)
            "require", "check" -> {
                val cond = ev.positional(c, env).firstOrNull() as? Boolean ?: throw EvalException("'$name' needs a condition", span)
                if (!cond) {
                    val message = c.trailing?.let { display(ev.invoke(LambdaValue(it, env), emptyList(), span)) }
                    throw InterpretedThrow(message ?: if (name == "require") "Failed requirement." else "Check failed.", span)
                }
                Unit
            }
            "maxOf", "minOf" -> {
                val args = ev.positional(c, env)
                if (args.size != 2 || args.any { it !is Number }) throw EvalException("'$name' needs two numbers", span)
                val greater = compare(">", args[0], args[1], span)
                if ((name == "maxOf") == greater) args[0] else args[1]
            }
            "Color" -> when (val v = single(ev.positional(c, env), span)) {
                is Long -> ColorValue.Argb(v)
                is Int -> ColorValue.Argb(v.toLong() and 0xFFFFFFFF)
                else -> throw EvalException("Color needs a hex value like 0xFF6200EE", span)
            }
            "RoundedCornerShape" -> ShapeValue.Rounded(dp(single(ev.positional(c, env), span), span))
            "PaddingValues" -> paddingValues(ev, c, env)
            "painterResource" -> single(ev.positional(c, env), span) as? PainterValue
                ?: throw EvalException("painterResource needs Res.drawable.<name>", span)
            in EXCEPTIONS -> ExceptionValue(ev.positional(c, env).firstOrNull()?.let(::display) ?: name)
            else -> throw EvalException("Shroud can't preview '$name' yet", span)
        }
    }

    private fun paddingValues(ev: Evaluator, c: Call, env: Env): PaddingValue {
        val a = ev.bindArgs(listOf("all", "horizontal", "vertical", "start", "top", "end", "bottom"), c, env, "PaddingValues")
        return paddingFrom(a, c.span).let { PaddingValue(it.start, it.top, it.end, it.bottom) }
    }

    private fun single(args: List<Any?>, span: Span): Any? =
        args.singleOrNull() ?: throw EvalException("Expected exactly one argument", span)
}

internal fun dp(v: Any?, span: Span): DpValue = when (v) {
    is DpValue -> if (v.value < 0f) throw EvalException("Sizes can't be negative", span) else v
    else -> throw EvalException("Expected a size like 16.dp", span)
}

/** Shared by `Modifier.padding` and `PaddingValues`: all / horizontal+vertical / start+top+end+bottom. */
internal fun paddingFrom(a: Map<String, Any?>, span: Span): ModOp.Padding {
    val zero = DpValue(0f)
    fun get(key: String) = a[key]?.let { dp(it, span) }
    val all = get("all") ?: zero
    val horizontal = get("horizontal") ?: all
    val vertical = get("vertical") ?: all
    return ModOp.Padding(
        start = get("start") ?: horizontal,
        top = get("top") ?: vertical,
        end = get("end") ?: horizontal,
        bottom = get("bottom") ?: vertical,
    )
}
