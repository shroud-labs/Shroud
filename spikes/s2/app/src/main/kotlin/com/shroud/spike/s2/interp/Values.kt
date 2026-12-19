package com.shroud.spike.s2.interp

import androidx.compose.runtime.MutableState
import com.shroud.spike.s2.ast.Lambda
import com.shroud.spike.s2.ast.SourceRange

class DpValue(val value: Float)

sealed interface ModOp
data class PaddingOp(val dp: Float) : ModOp
data object FillMaxWidthOp : ModOp
data object FillMaxSizeOp : ModOp

data class ModifierValue(val ops: List<ModOp> = emptyList())

class LambdaValue(val lambda: Lambda, val env: Env)

/** A failure inside interpreted code. Never escapes the runtime's guards. */
class EvalException(message: String, val range: SourceRange?) : Exception(message)

class BudgetExceeded(range: SourceRange?) : Exception("Execution budget exceeded") {
    val at = range
}

private sealed interface Slot
private class Fixed(val value: Any?) : Slot
private class Mutable(var value: Any?) : Slot
private class StateSlot(val state: MutableState<Any?>) : Slot
private class BrokenSlot(val reason: String) : Slot

class Env(private val parent: Env?) {
    private val slots = HashMap<String, Slot>()

    fun defineVal(name: String, value: Any?) { slots[name] = Fixed(value) }
    fun defineVar(name: String, value: Any?) { slots[name] = Mutable(value) }
    fun defineState(name: String, state: MutableState<Any?>) { slots[name] = StateSlot(state) }
    fun defineBroken(name: String, reason: String) { slots[name] = BrokenSlot(reason) }

    fun has(name: String): Boolean = slots.containsKey(name) || parent?.has(name) == true

    fun get(name: String, range: SourceRange): Any? = when (val s = find(name)) {
        is Fixed -> s.value
        is Mutable -> s.value
        is StateSlot -> s.state.value
        is BrokenSlot -> throw EvalException("'$name' is broken: ${s.reason}", range)
        null -> throw EvalException("Unknown name '$name'", range)
    }

    fun set(name: String, value: Any?, range: SourceRange) {
        when (val s = find(name)) {
            is Mutable -> s.value = value
            is StateSlot -> s.state.value = value
            is Fixed -> throw EvalException("'$name' is a val and can't change", range)
            is BrokenSlot -> throw EvalException("'$name' is broken: ${s.reason}", range)
            null -> throw EvalException("Unknown name '$name'", range)
        }
    }

    private fun find(name: String): Slot? = slots[name] ?: parent?.find(name)
}
