package com.shroudlabs.shroud.engine.apk

import kotlin.time.Clock
import kotlinx.coroutines.Dispatchers
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val apkModule = module {
    single { ApkSigning(Clock.System) }
    single { ApkBuilder(androidContext(), storage = get(), libraries = get(), signing = get(), ioDispatcher = Dispatchers.IO) }
    single { AppInstaller(androidContext(), Dispatchers.IO) }
}
