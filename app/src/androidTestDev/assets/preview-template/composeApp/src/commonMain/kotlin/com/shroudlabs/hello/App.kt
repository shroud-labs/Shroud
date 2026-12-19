package com.shroudlabs.hello

import androidx.compose.runtime.Composable
import com.shroudlabs.hello.designsystem.HelloTheme
import com.shroudlabs.hello.di.appModule
import com.shroudlabs.hello.home.HomeRoute
import org.koin.compose.KoinApplication
import org.koin.dsl.koinConfiguration

// The whole app starts here, Koin included: Shroud runs App() embedded, without the Android
// Application class or the iOS app's init.
@Composable
fun App() {
    KoinApplication(configuration = koinConfiguration { modules(appModule) }) {
        HelloTheme {
            HomeRoute()
        }
    }
}
