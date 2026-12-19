package com.shroud.spike.s4

import android.app.Service
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.SurfaceControlViewHost
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.currentComposer
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dalvik.system.InMemoryDexClassLoader
import java.lang.reflect.Method
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Runs in the separate `:preview` process. Loads compiled dex from memory (no dex file is ever
 * written or loaded) and renders it into a SurfaceControlViewHost whose SurfacePackage the host
 * embeds in a SurfaceView. A crash here kills only this process.
 */
class PreviewService : Service() {

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var callback: IPreviewCallback? = null
    private var viewHost: SurfaceControlViewHost? = null

    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { callback?.onCrash(Log.getStackTraceString(error)) }
            previous?.uncaughtException(thread, error)
        }
        Log.i(TAG, "preview process up: pid=${Process.myPid()} uid=${Process.myUid()} isolated=${Process.isIsolated()}")
    }

    override fun onBind(intent: Intent): IBinder = binder

    private val binder = object : IPreviewService.Stub() {
        override fun setCallback(cb: IPreviewCallback?) {
            callback = cb
        }

        override fun pid(): Int = Process.myPid()

        override fun render(
            dex: ByteArray, className: String, methodName: String,
            hostToken: IBinder, displayId: Int, width: Int, height: Int,
        ): Bundle {
            var result = Bundle()
            val done = CountDownLatch(1)
            main.post {
                result = try {
                    doRender(dex, className, methodName, hostToken, displayId, width, height)
                } catch (t: Throwable) {
                    Log.e(TAG, "render failed", t)
                    Bundle().apply { putString("error", Log.getStackTraceString(t)) }
                }
                done.countDown()
            }
            if (!done.await(10, TimeUnit.SECONDS)) return Bundle().apply { putString("error", "render timed out") }
            return result
        }
    }

    private fun doRender(
        dex: ByteArray, className: String, methodName: String,
        hostToken: IBinder, displayId: Int, width: Int, height: Int,
    ): Bundle {
        val loader = InMemoryDexClassLoader(ByteBuffer.wrap(dex), classLoader)
        val entry = loader.loadClass(className)
            .getMethod(methodName, Composer::class.java, Int::class.javaPrimitiveType)
        val display = getSystemService(DisplayManager::class.java).getDisplay(displayId)
        val context = ContextThemeWrapper(createDisplayContext(display), android.R.style.Theme_Material_Light_NoActionBar)

        viewHost?.release()
        val owner = PreviewOwner()
        val view = ComposeView(context).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setContent {
                MaterialTheme { Surface(Modifier.fillMaxSize()) { InvokeCompiled(entry) } }
            }
        }
        val host = SurfaceControlViewHost(context, display, hostToken)
        host.setView(view, width, height)
        viewHost = host
        return Bundle().apply {
            putParcelable("pkg", host.surfacePackage)
            putInt("pid", Process.myPid())
        }
    }

    override fun onDestroy() {
        viewHost?.release()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "S4Preview"
    }
}

/** Calls the compiled `@Composable fun X()` (JVM signature `X(Composer, int)`) in the current composition. */
@Composable
private fun InvokeCompiled(entry: Method) {
    entry.invoke(null, currentComposer, 0)
}

private class PreviewOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry
    override val viewModelStore = ViewModelStore()

    init {
        savedState.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }
}
