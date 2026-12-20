package com.shroudlabs.hello.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.shroudlabs.hello.shroud.shroudId

@Composable
fun HomeContent(title: String) {
    Column(modifier = Modifier.fillMaxSize().padding(24.dp).shroudId("home/root")) {
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.shroudId("home/title"),
        )
    }
}

@Composable
fun HomePreview() {
    HomeContent(title = "Hello, World!")
}
