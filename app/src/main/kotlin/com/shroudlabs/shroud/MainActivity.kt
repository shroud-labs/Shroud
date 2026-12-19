package com.shroudlabs.shroud

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.shroudlabs.shroud.core.designsystem.preview.ComponentGallery
import com.shroudlabs.shroud.core.designsystem.theme.ShroudTheme

// Placeholder until the app shell (F5) adds Koin, Navigation 3 and the Projects screen.
// Shows the design-system gallery so F2 can be reviewed on a device.
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ShroudTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    ComponentGallery(modifier = Modifier.safeDrawingPadding())
                }
            }
        }
    }
}
