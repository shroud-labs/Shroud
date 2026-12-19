package com.shroudlabs.shroud.engine.runtime.eval

import androidx.compose.runtime.MutableState
import com.shroudlabs.shroud.engine.runtime.ast.Call
import com.shroudlabs.shroud.engine.runtime.ast.Member
import com.shroudlabs.shroud.engine.runtime.ast.Span
import com.shroudlabs.shroud.engine.runtime.check.Builtins

/** Properties and methods of builtin values. Only what the subset lists; everything else is an error. */
internal class Members(private val ev: Evaluator) {

    fun property(target: Any?, name: String, span: Span): Any? {
        if (target is Namespace) return namespaceMember(target, name, span)
        return when {
            name == "dp" && target is Number -> DpValue(target.toFloat())
            name == "sp" && target is Number -> SpValue(target.toFloat())
            name == "length" && target is String -> target.length
            name == "size" && target is List<*> -> target.size
            name == "value" && target is MutableState<*> -> target.value
            target is DataValue && target.has(name) -> target.field(name)
            else -> throw EvalException("Unknown property '$name'", span)
        }
    }

    private fun namespaceMember(ns: Namespace, name: String, span: Span): Any? {
        fun known(ok: Boolean, value: () -> Any): Any = if (ok) value() else throw EvalException("Unknown '${ns.path}.$name'", span)
        return when (ns.path) {
            "Color" -> known(name in Builtins.COLORS) { ColorValue.Argb(Builtins.COLORS.getValue(name)) }
            "MaterialTheme" -> known(name == "colorScheme" || name == "typography") { Namespace("MaterialTheme.$name") }
            "MaterialTheme.colorScheme" -> known(name in Builtins.COLOR_ROLES) { ColorValue.Theme(name) }
            "MaterialTheme.typography" -> known(name in Builtins.TYPOGRAPHY) { TypographyValue(name) }
            "Arrangement" -> known(name in Builtins.ARRANGEMENTS) { ArrangementValue(name) }
            "Alignment" -> known(name in Builtins.ALIGNMENTS) { AlignmentValue(name) }
            "FontWeight" -> known(name in Builtins.FONT_WEIGHTS) { FontWeightValue(Builtins.FONT_WEIGHTS.getValue(name)) }
            "TextAlign" -> known(name in Builtins.TEXT_ALIGNS) { TextAlignValue(name) }
            "Res" -> known(name == "drawable") { Namespace("Res.drawable") }
            "Res.drawable" -> PainterValue(name)
            else -> throw EvalException("Unknown '${ns.path}.$name'", span)
        }
    }

    fun index(target: Any?, index: Any?, span: Span): Any? = when {
        target is List<*> && index is Int ->
            target.getOrElse(index) { throw EvalException("Index $index is outside the list (size ${target.size})", span) }
        target is String && index is Int ->
            target.getOrNull(index)?.toString() ?: throw EvalException("Index $index is outside the text", span)
        else -> throw EvalException("Can't index this value", span)
    }

    fun method(callee: Member, c: Call, env: Env): Any? {
        val target = ev.eval(callee.target, env)
        val name = callee.name
        val span = c.span
        return when (target) {
            is ModifierValue -> modifier(target, name, c, env)
            is Namespace -> if (target.path == "Arrangement" && name == "spacedBy") {
                ArrangementValue("spacedBy", dp(ev.positional(c, env).singleOrNull(), span))
            } else {
                throw EvalException("Unknown '${target.path}.$name()'", span)
            }
            is DataValue -> if (name == "copy") {
                val changes = ev.bindArgs(target.fields.map { it.first }, c, env, "copy")
                target.copy(fields = target.fields.map { (k, v) -> k to (if (k in changes) changes[k] else v) })
            } else {
                throw EvalException("Unknown function '$name'", span)
            }
            is String -> stringMethod(target, name, ev.positional(c, env), span)
            is List<*> -> listMethod(target, name, ev.positional(c, env), span)
            is IntProgression -> listMethod(target.toList(), name, ev.positional(c, env), span)
            is Number -> numberMethod(target, name, ev.positional(c, env), span)
            is Boolean -> if (name == "toString") target.toString() else throw EvalException("Unknown function '$name'", span)
            else -> throw EvalException("Unknown function '$name'", span)
        }
    }

    private fun stringMethod(s: String, name: String, args: List<Any?>, span: Span): Any? = when {
        args.isEmpty() -> when (name) {
            "uppercase" -> s.uppercase()
            "lowercase" -> s.lowercase()
            "trim" -> s.trim()
            "isEmpty" -> s.isEmpty()
            "isNotEmpty" -> s.isNotEmpty()
            "isBlank" -> s.isBlank()
            "isNotBlank" -> s.isNotBlank()
            "toString" -> s
            "reversed" -> s.reversed()
            else -> throw EvalException("Unknown function '$name'", span)
        }
        args.size == 1 && args[0] is String && name in setOf("contains", "startsWith", "endsWith") -> when (name) {
            "contains" -> s.contains(args[0] as String)
            "startsWith" -> s.startsWith(args[0] as String)
            else -> s.endsWith(args[0] as String)
        }
        args.size == 1 && args[0] is Int && (name == "take" || name == "drop") ->
            if (name == "take") s.take(nonNegative(args[0], span)) else s.drop(nonNegative(args[0], span))
        else -> throw EvalException("Unknown function '$name'", span)
    }

    private fun listMethod(list: List<*>, name: String, args: List<Any?>, span: Span): Any? {
        val fn = args.singleOrNull() as? LambdaValue
        fun each(item: Any?) = ev.invoke(fn!!, listOf(item), span)
        fun predicate(item: Any?) = each(item) as? Boolean ?: throw EvalException("The block must give true or false", span)
        return when {
            args.isEmpty() -> when (name) {
                "isEmpty" -> list.isEmpty()
                "isNotEmpty" -> list.isNotEmpty()
                "first" -> list.firstOrNull() ?: throw EvalException("The list is empty", span)
                "last" -> list.lastOrNull() ?: throw EvalException("The list is empty", span)
                "reversed" -> list.reversed()
                "count" -> list.size
                "toString" -> list.toString()
                else -> throw EvalException("Unknown function '$name'", span)
            }
            fn != null -> when (name) {
                "map" -> list.map(::each)
                "filter" -> list.filter(::predicate)
                "forEach" -> list.forEach { each(it) }
                "any" -> list.any(::predicate)
                "all" -> list.all(::predicate)
                "count" -> list.count(::predicate)
                else -> throw EvalException("Unknown function '$name'", span)
            }
            args.size == 1 -> when (name) {
                "get" -> index(list, args[0], span)
                "contains" -> list.contains(args[0])
                "indexOf" -> list.indexOf(args[0])
                "take" -> list.take(nonNegative(args[0], span))
                "drop" -> list.drop(nonNegative(args[0], span))
                "joinToString" -> list.joinToString(args[0] as? String ?: throw EvalException("Separator must be text", span)) { display(it) }
                else -> throw EvalException("Unknown function '$name'", span)
            }
            else -> throw EvalException("Unknown function '$name'", span)
        }
    }

    private fun numberMethod(n: Number, name: String, args: List<Any?>, span: Span): Any? {
        if (args.isNotEmpty()) throw EvalException("Unknown function '$name'", span)
        return when (name) {
            "toString" -> display(n)
            "toInt" -> n.toInt()
            "toLong" -> n.toLong()
            "toFloat" -> n.toFloat()
            "toDouble" -> n.toDouble()
            else -> throw EvalException("Unknown function '$name'", span)
        }
    }

    private fun nonNegative(v: Any?, span: Span): Int =
        (v as? Int)?.takeIf { it >= 0 } ?: throw EvalException("Expected a count of 0 or more", span)

    private fun modifier(m: ModifierValue, name: String, c: Call, env: Env): ModifierValue {
        val span = c.span
        fun args(vararg params: String) = ev.bindArgs(params.toList(), c, env, "Modifier.$name")
        fun fraction(a: Map<String, Any?>): Float {
            val f = (a["fraction"] ?: 1f) as? Number ?: throw EvalException("fraction must be a number", span)
            return f.toFloat().takeIf { it in 0f..1f } ?: throw EvalException("fraction must be between 0 and 1", span)
        }
        return m + when (name) {
            "padding" -> {
                val positional = c.args.singleOrNull()?.takeIf { it.name == null && c.trailing == null }
                when (val single = positional?.let { ev.eval(it.value, env) }) {
                    null -> paddingFrom(args("all", "horizontal", "vertical", "start", "top", "end", "bottom"), span)
                    is DpValue -> paddingFrom(mapOf("all" to single), span)
                    is PaddingValue -> ModOp.Padding(single.start, single.top, single.end, single.bottom)
                    else -> ModOp.PaddingFrom(single)
                }
            }
            "fillMaxWidth" -> ModOp.FillMaxWidth(fraction(args("fraction")))
            "fillMaxHeight" -> ModOp.FillMaxHeight(fraction(args("fraction")))
            "fillMaxSize" -> ModOp.FillMaxSize(fraction(args("fraction")))
            "size" -> args("width", "height").let { a ->
                val w = dp(a["width"] ?: throw EvalException("size needs a value", span), span)
                ModOp.Size(w, a["height"]?.let { dp(it, span) } ?: w)
            }
            "width" -> ModOp.Width(dp(args("width")["width"], span))
            "height" -> ModOp.Height(dp(args("height")["height"], span))
            "background" -> args("color", "shape").let { a ->
                val color = a["color"] as? ColorValue ?: throw EvalException("background needs a color", span)
                val shape = a["shape"]?.let { it as? ShapeValue ?: throw EvalException("shape must be a shape", span) }
                ModOp.Background(color, shape)
            }
            "clickable" -> ModOp.Clickable(
                args("onClick")["onClick"] as? LambdaValue ?: throw EvalException("clickable needs a block", span),
                span,
            )
            "weight" -> {
                val w = (args("weight")["weight"] as? Number)?.toFloat() ?: throw EvalException("weight needs a number", span)
                if (w <= 0f) throw EvalException("weight must be greater than 0", span)
                ModOp.Weight(w)
            }
            "shroudId" -> ModOp.ShroudId(args("id")["id"] as? String ?: throw EvalException("shroudId needs text", span))
            else -> throw EvalException("Modifier.$name isn't supported yet", span)
        }
    }
}
