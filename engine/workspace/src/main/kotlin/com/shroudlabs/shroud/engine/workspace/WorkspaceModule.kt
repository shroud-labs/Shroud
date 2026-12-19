package com.shroudlabs.shroud.engine.workspace

import kotlinx.coroutines.Dispatchers
import org.koin.dsl.module

val workspaceModule = module {
    single { Workspace(storage = get(), template = TemplateSpec.HelloWorld, ioDispatcher = Dispatchers.IO) }
}
