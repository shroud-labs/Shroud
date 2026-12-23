package com.shroudlabs.shroud.engine.agent

import com.shroudlabs.shroud.core.domain.CodeAgent
import com.shroudlabs.shroud.engine.git.SecretRedactor
import com.shroudlabs.shroud.engine.libraries.PlatformManifestSource
import kotlinx.coroutines.Dispatchers
import org.koin.dsl.bind
import org.koin.dsl.module

val agentModule = module {
    single {
        val platform = get<PlatformManifestSource>()
        AnthropicCodeAgent(
            workspace = get(),
            validator = get(),
            secrets = get(),
            settings = get(),
            usage = get(),
            redactor = SecretRedactor.bundled(),
            platformLibraries = { platform.load().catalog },
            ioDispatcher = Dispatchers.IO,
        )
    } bind CodeAgent::class
    single { ApiKeyVerifier(Dispatchers.IO) }
}
