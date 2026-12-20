package com.shroudlabs.shroud.engine.compiler

import android.os.SystemClock
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Near the heap limit kotlinc spends minutes in GC instead of throwing `OutOfMemoryError` (R1).
 * While [watch] runs, a heap that stays at least [FULL] used for [GRACE_MILLIS] calls [onExhausted]
 * once. Short peaks don't count: a normal compile fills the heap and GC empties it again.
 */
internal class MemoryWatchdog(private val runtime: Runtime = Runtime.getRuntime()) {
    fun <T> watch(onExhausted: () -> Unit, block: () -> T): T {
        val timer = Executors.newSingleThreadScheduledExecutor { task -> Thread(task, "memory-watchdog").apply { isDaemon = true } }
        var fullSince = -1L
        var fired = false
        timer.scheduleWithFixedDelay(
            {
                val used = runtime.totalMemory() - runtime.freeMemory()
                val now = SystemClock.elapsedRealtime()
                when {
                    used < runtime.maxMemory() * FULL -> fullSince = -1L
                    fullSince < 0 -> fullSince = now
                    !fired && now - fullSince >= GRACE_MILLIS -> {
                        fired = true
                        onExhausted()
                    }
                }
            },
            PERIOD_MILLIS,
            PERIOD_MILLIS,
            TimeUnit.MILLISECONDS,
        )
        try {
            return block()
        } finally {
            timer.shutdownNow()
        }
    }

    private companion object {
        const val FULL = 0.9
        const val GRACE_MILLIS = 10_000L
        const val PERIOD_MILLIS = 250L
    }
}
