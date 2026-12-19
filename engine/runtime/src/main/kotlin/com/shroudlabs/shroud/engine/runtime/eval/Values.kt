package com.shroudlabs.shroud.engine.runtime.eval

import androidx.compose.runtime.MutableState
import com.shroudlabs.shroud.engine.runtime.ast.Lambda
import com.shroudlabs.shroud.engine.runtime.ast.Span

/** A failure inside interpreted code. The runtime's guards turn it into a placeholder or a report. */
sealed class RuntimeFault(message: String, val span: Span?) : Exception(message)

class EvalException(message: String, span: Span?) : RuntimeFault(message, span)

/** `throw`, `error()`, `check()`, `require()` in the wrapped app's own code. */
class InterpretedThrow(message: String, span: Span?) : RuntimeFault(message, span)

class BudgetExceeded(val reason: Reason, span: Span?) : RuntimeFault("Execution budget exceeded: $reason", span) {
    enum class Reason { Steps, Time, Depth }
}

class LambdaValue(val lambda: Lambda, val env: Env) {
    override fun toString() = "Function"
}

data class DataValue(val type: String, val fields: List<Pair<String, Any?>>) {
    fun field(name: String): Any? = fields.first { it.first == name }.second
    fun has(name: String): Boolean = fields.any { it.first == name }
    override fun toString() = fields.joinToString(prefix = "$type(", postfix = ")") { "${it.first}=${display(it.second)}" }
}

class ExceptionValue(val message: String)

/** A builtin namespace such as `Color`, `MaterialTheme.colorScheme` or `Res.drawable`. */
data class Namespace(val path: String)

data class DpValue(val value: Float) {
    override fun toString() = "$value.dp"
}

data class SpValue(val value: Float) {
    override fun toString() = "$value.sp"
}

sealed interface ColorValue {
    data class Argb(val argb: Long) : ColorValue
    data class Theme(val role: String) : ColorValue
}

data class TypographyValue(val name: String)

data class FontWeightValue(val weight: Int)

data class TextAlignValue(val name: String)

sealed interface ShapeValue {
    data class Rounded(val radius: DpValue) : ShapeValue
    data object Circle : ShapeValue
}

data class ArrangementValue(val kind: String, val spacing: DpValue? = null)

data class AlignmentValue(val name: String)

data class PainterValue(val resource: String)

data class PaddingValue(val start: DpValue, val top: DpValue, val end: DpValue, val bottom: DpValue)

sealed interface ModOp {
    data class Padding(val start: DpValue, val top: DpValue, val end: DpValue, val bottom: DpValue) : ModOp
    /** Compose `PaddingValues`, e.g. Scaffold's inner padding. Kept untyped so eval stays Compose-free. */
    data class PaddingFrom(val values: Any) : ModOp
    data class FillMaxWidth(val fraction: Float) : ModOp
    data class FillMaxHeight(val fraction: Float) : ModOp
    data class FillMaxSize(val fraction: Float) : ModOp
    data class Size(val width: DpValue, val height: DpValue) : ModOp
    data class Width(val width: DpValue) : ModOp
    data class Height(val height: DpValue) : ModOp
    data class Background(val color: ColorValue, val shape: ShapeValue?) : ModOp
    data class Clickable(val onClick: LambdaValue, val span: Span) : ModOp
    data class Weight(val weight: Float) : ModOp
    data class ShroudId(val id: String) : ModOp
}

data class ModifierValue(val ops: List<ModOp> = emptyList()) {
    operator fun plus(op: ModOp) = ModifierValue(ops + op)
    val shroudId: String? get() = ops.filterIsInstance<ModOp.ShroudId>().lastOrNull()?.id
}

fun display(v: Any?): String = when (v) {
    Unit -> "kotlin.Unit"
    is Float -> v.toString()
    is ExceptionValue -> v.message
    else -> v.toString()
}

private sealed interface Slot
private class Fixed(val value: Any?) : Slot
private class Mutable(var value: Any?) : Slot
private class StateSlot(val state: MutableState<Any?>) : Slot
private class BrokenSlot(val reason: String) : Slot

/** Lexical scope. Delegated `by remember { mutableStateOf() }` locals read and write the Compose state. */
class Env(private val parent: Env?) {
    private val slots = HashMap<String, Slot>()

    fun defineVal(name: String, value: Any?) { slots[name] = Fixed(value) }
    fun defineVar(name: String, value: Any?) { slots[name] = Mutable(value) }
    fun defineState(name: String, state: MutableState<Any?>) { slots[name] = StateSlot(state) }
    fun defineBroken(name: String, reason: String) { slots[name] = BrokenSlot(reason) }

    fun has(name: String): Boolean = slots.containsKey(name) || parent?.has(name) == true

    fun isState(name: String): Boolean = find(name) is StateSlot

    fun get(name: String, span: Span): Any? = when (val s = find(name)) {
        is Fixed -> s.value
        is Mutable -> s.value
        is StateSlot -> s.state.value
        is BrokenSlot -> throw EvalException("'$name' couldn't be set up: ${s.reason}", span)
        null -> throw EvalException("Unknown name '$name'", span)
    }

    fun set(name: String, value: Any?, span: Span) {
        when (val s = find(name)) {
            is Mutable -> s.value = value
            is StateSlot -> s.state.value = value
            is Fixed -> throw EvalException("'$name' is a val and can't change", span)
            is BrokenSlot -> throw EvalException("'$name' couldn't be set up: ${s.reason}", span)
            null -> throw EvalException("Unknown name '$name'", span)
        }
    }

    private fun find(name: String): Slot? = slots[name] ?: parent?.find(name)
}

/**
 * Bounds one run of interpreted code (resolving a node, one lambda call, one effect segment)
 * so an endless loop or deep recursion fails the node instead of freezing Shroud.
 */
class Budget(
    private val maxSteps: Int,
    private val maxNanos: Long,
    private val nanoTime: () -> Long = System::nanoTime,
) {
    private var steps = 0
    private val deadline = nanoTime() + maxNanos
    private var depth = 0

    fun tick(span: Span) {
        if (++steps > maxSteps) throw BudgetExceeded(BudgetExceeded.Reason.Steps, span)
        if (steps and 0xFF == 0 && nanoTime() > deadline) throw BudgetExceeded(BudgetExceeded.Reason.Time, span)
    }

    fun <R> nested(span: Span, block: () -> R): R {
        if (depth >= MAX_DEPTH) throw BudgetExceeded(BudgetExceeded.Reason.Depth, span)
        depth++
        try {
            return block()
        } finally {
            depth--
        }
    }

    data class Limits(val steps: Int, val millis: Long) {
        fun budget() = Budget(steps, millis * 1_000_000)
    }

    companion object {
        const val MAX_DEPTH = 64
        val COMPOSITION = Limits(steps = 50_000, millis = 150)
        val LAMBDA = Limits(steps = 200_000, millis = 500)
        val EFFECT_SEGMENT = Limits(steps = 200_000, millis = 500)
    }
}
