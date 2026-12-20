package com.shroudlabs.shroud.engine.compiler

import java.util.concurrent.Executors

/**
 * The one thread of the `:compiler` process that runs kotlinc and D8, shared by the preview
 * compile and the APK build so they never run at the same time.
 */
object CompilerThread {
    // kotlinc recurses deeply on big expressions; S4 used a 64 MB stack.
    private const val STACK_BYTES = 64L * 1024 * 1024

    private val executor = Executors.newSingleThreadExecutor { task -> Thread(null, task, "kotlinc", STACK_BYTES) }

    fun execute(task: () -> Unit) = executor.execute(task)
}
