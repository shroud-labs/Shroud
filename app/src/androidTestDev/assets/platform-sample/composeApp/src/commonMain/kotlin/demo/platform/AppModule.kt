package demo.platform

import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val appModule = module {
    single { createHttpClient() }
    singleOf(::JokeApi)
    viewModelOf(::JokeViewModel)
}
