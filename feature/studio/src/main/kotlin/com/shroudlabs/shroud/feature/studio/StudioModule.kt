package com.shroudlabs.shroud.feature.studio

import com.shroudlabs.shroud.core.data.AppSettings
import com.shroudlabs.shroud.core.domain.ProjectId
import kotlin.time.Clock
import kotlinx.coroutines.flow.first
import org.koin.core.module.dsl.viewModel
import org.koin.core.parameter.parametersOf
import org.koin.dsl.module

val studioModule = module {
    factory { params ->
        val settings: AppSettings = get()
        StudioCoordinator(
            projectId = params.get<ProjectId>(),
            agent = get(),
            preview = get(),
            git = get(),
            projects = get(),
            clock = Clock.System,
            devDetails = { BuildConfig.DEBUG && settings.devMode.first() },
        )
    }
    viewModel { params ->
        val projectId = params.get<ProjectId>()
        StudioViewModel(
            projectId = projectId,
            coordinator = get { parametersOf(projectId) },
            preview = get(),
            voice = get(),
            projects = get(),
            connectivity = get(),
        )
    }
}
