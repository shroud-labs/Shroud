package demo.platform

import kotlin.time.Clock
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

fun appModule(dataStorePath: String) = module {
    single { createHttpClient() }
    single { createDataStore(dataStorePath) }
    single<Clock> { Clock.System }
    singleOf(::JokeApi)
    singleOf(::StartCounter)
    viewModelOf(::JokeViewModel)
}
