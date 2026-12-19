package com.shroudlabs.shroud.engine.runtime

import com.shroudlabs.shroud.engine.runtime.eval.Budget
import com.shroudlabs.shroud.engine.runtime.eval.BudgetExceeded
import com.shroudlabs.shroud.engine.runtime.eval.DataValue
import com.shroudlabs.shroud.engine.runtime.eval.Env
import com.shroudlabs.shroud.engine.runtime.eval.EvalException
import com.shroudlabs.shroud.engine.runtime.eval.Evaluator
import com.shroudlabs.shroud.engine.runtime.eval.InterpretedThrow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class EvaluatorTest {
    /** Runs the body of `fun f()` and returns its last expression. */
    private fun run(body: String, extra: String = "", budget: Budget.Limits = Budget.LAMBDA): Any? {
        val p = program("$extra\nfun f() {\n$body\n}", entry = "f")
        val ev = Evaluator(p, budget.budget(), allowStateWrites = true)
        return ev.exec(p.function("f")!!.body, Env(null))
    }

    @Test
    fun arithmeticStringsAndCollections() {
        assertEquals(7, run("1 + 2 * 3"))
        assertEquals(2.5, run("5.0 / 2"))
        assertEquals("a2", run("\"a\${1 + 1}\""))
        assertEquals(listOf(2, 4, 6), run("listOf(1, 2, 3).map { it * 2 }"))
        assertEquals(6, run("var s = 0\nfor (i in 1..3) { s += i }\ns"))
        assertEquals("big", run("val n = 5\nwhen { n > 3 -> \"big\"\n else -> \"small\" }"))
    }

    @Test
    fun dataClassesAndHelperFunctions() {
        val extra = "data class P(val name: String, val age: Int = 1)\nfun greet(p: P) = \"Hi \${p.name}\""
        assertEquals("Hi Ann", run("greet(P(\"Ann\"))", extra))
        assertEquals(DataValue("P", listOf("name" to "Bo", "age" to 1)), run("P(\"Ann\").copy(name = \"Bo\")", extra))
    }

    @Test
    fun infiniteLoopIsStoppedByTheBudget() {
        val e = assertFailsWith<BudgetExceeded> { run("var i = 0\nwhile (true) { i++ }", budget = Budget.COMPOSITION) }
        assertEquals(BudgetExceeded.Reason.Steps, e.reason)
    }

    @Test
    fun runawayRecursionIsStoppedByDepth() {
        val e = assertFailsWith<BudgetExceeded> { run("r(0)", "fun r(n: Int): Int = r(n + 1)") }
        assertEquals(BudgetExceeded.Reason.Depth, e.reason)
    }

    @Test
    fun interpretedThrowsCarryTheirMessage() {
        assertEquals("boom", assertFailsWith<InterpretedThrow> { run("error(\"boom\")") }.message)
        assertEquals("bad", assertFailsWith<InterpretedThrow> { run("throw IllegalStateException(\"bad\")") }.message)
        assertFailsWith<EvalException> { run("1 / 0") }
        assertFailsWith<EvalException> { run("listOf(1)[3]") }
    }

    @Test
    fun stateCannotChangeWhileComposing() {
        val p = program("fun f() {\n    val s = mutableStateOf(0)\n    s.value = 1\n}", entry = "f")
        val ev = Evaluator(p, Budget.COMPOSITION.budget(), allowStateWrites = false)
        assertFailsWith<EvalException> { ev.exec(p.function("f")!!.body, Env(null)) }
    }
}
