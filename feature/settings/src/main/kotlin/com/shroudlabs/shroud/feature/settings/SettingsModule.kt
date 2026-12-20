package com.shroudlabs.shroud.feature.settings

import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val settingsModule = module {
    viewModel {
        SettingsViewModel(
            secrets = get(),
            keyVerifier = get(),
            settings = get(),
            usage = get(),
            auth = get(),
            projects = get(),
            updater = get(),
        )
    }
}
