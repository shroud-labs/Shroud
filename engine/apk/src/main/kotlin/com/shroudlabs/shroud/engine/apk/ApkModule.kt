package com.shroudlabs.shroud.engine.apk

import android.content.pm.ApplicationInfo
import java.io.File
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val apkModule = module {
    single { ApkSigning(Clock.System) }
    single { ApkBuilder(androidContext(), storage = get(), libraries = get(), signing = get(), ioDispatcher = Dispatchers.IO) }
    single { AppInstaller(androidContext(), Dispatchers.IO) }
    single {
        val context = androidContext()
        val installer = get<AppInstaller>()
        ShroudUpdater(
            releases = get(),
            install = installer::install,
            installed = InstalledApp(
                packageName = context.packageName,
                versionName = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty(),
                isDebuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0,
            ),
            downloadDir = File(context.cacheDir, "shroud-update"),
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        )
    }
}
