package com.shroudlabs.shroud.engine.voice

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val voiceModule = module {
    single { VoiceRecognizer(androidContext()) }
}
