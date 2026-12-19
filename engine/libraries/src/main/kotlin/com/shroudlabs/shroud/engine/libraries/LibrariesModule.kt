package com.shroudlabs.shroud.engine.libraries

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val librariesModule = module {
    single { PlatformManifestSource(androidContext()) }
}
