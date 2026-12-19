package com.shroudlabs.shroud.engine.runtime.eval

import com.shroudlabs.shroud.engine.runtime.ast.Span

internal fun arithmetic(op: String, l: Any?, r: Any?, span: Span): Any? {
    if (op == "+" && l is String) return l + display(r)
    if (op == "+" && l is List<*>) return if (r is List<*>) l + r else l + listOf(r)
    if (op == "-" && l is List<*>) return l - listOf(r).toSet()
    if (l is DpValue && r is DpValue && (op == "+" || op == "-")) {
        return DpValue(if (op == "+") l.value + r.value else l.value - r.value)
    }
    if (l is DpValue && r is Number && (op == "*" || op == "/")) {
        return DpValue(if (op == "*") l.value * r.toFloat() else l.value / r.toFloat())
    }
    if (l !is Number || r !is Number) throw EvalException("Can't apply '$op' to these values", span)
    if ((op == "/" || op == "%") && (l is Int || l is Long) && (r is Int || r is Long) && r.toLong() == 0L) {
        throw EvalException("Division by zero", span)
    }
    return when {
        l is Double || r is Double -> numeric(op, l.toDouble(), r.toDouble(), span)
        l is Float || r is Float -> numeric(op, l.toFloat().toDouble(), r.toFloat().toDouble(), span).toFloat()
        l is Long || r is Long -> longOp(op, l.toLong(), r.toLong(), span)
        // Truncating the Long result wraps exactly like Kotlin's Int arithmetic.
        else -> longOp(op, l.toLong(), r.toLong(), span).toInt()
    }
}

private fun numeric(op: String, a: Double, b: Double, span: Span): Double = when (op) {
    "+" -> a + b
    "-" -> a - b
    "*" -> a * b
    "/" -> a / b
    "%" -> a % b
    else -> throw EvalException("Unsupported operator '$op'", span)
}

private fun longOp(op: String, a: Long, b: Long, span: Span): Long = when (op) {
    "+" -> a + b
    "-" -> a - b
    "*" -> a * b
    "/" -> a / b
    "%" -> a % b
    else -> throw EvalException("Unsupported operator '$op'", span)
}

internal fun numericEquals(l: Any?, r: Any?): Boolean =
    if (l is Number && r is Number && l !is Double && r !is Double && l !is Float && r !is Float) {
        l.toLong() == r.toLong()
    } else {
        l == r
    }

internal fun compare(op: String, l: Any?, r: Any?, span: Span): Boolean {
    val c = when {
        l is Number && r is Number -> l.toDouble().compareTo(r.toDouble())
        l is String && r is String -> l.compareTo(r)
        l is DpValue && r is DpValue -> l.value.compareTo(r.value)
        else -> throw EvalException("Can't compare these values", span)
    }
    return when (op) {
        "<" -> c < 0
        ">" -> c > 0
        "<=" -> c <= 0
        else -> c >= 0
    }
}

internal fun ranges(op: String, l: Any?, r: Any?, span: Span): IntProgression {
    if (op == "step") {
        if (l !is IntProgression || r !is Int || r <= 0) throw EvalException("'step' needs a range and a positive Int", span)
        return l step r
    }
    if (l !is Int || r !is Int) throw EvalException("Ranges need Int values", span)
    return when (op) {
        ".." -> l..r
        "..<", "until" -> l until r
        else -> l downTo r
    }
}
