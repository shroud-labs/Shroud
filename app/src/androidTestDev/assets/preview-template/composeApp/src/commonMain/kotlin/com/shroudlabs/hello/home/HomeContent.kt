package com.shroudlabs.hello.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shroudlabs.hello.shroud.shroudId

// C3 fixture: the template's HomeContent plus a counter, as an agent edit would add it.

@Composable
fun HomeContent(title: String) {
    var count by remember { mutableStateOf(0) }
    Column(modifier = Modifier.fillMaxSize().padding(24.dp).shroudId("home/root")) {
        Text(title, modifier = Modifier.shroudId("home/title"))
        Text("Count: $count", modifier = Modifier.shroudId("home/count"))
        Button(onClick = { count++ }, modifier = Modifier.shroudId("home/add")) {
            Text("Add")
        }
    }
}

@Composable
fun HomePreview() {
    HomeContent(title = "Hello, World!")
}
