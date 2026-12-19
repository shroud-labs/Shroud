package com.shroudlabs.shroud.engine.runtime.render

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.engine.runtime.Program
import com.shroudlabs.shroud.engine.runtime.ast.Lambda
import com.shroudlabs.shroud.engine.runtime.ast.Span
import com.shroudlabs.shroud.engine.runtime.eval.Budget
import com.shroudlabs.shroud.engine.runtime.eval.BudgetExceeded
import com.shroudlabs.shroud.engine.runtime.eval.EffectRunner
import com.shroudlabs.shroud.engine.runtime.eval.Env
import com.shroudlabs.shroud.engine.runtime.eval.Evaluator
import com.shroudlabs.shroud.engine.runtime.eval.LambdaValue
import com.shroudlabs.shroud.engine.runtime.eval.RuntimeFault
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException

/** A contained failure of the wrapped app. [hung] means it ran out of its time or step budget. */
data class RuntimeFailure(val message: String, val span: Span?, val hung: Boolean)

/** Loads `composeResources/drawable` rasters by name; null when missing or not a raster. */
fun interface ImageLoader {
    fun load(name: String): ImageBitmap?
}

/**
 * Everything one rendered program needs at runtime: the guard, the coroutine scope for click
 * handlers and effects, and the nodes that broke after they were drawn. Create one per program and
 * [dispose] it when the program is replaced.
 */
class RuntimeHost(
    val program: Program,
    private val images: ImageLoader = ImageLoader { null },
    dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) {
    private val log = Logger.withTag("RuntimeHost")
    private val reported = ConcurrentHashMap.newKeySet<Pair<Span?, String>>()
    private val _failures = MutableSharedFlow<RuntimeFailure>(
        replay = 16,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val failures: SharedFlow<RuntimeFailure> = _failures

    /** Calls whose click handler or effect failed, drawn as placeholders from then on. */
    internal val broken = mutableStateMapOf<Span, String>()
    val tracker = NodeTracker()
    private val imageCache = HashMap<String, ImageBitmap?>()

    // Last line of defence: anything a guard missed in a coroutine ends here, never in the app.
    private val handler = CoroutineExceptionHandler { _, t -> report(describe(t, null), null, t is BudgetExceeded) }
    internal val scope = CoroutineScope(SupervisorJob() + dispatcher + handler)

    internal fun <T> guard(block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: StackOverflowError) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(e)
    }

    /** Runs a click or value-change handler; on failure [owner] becomes a placeholder. */
    fun runLambda(fn: LambdaValue, args: List<Any?>, owner: Span) {
        guard { Evaluator(program, Budget.LAMBDA.budget(), allowStateWrites = true).invoke(fn, args, owner) }
            .onFailure { fail(owner, it) }
    }

    internal fun launchEffect(body: Lambda, env: Env, owner: Span): Job = scope.launch {
        try {
            EffectRunner(program).run(body.body, env)
        } catch (e: CancellationException) {
            throw e
        } catch (e: StackOverflowError) {
            fail(owner, e)
        } catch (e: Exception) {
            fail(owner, e)
        }
    }

    internal fun image(name: String): ImageBitmap? = imageCache.getOrPut(name) { images.load(name) }

    internal fun fail(owner: Span, t: Throwable) {
        val message = describe(t, owner)
        broken[owner] = message
        report(message, owner, t is BudgetExceeded)
    }

    /** Reports a failure once per place and message; composition re-runs would repeat it otherwise. */
    internal fun report(message: String, span: Span?, hung: Boolean) {
        if (reported.add(span to message)) {
            log.w { "Wrapped app failure: $message" }
            _failures.tryEmit(RuntimeFailure(message, span, hung))
        }
    }

    internal fun describe(t: Throwable, fallback: Span?): String = when (t) {
        is BudgetExceeded -> "Took too long to run${at(t.span ?: fallback)}"
        is RuntimeFault -> "${t.message}${at(t.span ?: fallback)}"
        is StackOverflowError -> "Too much recursion${at(fallback)}"
        // An interpreter bug, still contained: the node fails instead of Shroud.
        else -> "Unexpected ${t::class.simpleName}: ${t.message}${at(fallback)}"
    }

    private fun at(span: Span?) = span?.let { " (${it.label()})" }.orEmpty()

    fun dispose() {
        scope.cancel()
    }
}
