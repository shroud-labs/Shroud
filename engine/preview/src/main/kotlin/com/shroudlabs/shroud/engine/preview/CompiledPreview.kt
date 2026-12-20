package com.shroudlabs.shroud.engine.preview

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.FailureReason
import com.shroudlabs.shroud.core.domain.PreviewEngine
import com.shroudlabs.shroud.core.domain.PreviewLoadResult
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.compiler.CompileOutcome
import com.shroudlabs.shroud.engine.compiler.CompilerClient
import com.shroudlabs.shroud.engine.workspace.EntryFinder
import com.shroudlabs.shroud.engine.workspace.EntryResult
import java.io.File
import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface PreviewStatus {
    data object Idle : PreviewStatus

    data object Starting : PreviewStatus

    data class Running(val pid: Int) : PreviewStatus

    /** Crashed, hung or failed to start; [restart] runs the last good build again. */
    data class Stopped(val reason: FailureReason) : PreviewStatus
}

/**
 * The [PreviewEngine]: compiles in `:compiler`, runs the app's entry composable in the
 * `:preview` process and embeds it in the attached [SurfaceView]. A crash (uncaught handler +
 * binder death) or a hang (missed heartbeats) becomes [runtimeFailures] and [PreviewStatus.Stopped];
 * Shroud's own process is never affected. All state lives on the main thread.
 */
class CompiledPreview(
    private val context: Context,
    private val storage: ProjectStorage,
    private val compiler: CompilerClient,
    private val ioDispatcher: CoroutineDispatcher,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val hangTimeout: Duration = 5.seconds,
) : PreviewEngine {
    private val log = Logger.withTag("CompiledPreview")
    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)

    private val _status = MutableStateFlow<PreviewStatus>(PreviewStatus.Idle)
    val status: StateFlow<PreviewStatus> = _status.asStateFlow()

    private val failures = MutableSharedFlow<FailureReason>(extraBufferCapacity = 8)
    override val runtimeFailures: Flow<FailureReason> = failures.asSharedFlow()

    private val _selections = MutableSharedFlow<PreviewSelection?>(extraBufferCapacity = 8)
    /** Taps in select mode; null when nothing with a shroudId was under the finger. */
    val selections: SharedFlow<PreviewSelection?> = _selections.asSharedFlow()

    private class Session(val projectId: ProjectId, val snapshot: DexSnapshots.Snapshot, val staged: Boolean, val generation: Int)

    private sealed interface RenderOutcome {
        data object Shown : RenderOutcome

        data class Failed(val reason: FailureReason) : RenderOutcome

        /** A newer render took over (e.g. the surface arrived while a load was rendering). */
        data object Superseded : RenderOutcome
    }

    private val service = MutableStateFlow<IPreviewService?>(null)
    private var bound = false
    private var servicePid = 0
    private var linked: IBinder? = null
    private var session: Session? = null
    private var generation = 0
    private var pending: Pair<Int, CompletableDeferred<RenderOutcome>>? = null
    private var crashDetail: String? = null
    private var killedForHang = false
    private var lastPong = 0L
    private var pingSeq = 0L
    private var heartbeat: Job? = null
    private var surface: SurfaceView? = null
    private var surfaceReady = false
    private var renderOnSurface = false
    private var selectMode = false
    private var processUsed = false
    private var recycling: CompletableDeferred<Unit>? = null
    /** A new build is compiling; the old one's failures are not reported. */
    private var replacing = false

    override suspend fun load(projectId: ProjectId): PreviewLoadResult {
        // The running build is about to be replaced. While the new one compiles, a crash or a
        // missed heartbeat of the old one (a compile under memory pressure starves it) must not
        // fail the change being loaded (R1).
        withContext(mainDispatcher) {
            replacing = true
            stopHeartbeat()
        }
        var starting = false
        try {
            return compileAndStart(projectId) { starting = true }
        } finally {
            if (!starting) withContext(NonCancellable + mainDispatcher) { keepOldBuild() }
        }
    }

    /** The load stopped before the new build started: the old one is still what the user sees. */
    private fun keepOldBuild() {
        replacing = false
        if (_status.value is PreviewStatus.Running) startHeartbeat()
    }

    private suspend fun compileAndStart(projectId: ProjectId, onStart: () -> Unit): PreviewLoadResult {
        val compiled = when (val outcome = compiler.compile(projectId)) {
            is CompileOutcome.Errors -> return PreviewLoadResult.Invalid(outcome.diagnostics)
            is CompileOutcome.Failed -> return PreviewLoadResult.Failed(outcome.reason)
            is CompileOutcome.Compiled -> outcome
        }
        val dex = compiled.modules.flatMap { it.dexFiles }
        val snapshot = try {
            withContext(ioDispatcher) {
                when (val found = EntryFinder.find(storage.checkoutDir(projectId))) {
                    is EntryResult.NotFound -> null.also { log.w { "no entry: ${found.detail}" } }
                    is EntryResult.Found -> snapshots(projectId).stage(dex, found.entry, compiled.resources, compiled.providers)
                }
            }
        } catch (e: IOException) {
            return PreviewLoadResult.Failed(FailureReason.Unexpected("Could not prepare the app to run: ${e.message}"))
        } ?: return PreviewLoadResult.Failed(FailureReason.Unexpected("No entry composable found to run"))
        return withContext(mainDispatcher) {
            onStart()
            replacing = false
            start(Session(projectId, snapshot, staged = true, generation = ++generation))
        }
    }

    /** Runs the last build that drew and stayed up (or the newest one if none did) in a fresh process. */
    override suspend fun restart(): PreviewLoadResult = withContext(mainDispatcher) {
        val current = session ?: return@withContext PreviewLoadResult.Failed(FailureReason.Unexpected("Nothing to run"))
        val snapshots = snapshots(current.projectId)
        val good = withContext(ioDispatcher) { snapshots.good() }
        val next = if (good != null) {
            Session(current.projectId, good, staged = false, generation = ++generation)
        } else {
            Session(current.projectId, current.snapshot, current.staged, generation = ++generation)
        }
        start(next)
    }

    override suspend fun snapshot(): ByteArray? = query { snapshot(SNAPSHOT_WIDTH) }

    /** Stops the app and lets its process go; the next [load] starts a fresh one. Main thread. */
    fun close() {
        session = null
        stopHeartbeat()
        pending = null
        val binder = linked
        // Cleared first so the death notice of the killed process isn't reported as a crash.
        linked = null
        service.value = null
        if (bound) {
            runCatching { context.unbindService(connection) }
            bound = false
        }
        if (binder != null && servicePid != 0) Process.killProcess(servicePid)
        processUsed = false
        _status.value = PreviewStatus.Idle
    }

    /**
     * Embeds the running app in [view]. Call on the main thread; [detach] when the view goes away.
     * Keep one view for the screen's lifetime and hide it with INVISIBLE (e.g. under a crash card):
     * a SurfaceView re-added by Compose after a crash never got a surface on API 37.
     */
    fun attach(view: SurfaceView) {
        if (surface === view) return
        surface?.holder?.removeCallback(surfaceCallback)
        surface = view
        surfaceReady = false
        // A new view for a screen shown again (e.g. back from Publish): the loaded build was drawn
        // on the old surface, so it starts again on this one once the surface is ready.
        if (session != null) renderOnSurface = true
        // Embedded windows only get touches when they are above the host window (S4).
        view.setZOrderOnTop(true)
        view.holder.addCallback(surfaceCallback)
    }

    fun detach(view: SurfaceView) {
        if (surface !== view) return
        view.holder.removeCallback(surfaceCallback)
        surface = null
        surfaceReady = false
    }

    fun setSelectMode(enabled: Boolean) {
        selectMode = enabled
        val svc = service.value ?: return
        scope.launch(ioDispatcher) { svc.call { setSelectMode(enabled) } }
    }

    /** The shroudId under (x, y) in surface pixels. */
    suspend fun hitTest(x: Float, y: Float): PreviewSelection? = query { PreviewProtocol.selection(hitTest(x, y)) }

    /** What the running app shows: texts, clickable nodes and shroudIds with bounds. */
    suspend fun describe(): List<PreviewNode> = query { PreviewProtocol.nodes(describe()) }.orEmpty()

    private suspend fun <T> query(block: IPreviewService.() -> T): T? {
        val svc = service.value ?: return null
        return withContext(ioDispatcher) { svc.call(block) }
    }

    private suspend fun start(next: Session): PreviewLoadResult {
        session = next
        if (!surfaceReady) {
            renderOnSurface = true
            _status.value = PreviewStatus.Starting
            return PreviewLoadResult.Ready
        }
        return render(next)
    }

    private suspend fun render(target: Session): PreviewLoadResult {
        renderOnSurface = false
        stopHeartbeat()
        _status.value = PreviewStatus.Starting
        crashDetail = null
        killedForHang = false
        // Each build runs in a fresh process: static state from the previous class loader (the app's
        // Koin context, library singletons) would otherwise leak into the new build.
        if (processUsed) recycleProcess()
        val svc = connect() ?: return stopped(FailureReason.Unexpected("The preview process did not start"))
        val view = surface ?: return PreviewLoadResult.Ready.also { renderOnSurface = true }
        val result = CompletableDeferred<RenderOutcome>()
        // An older render still waiting would otherwise time out later and kill this one's process (R1).
        pending?.let { (gen, deferred) ->
            log.i { "render of generation $gen superseded by ${target.generation}" }
            deferred.complete(RenderOutcome.Superseded)
        }
        pending = target.generation to result
        val request = PreviewProtocol.RenderRequest(
            generation = target.generation,
            dexPaths = target.snapshot.dexFiles.map { it.path },
            entry = target.snapshot.entry,
            resources = target.snapshot.resources?.path,
            providers = target.snapshot.providers,
            hostToken = view.hostToken ?: return PreviewLoadResult.Ready.also { renderOnSurface = true },
            displayId = view.display.displayId,
            width = view.width,
            height = view.height,
            dataDir = File(storage.projectDir(target.projectId), "appdata").path,
            prefsPrefix = "project_${target.projectId.value}_",
        )
        processUsed = true
        withContext(ioDispatcher) { svc.call { render(PreviewProtocol.encode(request)) } }
            ?: result.complete(RenderOutcome.Failed(crashed()))
        val outcome = withTimeoutOrNull(RENDER_TIMEOUT) { result.await() }
        if (pending?.second === result) pending = null
        return when (outcome) {
            // The render that took over decides; report its outcome.
            RenderOutcome.Superseded -> when (val next = withTimeoutOrNull(RENDER_TIMEOUT) { status.first { it is PreviewStatus.Running || it is PreviewStatus.Stopped } }) {
                is PreviewStatus.Running -> PreviewLoadResult.Ready
                is PreviewStatus.Stopped -> PreviewLoadResult.Failed(next.reason)
                else -> PreviewLoadResult.Failed(FailureReason.Unexpected("The app did not start"))
            }
            RenderOutcome.Shown -> {
                if (selectMode) withContext(ioDispatcher) { svc.call { setSelectMode(true) } }
                _status.value = PreviewStatus.Running(servicePid)
                startHeartbeat()
                PreviewLoadResult.Ready
            }
            is RenderOutcome.Failed -> stopped(outcome.reason)
            null -> hung("the app did not start within $RENDER_TIMEOUT").let { PreviewLoadResult.Failed(it) }
        }
    }

    private suspend fun recycleProcess() {
        if (linked == null) {
            processUsed = false
            return
        }
        val died = CompletableDeferred<Unit>()
        recycling = died
        Process.killProcess(servicePid)
        withTimeoutOrNull(BIND_TIMEOUT) { died.await() }
        recycling = null
    }

    private fun stopped(reason: FailureReason): PreviewLoadResult {
        _status.value = PreviewStatus.Stopped(reason)
        return PreviewLoadResult.Failed(reason)
    }

    private fun crashed(): FailureReason = FailureReason.PreviewCrashed(crashDetail ?: "The app stopped")

    private suspend fun connect(): IPreviewService? {
        if (!bound) {
            bound = context.bindService(Intent(context, PreviewService::class.java), connection, Context.BIND_AUTO_CREATE)
            if (!bound) return null
        }
        // After a crash the old binder lingers until onServiceDisconnected; wait for the restarted one.
        return withTimeoutOrNull(BIND_TIMEOUT) { service.filterNotNull().first { it.asBinder().isBinderAlive } }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val svc = IPreviewService.Stub.asInterface(binder)
            try {
                binder.linkToDeath({ scope.launch { onDied(binder) } }, 0)
                svc.setCallback(callback)
                servicePid = svc.pid()
            } catch (e: RemoteException) {
                log.w(e) { "preview process died while connecting" }
                return
            }
            linked = binder
            log.i { "preview process connected, pid $servicePid (Shroud pid ${Process.myPid()})" }
            service.value = svc
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service.value = null
        }

        override fun onBindingDied(name: ComponentName) {
            service.value = null
            context.unbindService(this)
            bound = false
        }
    }

    private suspend fun onDied(binder: IBinder) {
        if (linked !== binder) return
        linked = null
        service.value = null
        stopHeartbeat()
        // Rebind from scratch next time: Android's automatic restart of a crashed service backs off
        // (seconds, then minutes) when the app keeps crashing.
        runCatching { context.unbindService(connection) }
        bound = false
        processUsed = false
        recycling?.let {
            it.complete(Unit)
            return
        }
        if (killedForHang) return
        // The oneway crash report and the death notice race; give the report a moment to land.
        delay(CRASH_REPORT_GRACE)
        reportCrash()
    }

    /** Once per run: from the crash report or, failing that, from the process death. */
    private fun reportCrash() {
        if (_status.value is PreviewStatus.Stopped) return
        val reason = crashed()
        log.w { "the app crashed: ${reason.detail.lineSequence().firstOrNull()}" }
        stopHeartbeat()
        pending?.second?.complete(RenderOutcome.Failed(reason))
        _status.value = PreviewStatus.Stopped(reason)
        if (!replacing) failures.tryEmit(reason)
        val crashedBinder = linked
        scope.launch {
            // The process kills itself after reporting; make sure a stuck one goes too.
            delay(CRASH_REPORT_GRACE * 3)
            if (crashedBinder != null && linked === crashedBinder) Process.killProcess(servicePid)
        }
    }

    private fun hung(detail: String): FailureReason {
        val reason = FailureReason.PreviewHung(detail)
        log.w { "preview hung: $detail, killing pid $servicePid" }
        killedForHang = true
        stopHeartbeat()
        _status.value = PreviewStatus.Stopped(reason)
        failures.tryEmit(reason)
        if (servicePid != 0) Process.killProcess(servicePid)
        return reason
    }

    private fun startHeartbeat() {
        stopHeartbeat()
        lastPong = SystemClock.elapsedRealtime()
        heartbeat = scope.launch {
            while (isActive) {
                delay(HEARTBEAT_INTERVAL)
                val svc = service.value ?: break
                val seq = ++pingSeq
                launch(ioDispatcher) { svc.call { ping(seq) } }
                val silent = SystemClock.elapsedRealtime() - lastPong
                if (silent > hangTimeout.inWholeMilliseconds) {
                    hung("the app did not respond for ${silent / 1000} s")
                    break
                }
            }
        }
    }

    private fun stopHeartbeat() {
        heartbeat?.cancel()
        heartbeat = null
    }

    private fun onFirstFrame(drawn: Int) {
        val current = session ?: return
        if (current.generation != drawn || !current.staged) return
        scope.launch {
            delay(STABLE_AFTER_FIRST_FRAME)
            if (session === current && _status.value is PreviewStatus.Running) {
                try {
                    withContext(ioDispatcher) { snapshots(current.projectId).promote() }
                } catch (e: IOException) {
                    log.w(e) { "could not keep generation $drawn as the last good build" }
                    return@launch
                }
                val good = withContext(ioDispatcher) { snapshots(current.projectId).good() } ?: return@launch
                session = Session(current.projectId, good, staged = false, generation = current.generation)
                log.i { "build of generation $drawn is now the last good one" }
            }
        }
    }

    private val callback = object : IPreviewCallback.Stub() {
        override fun onRendered(result: Bundle) {
            val rendered = PreviewProtocol.rendered(result)
            scope.launch {
                val (gen, deferred) = pending ?: return@launch
                if (gen != rendered.generation) return@launch
                when (rendered) {
                    // Not done yet: the first composition runs after this and can take seconds.
                    is PreviewProtocol.Rendered.Shown -> surface?.setChildSurfacePackage(rendered.surface)
                    is PreviewProtocol.Rendered.Error ->
                        deferred.complete(RenderOutcome.Failed(FailureReason.PreviewCrashed(rendered.detail)))
                }
            }
        }

        override fun onFirstFrame(generation: Int) {
            scope.launch {
                pending?.let { (gen, deferred) -> if (gen == generation) deferred.complete(RenderOutcome.Shown) }
                this@CompiledPreview.onFirstFrame(generation)
            }
        }

        override fun onCrash(stackTrace: String) {
            scope.launch {
                crashDetail = stackTrace
                reportCrash()
            }
        }

        override fun onPong(seq: Long) {
            scope.launch { lastPong = SystemClock.elapsedRealtime() }
        }

        override fun onSelected(selection: Bundle) {
            _selections.tryEmit(PreviewProtocol.selection(selection))
        }
    }

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) = Unit

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            val firstTime = !surfaceReady
            surfaceReady = true
            val current = session
            when {
                firstTime && renderOnSurface && current != null -> scope.launch { render(current) }
                _status.value is PreviewStatus.Running -> service.value?.let { svc ->
                    scope.launch(ioDispatcher) { svc.call { resize(width, height) } }
                }
            }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            surfaceReady = false
        }
    }

    private fun snapshots(projectId: ProjectId) = DexSnapshots(File(storage.projectDir(projectId), "preview"))

    private val FailureReason.detail: String
        get() = when (this) {
            is FailureReason.PreviewCrashed -> detail
            is FailureReason.PreviewHung -> detail
            else -> toString()
        }

    private companion object {
        val BIND_TIMEOUT = 30.seconds
        /** Process start to first frame; a cold first composition on a slow device takes several seconds. */
        val RENDER_TIMEOUT = 30.seconds
        val HEARTBEAT_INTERVAL = 1.seconds
        val STABLE_AFTER_FIRST_FRAME = 2.seconds
        val CRASH_REPORT_GRACE = 300.milliseconds
        const val SNAPSHOT_WIDTH = 360
    }
}

/** A binder call that returns null instead of throwing when `:preview` is gone. */
private inline fun <T> IPreviewService.call(block: IPreviewService.() -> T): T? = try {
    block()
} catch (e: RemoteException) {
    null
}
