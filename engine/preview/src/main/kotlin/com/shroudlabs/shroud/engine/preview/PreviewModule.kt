package com.shroudlabs.shroud.engine.preview

import com.shroudlabs.shroud.core.domain.PreviewEngine
import com.shroudlabs.shroud.engine.compiler.CompilerValidator
import kotlinx.coroutines.Dispatchers
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.bind
import org.koin.dsl.module

val previewModule = module {
    single {
        CompiledPreview(
            context = androidContext(),
            storage = get(),
            compiler = get(),
            validator = get<CompilerValidator>(),
            ioDispatcher = Dispatchers.IO,
        )
    } bind PreviewEngine::class
}
