package com.shroudlabs.hello.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.shroudlabs.hello.shroud.shroudId

// Shroud previews this file with its interpreter: keep it inside the subset in CLAUDE.md.

@Composable
fun HomeContent(title: String) {
    val tips = listOf("Drink a glass of water", "Take a short walk", "Call a friend")
    var tipIndex by remember { mutableStateOf(0) }
    Column(modifier = Modifier.fillMaxSize().padding(24.dp).shroudId("home/root")) {
        Text(title, color = Color(0xFFE91E63), modifier = Modifier.shroudId("home/title"))
        Spacer(modifier = Modifier.height(16.dp).shroudId("home/tip_spacing"))
        Text(tips[tipIndex], modifier = Modifier.shroudId("home/tip"))
        Button(onClick = { tipIndex++ }, modifier = Modifier.shroudId("home/next_tip")) {
            Text("Next tip", modifier = Modifier.shroudId("home/next_tip_label"))
        }
    }
}

@Composable
fun HomePreview() {
    HomeContent(title = "Hello, World!")
}
