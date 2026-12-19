package com.shroudlabs.shroud.di

import com.shroudlabs.shroud.lab.PreviewLabViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val buildTypeModule = module {
    viewModelOf(::PreviewLabViewModel)
    single(createdAtStart = true) { DevSecretsImporter(androidContext(), get()).apply { importOnce() } }
}
