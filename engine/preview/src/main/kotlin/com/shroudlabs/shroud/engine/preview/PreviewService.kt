package com.shroudlabs.shroud.engine.preview

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.RemoteException
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.MotionEvent
import android.view.SurfaceControlViewHost
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.platform.ComposeView
import dalvik.system.InMemoryDexClassLoader
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Runs the wrapped app in the `:preview` process: dex bytes from memory, the entry composable in a
 * ComposeView, shown through a SurfaceControlViewHost that Shroud embeds. Any exception from the
 * app's code is left uncaught: the handler reports it and the process dies, Shroud stays up.
 * Never touches Koin, SecretStore or the network.
 */
class PreviewService : Service() {
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var callback: IPreviewCallback? = null
    private var current: Running? = null

    private class Running(val host: SurfaceControlViewHost, val frame: SelectFrame, val owner: PreviewOwner)

    @SuppressLint("DefaultUncaughtExceptionDelegation")
    override fun onCreate() {
        super.onCreate()
        // Not chained to Android's default handler: that one reports to the system (crash dialog)
        // and can block the main thread for seconds before the process dies.
        Thread.setDefaultUncaughtExceptionHandler { _, error ->
            Log.e(TAG, "the wrapped app crashed", error)
            runCatching { callback?.onCrash(Log.getStackTraceString(error.unwrapped())) }
            Process.killProcess(Process.myPid())
            System.exit(CRASH_EXIT_CODE)
        }
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onDestroy() {
        release()
        super.onDestroy()
    }

    private val binder = object : IPreviewService.Stub() {
        override fun pid(): Int = Process.myPid()

        override fun setCallback(cb: IPreviewCallback?) {
            callback = cb
        }

        override fun render(request: Bundle) {
            val r = PreviewProtocol.renderRequest(request)
            main.post { render(r) }
        }

        override fun resize(width: Int, height: Int) {
            main.post { current?.host?.relayout(width, height) }
        }

        override fun setSelectMode(enabled: Boolean) {
            main.post { current?.frame?.selecting = enabled }
        }

        override fun ping(seq: Long) {
            main.post { send { onPong(seq) } }
        }

        override fun hitTest(x: Float, y: Float): Bundle =
            onMain(Bundle()) { PreviewProtocol.selection(current?.frame?.let { SemanticsProbe.hitTest(it, x, y) }) }

        override fun describe(): Bundle =
            onMain(Bundle()) { PreviewProtocol.nodes(current?.frame?.let(SemanticsProbe::describe).orEmpty()) }

        override fun snapshot(maxWidth: Int): ByteArray? = onMain(null) { current?.frame?.let { snapshot(it, maxWidth) } }
    }

    private fun render(r: PreviewProtocol.RenderRequest) {
        release()
        val (loader, entry) = try {
            loadEntry(r)
        } catch (e: ReflectiveOperationException) {
            send { onRendered(PreviewProtocol.error(r.generation, Log.getStackTraceString(e))) }
            return
        } catch (e: LinkageError) {
            send { onRendered(PreviewProtocol.error(r.generation, Log.getStackTraceString(e))) }
            return
        }
        val display = getSystemService(DisplayManager::class.java).getDisplay(r.displayId)
        val displayContext = createDisplayContext(display)
        r.resources?.let { AppResources.install(displayContext.resources, File(it)) }
        val projectContext = ProjectContext(displayContext, File(r.dataDir), r.prefsPrefix)
        // Older libraries read their files through the thread's context class loader.
        Thread.currentThread().contextClassLoader = loader
        AppResources.startProviders(loader, projectContext, r.providers)
        val context: Context = ContextThemeWrapper(projectContext, android.R.style.Theme_DeviceDefault_DayNight)
        val owner = PreviewOwner()
        val compose = ComposeView(context).apply { setContent { InvokeEntry(entry) } }
        val frame = SelectFrame(context, onSelect = { x, y -> select(x, y) }).apply { addView(compose) }
        owner.install(frame)
        frame.reportFirstFrame { send { onFirstFrame(r.generation) } }
        val host = SurfaceControlViewHost(context, display, r.hostToken)
        host.setView(frame, r.width, r.height)
        current = Running(host, frame, owner)
        send { onRendered(PreviewProtocol.shown(r.generation, host.surfacePackage!!)) }
    }

    private fun loadEntry(r: PreviewProtocol.RenderRequest): Pair<ClassLoader, Method> {
        val dex = r.dexPaths.map { ByteBuffer.wrap(File(it).readBytes()) }.toTypedArray()
        val parent = r.resources?.let { AppResourceLoader(classLoader, File(it)) } ?: classLoader
        val loader = InMemoryDexClassLoader(dex, parent)
        val entry = loader.loadClass(r.entry.className)
            .getMethod(r.entry.methodName, Composer::class.java, Int::class.javaPrimitiveType)
        return loader to entry
    }

    private fun select(x: Float, y: Float) {
        val frame = current?.frame ?: return
        val hit = SemanticsProbe.hitTest(frame, x, y)
        frame.highlight = hit?.bounds
        send { onSelected(PreviewProtocol.selection(hit)) }
    }

    /** Draws the app in software, scaled down; the result stays far below the 1 MB binder limit. */
    // Drawing needs the main thread, and the scaled JPEG is small enough to compress there too.
    @SuppressLint("ThreadConstraint")
    private fun snapshot(frame: SelectFrame, maxWidth: Int): ByteArray? {
        if (frame.width == 0 || frame.height == 0) return null
        val scale = minOf(1f, maxWidth.toFloat() / frame.width)
        val bitmap = Bitmap.createBitmap((frame.width * scale).toInt(), (frame.height * scale).toInt(), Bitmap.Config.ARGB_8888)
        return try {
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            frame.drawApp(canvas)
            ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, SNAPSHOT_QUALITY, out)
                out.toByteArray()
            }
        } catch (e: RuntimeException) {
            // Hardware bitmaps (e.g. images loaded by Coil) can't be drawn on a software canvas.
            Log.w(TAG, "snapshot failed", e)
            null
        } finally {
            bitmap.recycle()
        }
    }

    private fun release() {
        current?.let {
            it.host.release()
            it.owner.destroy()
        }
        current = null
    }

    private fun send(call: IPreviewCallback.() -> Unit) {
        val cb = callback ?: return
        try {
            cb.call()
        } catch (e: RemoteException) {
            Log.w(TAG, "Shroud went away", e)
        }
    }

    /** Runs [block] on the main thread and waits; a hung app returns [fallback] after the timeout. */
    private fun <T> onMain(fallback: T, block: () -> T): T {
        var result = fallback
        val done = CountDownLatch(1)
        main.post {
            result = block()
            done.countDown()
        }
        return if (done.await(QUERY_TIMEOUT_MS, TimeUnit.MILLISECONDS)) result else fallback
    }

    private companion object {
        const val TAG = "PreviewService"
        const val QUERY_TIMEOUT_MS = 2_000L
        const val CRASH_EXIT_CODE = 10
        const val SNAPSHOT_QUALITY = 80
    }
}

/** Calls the compiled `@Composable fun X()` (JVM: `X(Composer, int)`) in this composition. */
@Composable
private fun InvokeEntry(entry: Method) {
    invoke(entry, currentComposer)
}

// Outside the composable: the Compose compiler forbids try/catch around composable code.
private fun invoke(entry: Method, composer: Composer) {
    try {
        entry.invoke(null, composer, 0)
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }
}

private fun Throwable.unwrapped(): Throwable = (this as? InvocationTargetException)?.targetException ?: this

/** Hosts the app; in select mode it swallows touches, reports where the user tapped and outlines the hit. */
@SuppressLint("ViewConstructor")
private class SelectFrame(context: Context, private val onSelect: (Float, Float) -> Unit) : FrameLayout(context) {
    var selecting = false
        set(value) {
            field = value
            if (!value) highlight = null
        }

    var highlight: Rect? = null
        set(value) {
            field = value
            invalidate()
        }

    private var drawingSnapshot = false

    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * resources.displayMetrics.density
        // Shroud's brand violet, so the outline reads as Shroud, not as part of the app.
        color = Color.rgb(0x76, 0x6A, 0xB5)
    }

    init {
        setWillNotDraw(false)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val bounds = highlight ?: return
        if (!drawingSnapshot) canvas.drawRect(bounds, outline)
    }

    /** Draws the app without the selection outline. */
    fun drawApp(canvas: Canvas) {
        drawingSnapshot = true
        try {
            draw(canvas)
        } finally {
            drawingSnapshot = false
        }
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = selecting

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!selecting) return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP) onSelect(event.x, event.y)
        return true
    }

    fun reportFirstFrame(onDrawn: () -> Unit) {
        val listener = object : ViewTreeObserver.OnDrawListener {
            private var seen = false

            override fun onDraw() {
                if (seen) return
                seen = true
                // Removing a draw listener from inside onDraw is not allowed; post it.
                post {
                    viewTreeObserver.removeOnDrawListener(this)
                    onDrawn()
                }
            }
        }
        viewTreeObserver.addOnDrawListener(listener)
    }
}
