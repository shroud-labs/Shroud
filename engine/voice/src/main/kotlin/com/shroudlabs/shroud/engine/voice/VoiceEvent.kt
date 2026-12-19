package com.shroudlabs.shroud.engine.voice

import android.speech.SpeechRecognizer

/** One listening session's output. A session ends after exactly one [Final] or [Failed]. */
sealed interface VoiceEvent {
    /** The recognizer opened the microphone; the user can speak now. */
    data object Ready : VoiceEvent

    /** Input loudness in `0..1`, for the mic animation. */
    data class Level(val value: Float) : VoiceEvent

    data class Partial(val text: String) : VoiceEvent

    data class Final(val text: String) : VoiceEvent

    data class Failed(val error: VoiceError) : VoiceEvent
}

enum class VoiceError {
    MissingPermission,
    Unavailable,
    NoSpeech,
    NoMatch,
    Network,
    Busy,
    LanguageUnsupported,
    Audio,
    Unknown,
}

internal fun voiceErrorOf(code: Int): VoiceError = when (code) {
    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> VoiceError.MissingPermission
    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> VoiceError.NoSpeech
    SpeechRecognizer.ERROR_NO_MATCH -> VoiceError.NoMatch
    SpeechRecognizer.ERROR_NETWORK,
    SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
    SpeechRecognizer.ERROR_SERVER,
    SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
    -> VoiceError.Network
    SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
    SpeechRecognizer.ERROR_TOO_MANY_REQUESTS,
    -> VoiceError.Busy
    SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
    SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
    -> VoiceError.LanguageUnsupported
    SpeechRecognizer.ERROR_AUDIO -> VoiceError.Audio
    else -> VoiceError.Unknown
}

// onRmsChanged reports roughly -2 dB (silence) to 10 dB (loud speech) on Google recognizers.
private const val RMS_SILENCE_DB = -2f
private const val RMS_LOUD_DB = 10f

internal fun levelOf(rmsDb: Float): Float =
    ((rmsDb - RMS_SILENCE_DB) / (RMS_LOUD_DB - RMS_SILENCE_DB)).coerceIn(0f, 1f)
