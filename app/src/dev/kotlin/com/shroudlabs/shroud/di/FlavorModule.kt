package com.shroudlabs.shroud.di

import com.shroudlabs.shroud.core.domain.AppFlavor
import com.shroudlabs.shroud.engine.compiler.compilerModule
import com.shroudlabs.shroud.engine.libraries.librariesModule
import com.shroudlabs.shroud.engine.preview.previewModule
import com.shroudlabs.shroud.lab.PreviewLabViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val flavorModule = module {
    // previewModule rebinds PreviewEngine (runtimeModule binds the interpreter) until C4.
    includes(compilerModule, librariesModule, previewModule)
    viewModelOf(::PreviewLabViewModel)
    single { AppFlavor.Dev }
    single(createdAtStart = true) { DevSecretsImporter(androidContext(), get()).apply { importOnce() } }
}
