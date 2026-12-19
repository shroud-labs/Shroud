package com.shroudlabs.shroud.feature.projects

import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val projectsModule = module {
    viewModelOf(::ProjectsViewModel)
}
