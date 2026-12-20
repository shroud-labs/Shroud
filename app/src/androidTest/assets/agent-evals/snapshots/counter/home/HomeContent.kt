package com.shroudlabs.hello.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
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
fun HomeContent(title: String, count: Int = 0, onAddOneClick: () -> Unit = {}) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp).shroudId("home/root")) {
        Text(title, color = Color(0xFFE91E63), modifier = Modifier.shroudId("home/title"))
        Spacer(modifier = Modifier.height(16.dp).shroudId("home/count_spacing"))
        Text(
            "Count: $count",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.shroudId("home/count"),
        )
        Spacer(modifier = Modifier.height(8.dp).shroudId("home/button_spacing"))
        Button(onClick = onAddOneClick, modifier = Modifier.shroudId("home/add_one")) {
            Text("Add one", modifier = Modifier.shroudId("home/add_one_label"))
        }
    }
}

@Composable
fun HomePreview() {
    var count by remember { mutableStateOf(0) }
    HomeContent(title = "Hello, World!", count = count, onAddOneClick = { count++ })
}
