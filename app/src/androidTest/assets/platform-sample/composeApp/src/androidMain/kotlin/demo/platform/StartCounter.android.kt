package demo.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberDataStorePath(name: String): String {
    val context = LocalContext.current
    return remember(name) { context.filesDir.resolve(name).absolutePath }
}
