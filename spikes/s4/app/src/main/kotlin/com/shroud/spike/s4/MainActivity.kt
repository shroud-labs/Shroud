package com.shroud.spike.s4

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.Process
import android.util.Log
import android.view.SurfaceControlViewHost
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private val compiler by lazy { OnDeviceCompiler(applicationContext) }
    private val source = mutableStateOf(SAMPLE)
    private val status = mutableStateOf("Idle")
    private val crash = mutableStateOf<String?>(null)
    private val lines = mutableStateListOf<String>()
    private var surfaceView: SurfaceView? = null
    private var service: IPreviewService? = null
    private var lastDex: ByteArray? = null

    private val crashCallback = object : IPreviewCallback.Stub() {
        override fun onCrash(stackTrace: String) {
            runOnUiThread { crash.value = stackTrace.lines().take(6).joinToString("\n") }
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val svc = IPreviewService.Stub.asInterface(binder)
            service = svc
            binder.linkToDeath({
                runOnUiThread {
                    service = null
                    status.value = "The app crashed. Shroud is fine (host pid ${Process.myPid()})."
                    log("binderDied: preview process is gone")
                }
            }, 0)
            svc.setCallback(crashCallback)
            log("preview connected: host pid ${Process.myPid()}, preview pid ${svc.pid()}")
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        bindPreview()
        setContent { MaterialTheme { Surface { Screen() } } }
    }

    override fun onDestroy() {
        unbindService(connection)
        super.onDestroy()
    }

    private fun bindPreview() {
        bindService(Intent(this, PreviewService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    private fun log(line: String) {
        Log.i("S4", line)
        lines += line
    }

    private fun compileAndPreview(text: String = source.value) {
        lifecycleScope.launch {
            status.value = "Compiling…"
            crash.value = null
            try {
                // kotlinc recurses deeply; give it a big stack.
                val result = onBigStack {
                    compiler.prepare { runOnUiThread { log(it) } }
                    compiler.compile(text)
                }
                result.log.forEach(::log)
                val dex = result.dex ?: run { status.value = "Compile failed"; return@launch }
                lastDex = dex
                render(dex)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                log("pipeline threw: ${Log.getStackTraceString(t).lines().take(8).joinToString("\n")}")
                status.value = "Failed"
            }
        }
    }

    private suspend fun render(dex: ByteArray) {
        val sv = surfaceView ?: return
        val svc = service ?: run { status.value = "Preview process not connected"; return }
        val t0 = System.currentTimeMillis()
        val bundle = withContext(Dispatchers.IO) {
            svc.render(dex, "preview.PreviewKt", "Preview", sv.hostToken, sv.display.displayId, sv.width, sv.height)
        }
        bundle.classLoader = SurfaceControlViewHost.SurfacePackage::class.java.classLoader
        val pkg = bundle.getParcelable("pkg", SurfaceControlViewHost.SurfacePackage::class.java)
        if (pkg == null) {
            log("render error: ${bundle.getString("error")?.lines()?.take(12)?.joinToString("\n")}")
            status.value = "Render failed"
            return
        }
        sv.setChildSurfacePackage(pkg)
        log("rendered in preview pid ${bundle.getInt("pid")} in ${System.currentTimeMillis() - t0} ms")
        status.value = "Previewing compiled code"
    }

    private fun reload() {
        crash.value = null
        if (service == null) bindPreview()
        lifecycleScope.launch {
            // Wait for the (re)connection, then re-render the last good dex.
            repeat(50) { if (service == null) kotlinx.coroutines.delay(100) }
            lastDex?.let { render(it) }
        }
    }

    @Composable
    private fun Screen() {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)
                .semantics { testTagsAsResourceId = true },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("S4 compiled preview", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = source.value,
                onValueChange = { source.value = it },
                modifier = Modifier.fillMaxWidth().height(170.dp).testTag("source"),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 10.sp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { compileAndPreview() }, modifier = Modifier.testTag("compile")) { Text("Compile + preview") }
                Button(onClick = ::reload, modifier = Modifier.testTag("reload")) { Text("Reload") }
                Button(
                    onClick = { compileAndPreview(source.value + "\nfun broken(): Int = \"oops\"\n") },
                    modifier = Modifier.testTag("broken"),
                ) { Text("Broken") }
            }
            Text(status.value, modifier = Modifier.testTag("status"))
            crash.value?.let {
                Card(Modifier.fillMaxWidth().testTag("crashCard")) {
                    Text("The app crashed:\n$it", modifier = Modifier.padding(8.dp), fontSize = 10.sp)
                }
            }
            AndroidView(
                // Embedded windows get touches only when z-ordered above the host window.
                factory = { SurfaceView(it).also { sv -> sv.setZOrderOnTop(true); surfaceView = sv } },
                modifier = Modifier.fillMaxWidth().height(260.dp).background(Color.LightGray).testTag("preview"),
            )
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                lines.forEach { Text(it, fontFamily = FontFamily.Monospace, fontSize = 9.sp) }
            }
        }
    }
}

private suspend fun <T> onBigStack(block: () -> T): T = suspendCancellableCoroutine { cont ->
    Thread(null, { cont.resumeWith(runCatching(block)) }, "s4-compiler", 64L * 1024 * 1024).start()
}

private val SAMPLE = """
package preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Composable
fun Preview() {
    var count by remember { mutableStateOf(0) }
    Column(Modifier.padding(16.dp)) {
        Text("Compiled on device: ${'$'}count")
        Row {
            Button(onClick = { count++ }) { Text("Add") }
            Spacer(Modifier.width(8.dp))
            Button(onClick = { error("boom from compiled code") }) { Text("Crash") }
        }
        Canvas(Modifier.size(48.dp)) { drawCircle(Color(0xFF6750A4)) }
    }
}
""".trimIndent()
