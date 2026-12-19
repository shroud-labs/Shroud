package com.shroudlabs.shroud.engine.libraries

import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import kotlinx.coroutines.Dispatchers
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val librariesModule = module {
    single { PlatformManifestSource(androidContext()) }
    single {
        ProjectLibraries(
            workspace = get(),
            storage = get(),
            platform = get(),
            cacheDir = File(androidContext().noBackupFilesDir, "libraries"),
            engine = OkHttp.create(),
            ioDispatcher = Dispatchers.IO,
        )
    }
    single { CompatibilityChecker(workspace = get(), platform = get(), libraries = get(), ioDispatcher = Dispatchers.IO) }
}
