package com.shroudlabs.shroud.di

import com.shroudlabs.shroud.core.domain.AppFlavor
import com.shroudlabs.shroud.engine.compiler.compilerModule
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val flavorModule = module {
    includes(compilerModule)
    single { AppFlavor.Dev }
    single(createdAtStart = true) { DevSecretsImporter(androidContext(), get()).apply { importOnce() } }
}
