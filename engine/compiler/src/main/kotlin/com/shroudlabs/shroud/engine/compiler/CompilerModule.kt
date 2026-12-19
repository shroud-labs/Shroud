package com.shroudlabs.shroud.engine.compiler

import com.shroudlabs.shroud.core.domain.CodeValidator
import kotlinx.coroutines.Dispatchers
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.bind
import org.koin.dsl.module

val compilerModule = module {
    single { CompilerClient(androidContext(), storage = get(), libraries = get(), ioDispatcher = Dispatchers.IO) }
    single { CompilerValidator(workspace = get(), compiler = get()) } bind CodeValidator::class
}
