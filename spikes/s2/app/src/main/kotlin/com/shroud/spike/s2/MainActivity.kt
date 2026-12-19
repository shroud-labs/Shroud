package com.shroud.spike.s2

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.shroud.spike.s2.ast.KFile
import com.shroud.spike.s2.ast.SourceRange
import com.shroud.spike.s2.interp.Interpreter
import com.shroud.spike.s2.interp.NodeTracker
import com.shroud.spike.s2.interp.RenderEntry
import com.shroud.spike.s2.parse.FlavorParsers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val parser = FlavorParsers.primary
        // Optional external source (T1 check): `--es file <name in filesDir> --es entry <fun>`.
        val external = intent.getStringExtra("file")?.let { java.io.File(filesDir, it) }?.takeIf { it.isFile }
        val fileName = external?.name ?: Samples.FILE
        val source = external?.readText() ?: Samples.helloWorld
        val entry = intent.getStringExtra("entry") ?: "App"
        val parsed: Result<KFile> = runCatching { parser.parse(fileName, source) }
        parsed.onFailure { Log.e(TAG, "parse failed", it) }
        runCatching { parser.dump(source) }.getOrNull()?.let { Log.i(TAG, "tree: $it") }
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    SpikeScreen(parser.name, parsed, source, entry)
                }
            }
        }
    }

    companion object {
        const val TAG = "S2"
    }
}

@Composable
private fun SpikeScreen(parserName: String, parsed: Result<KFile>, source: String, entry: String) {
    val tracker = remember { NodeTracker() }
    var selectMode by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<SourceRange?>(null) }
    var runtimeError by remember { mutableStateOf<String?>(null) }
    var bench by remember { mutableStateOf<String?>(null) }
    var previewOrigin by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    val interpreter = remember(parsed) {
        parsed.getOrNull()?.let { Interpreter(it, tracker) { msg -> runtimeError = msg; Log.w(MainActivity.TAG, msg) } }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Parser: $parserName", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.weight(1f))
            Text("Select")
            Switch(
                checked = selectMode,
                onCheckedChange = { selectMode = it; if (!it) selected = null },
                modifier = Modifier.semantics { contentDescription = "select-mode" },
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = {
                bench = "Running…"
                scope.launch {
                    val text = withContext(Dispatchers.Default) {
                        runCatching { Benchmark.run(FlavorParsers.all) }.getOrElse { "Benchmark failed: $it" }
                    }
                    Log.i(MainActivity.TAG, "bench:\n$text")
                    bench = text
                }
            }) { Text("Bench") }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .border(1.dp, Color.Gray)
                .onGloballyPositioned { previewOrigin = it.boundsInRoot().topLeft },
        ) {
            if (interpreter == null) {
                Text("Parse failed: ${parsed.exceptionOrNull()}", Modifier.padding(16.dp))
            } else {
                RenderEntry(interpreter, entry)
            }
            if (selectMode) {
                SelectOverlay(
                    selected = selected,
                    boundsOf = { r -> tracker.boundsOf(r)?.translate(-previewOrigin) },
                    onTap = { local ->
                        selected = tracker.hit(local + previewOrigin)
                        Log.i(MainActivity.TAG, "tap $local -> ${selected?.label()}")
                    },
                )
            }
        }
        Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()).padding(top = 8.dp)) {
            selected?.let {
                Text("Selected: ${it.label()}", Modifier.semantics { contentDescription = "selected-range" })
                Text(source.substring(it.startOffset, it.endOffset).lines().first(), style = MaterialTheme.typography.bodySmall)
            }
            runtimeError?.let { Text("Runtime error (caught): $it", color = MaterialTheme.colorScheme.error) }
            bench?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
private fun SelectOverlay(selected: SourceRange?, boundsOf: (SourceRange) -> androidx.compose.ui.geometry.Rect?, onTap: (Offset) -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures(onTap = onTap) }
            .drawWithContent {
                drawContent()
                val r = selected?.let(boundsOf) ?: return@drawWithContent
                drawRect(Color(0xFF2962FF), topLeft = r.topLeft, size = Size(r.width, r.height), style = Stroke(3.dp.toPx()))
            },
    )
}
