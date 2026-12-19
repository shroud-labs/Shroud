package com.shroudlabs.shroud.engine.runtime

import com.shroudlabs.shroud.core.domain.PreviewEngine
import kotlinx.coroutines.Dispatchers
import org.koin.dsl.bind
import org.koin.dsl.module

val runtimeModule = module {
    single { InterpretedPreview(workspace = get(), ioDispatcher = Dispatchers.IO) } bind PreviewEngine::class
    single { CompatibilityChecker(workspace = get(), ioDispatcher = Dispatchers.IO) }
}
