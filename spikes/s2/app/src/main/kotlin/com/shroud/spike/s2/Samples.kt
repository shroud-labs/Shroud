package com.shroud.spike.s2

object Samples {
    const val FILE = "App.kt"

    val helloWorld = """
package app

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*

@Composable
fun App() {
    var count by remember { mutableStateOf(0) }
    val zero = 0
    Column(modifier = Modifier.padding(16.dp)) {
        Text("Hello, Shroud!")
        Text("Clicked ${'$'}count times")
        Button(onClick = { count++ }) {
            Text("Add one")
        }
        Greeting(name = "World")
        Text("Broken: ${'$'}{10 / zero}")
        FancyChart(points = 3)
        Button(onClick = { count = count / zero }) {
            Text("Crash in onClick")
        }
        Text("Still rendering after the broken nodes")
    }
}

@Composable
fun Greeting(name: String) {
    Row {
        Text("Hi, ${'$'}name")
    }
}
""".trimStart()

    /** ~1,000-line synthetic file for parse-speed measurement. */
    val large: String = buildString {
        append("package app\n\n")
        repeat(60) { i ->
            append(
                """
@Composable
fun Screen$i(title: String) {
    var count by remember { mutableStateOf($i) }
    val step = ${i + 1}
    Column(modifier = Modifier.padding(16.dp).fillMaxWidth()) {
        Text("Screen $i: ${'$'}title")
        Text("Count ${'$'}{count * step + 1}")
        Button(onClick = { count += step }) {
            Text("Add ${'$'}step")
        }
        Row {
            Text("Left")
            Text("Right")
        }
    }
}
""",
            )
        }
    }
}
