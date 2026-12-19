package com.shroud.spike.s2

import android.os.SystemClock
import com.shroud.spike.s2.ast.KFile
import com.shroud.spike.s2.parse.HandParser
import com.shroud.spike.s2.parse.SourceParser

object Benchmark {
    private const val WARMUP = 20
    private const val RUNS = 50

    fun run(parsers: List<SourceParser>): String = buildString {
        appendLine("hello=${Samples.helloWorld.lines().size} lines, large=${Samples.large.lines().size} lines")
        val reference = HandParser().parse(Samples.FILE, Samples.helloWorld)
        for (p in parsers) {
            val cold = timeMs { p.parse(Samples.FILE, Samples.helloWorld) }
            appendLine("${p.name}: first parse ${"%.2f".format(cold.second)} ms")
            for ((label, src) in listOf("hello" to Samples.helloWorld, "large" to Samples.large)) {
                repeat(WARMUP) { p.parse(Samples.FILE, src) }
                val times = List(RUNS) { timeMs { p.parse(Samples.FILE, src) }.second }.sorted()
                appendLine("  $label median ${"%.3f".format(times[RUNS / 2])} ms, p90 ${"%.3f".format(times[RUNS * 9 / 10])} ms")
            }
            val same = runCatching { p.parse(Samples.FILE, Samples.helloWorld) == reference }.getOrDefault(false)
            appendLine("  AST equal to hand-written (incl. ranges): $same")
        }
    }

    private fun timeMs(block: () -> KFile): Pair<KFile, Double> {
        val t0 = SystemClock.elapsedRealtimeNanos()
        val r = block()
        return r to (SystemClock.elapsedRealtimeNanos() - t0) / 1e6
    }
}
