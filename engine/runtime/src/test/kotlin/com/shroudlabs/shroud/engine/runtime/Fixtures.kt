package com.shroudlabs.shroud.engine.runtime

const val TEMPLATE_HOME_CONTENT = """package com.shroudlabs.hello.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shroudlabs.hello.shroud.shroudId

// Shroud previews this file with its interpreter: keep it inside the subset in CLAUDE.md.

@Composable
fun HomeContent(title: String) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp).shroudId("home/root")) {
        Text(title, modifier = Modifier.shroudId("home/title"))
    }
}

@Composable
fun HomePreview() {
    HomeContent(title = "Hello, World!")
}
"""

fun program(source: String, entry: String = "Preview"): Program =
    Program.compile(listOf(SourceFile("Test.kt", source)), entry)
