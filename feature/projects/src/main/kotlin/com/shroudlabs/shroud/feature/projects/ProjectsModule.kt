package com.shroudlabs.shroud.feature.projects

import com.shroudlabs.shroud.feature.projects.create.CreateProjectViewModel
import com.shroudlabs.shroud.feature.projects.create.ProjectCreator
import com.shroudlabs.shroud.feature.projects.importing.ImportProjectViewModel
import com.shroudlabs.shroud.feature.projects.importing.ProjectImporter
import kotlin.time.Clock
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val projectsModule = module {
    single {
        ProjectCreator(
            projects = get(),
            workspace = get(),
            git = get(),
            clock = Clock.System,
        )
    }
    single {
        ProjectImporter(
            projects = get(),
            git = get(),
            repos = get(),
            compatibility = get(),
            clock = Clock.System,
        )
    }
    viewModelOf(::ProjectsViewModel)
    viewModelOf(::CreateProjectViewModel)
    viewModelOf(::ImportProjectViewModel)
}
