package com.shroudlabs.shroud.engine.voice

import android.speech.SpeechRecognizer
import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceEventTest {

    @Test
    fun errorCodesMapToVoiceErrors() {
        val expected = mapOf(
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS to VoiceError.MissingPermission,
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT to VoiceError.NoSpeech,
            SpeechRecognizer.ERROR_NO_MATCH to VoiceError.NoMatch,
            SpeechRecognizer.ERROR_NETWORK to VoiceError.Network,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT to VoiceError.Network,
            SpeechRecognizer.ERROR_SERVER to VoiceError.Network,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED to VoiceError.Network,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY to VoiceError.Busy,
            SpeechRecognizer.ERROR_TOO_MANY_REQUESTS to VoiceError.Busy,
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED to VoiceError.LanguageUnsupported,
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE to VoiceError.LanguageUnsupported,
            SpeechRecognizer.ERROR_AUDIO to VoiceError.Audio,
            SpeechRecognizer.ERROR_CLIENT to VoiceError.Unknown,
            999 to VoiceError.Unknown,
        )
        expected.forEach { (code, error) -> assertEquals(error, voiceErrorOf(code), "code $code") }
    }

    @Test
    fun levelIsClampedToUnitRange() {
        assertEquals(0f, levelOf(-10f))
        assertEquals(0f, levelOf(-2f))
        assertEquals(0.5f, levelOf(4f))
        assertEquals(1f, levelOf(10f))
        assertEquals(1f, levelOf(30f))
    }
}
