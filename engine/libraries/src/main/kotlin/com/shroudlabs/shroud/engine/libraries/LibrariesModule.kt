package com.shroudlabs.shroud.engine.libraries

import kotlinx.coroutines.Dispatchers
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val librariesModule = module {
    single { PlatformManifestSource(androidContext()) }
    single { CompatibilityChecker(workspace = get(), platform = get(), ioDispatcher = Dispatchers.IO) }
}
