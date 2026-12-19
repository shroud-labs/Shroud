package com.shroudlabs.shroud.di

import com.shroudlabs.shroud.core.domain.AppFlavor
import org.koin.dsl.module

val flavorModule = module {
    single { AppFlavor.Play }
}
