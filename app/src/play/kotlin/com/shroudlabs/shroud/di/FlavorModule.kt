package com.shroudlabs.shroud.di

import com.shroudlabs.shroud.core.domain.AppFlavor
import com.shroudlabs.shroud.core.domain.CodeValidator
import com.shroudlabs.shroud.core.domain.PreviewEngine
import org.koin.dsl.module

val flavorModule = module {
    single { AppFlavor.Play }
    single<CodeValidator> { get<PreviewEngine>() }
}
