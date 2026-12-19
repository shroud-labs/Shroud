package com.shroudlabs.shroud.engine.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.MainThread
import androidx.core.content.ContextCompat
import co.touchlab.kermit.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import java.util.Locale

/**
 * Speech-to-text on the platform [SpeechRecognizer]. The runtime permission request itself is
 * UI work (Studio); this class only checks the grant, fresh on every session.
 */
class VoiceRecognizer(private val context: Context) {

    private var active: SpeechRecognizer? = null

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    /**
     * Starts a session when collected and ends it after one [VoiceEvent.Final] or
     * [VoiceEvent.Failed]. Cancelling the collection cancels the session without a result.
     */
    fun listen(language: Locale = Locale.getDefault()): Flow<VoiceEvent> =
        session(language) { SpeechRecognizer.createSpeechRecognizer(context) }

    /** Ends speech input now; the session still delivers its final transcript. */
    @MainThread
    fun stop() {
        active?.stopListening()
    }

    internal fun session(
        language: Locale,
        configure: Intent.() -> Unit = {},
        create: () -> SpeechRecognizer,
    ): Flow<VoiceEvent> = callbackFlow {
        val listener = Listener(this)
        val recognizer = start(language, configure, create, listener)
        awaitClose {
            if (recognizer != null) {
                if (active === recognizer) active = null
                release(recognizer, cancel = !listener.finished)
            }
        }
    }
        .buffer(Channel.UNLIMITED)
        .flowOn(Dispatchers.Main.immediate)

    /** Returns the started recognizer, or null after sending the failure. */
    private fun ProducerScope<VoiceEvent>.start(
        language: Locale,
        configure: Intent.() -> Unit,
        create: () -> SpeechRecognizer,
        listener: Listener,
    ): SpeechRecognizer? {
        if (!hasPermission()) return null.also { failAndClose(VoiceError.MissingPermission) }
        if (!isAvailable()) return null.also { failAndClose(VoiceError.Unavailable) }
        val recognizer = try {
            create().also { it.setRecognitionListener(listener) }
        } catch (e: RuntimeException) {
            log.w(e) { "Recognizer could not be created" }
            return null.also { failAndClose(VoiceError.Unavailable) }
        }
        active = recognizer
        try {
            recognizer.startListening(recognizerIntent(language).apply(configure))
        } catch (e: SecurityException) {
            log.w(e) { "Microphone permission revoked" }
            failAndClose(VoiceError.MissingPermission)
        }
        return recognizer
    }

    private fun ProducerScope<VoiceEvent>.failAndClose(error: VoiceError) {
        trySend(VoiceEvent.Failed(error))
        close()
    }

    private fun release(recognizer: SpeechRecognizer, cancel: Boolean) {
        // Cancel only an unfinished session: Google's service applies a late cancel to the next
        // session if one starts right away. Some services also throw when unbinding.
        try {
            if (cancel) recognizer.cancel()
            recognizer.destroy()
        } catch (e: RuntimeException) {
            log.w(e) { "Recognizer release failed" }
        }
    }

    private fun recognizerIntent(language: Locale) =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }

    private class Listener(private val scope: ProducerScope<VoiceEvent>) : RecognitionListener {
        var finished = false
            private set
        private var lastPartial: String? = null

        override fun onReadyForSpeech(params: Bundle?) {
            scope.trySend(VoiceEvent.Ready)
        }

        override fun onRmsChanged(rmsdB: Float) {
            scope.trySend(VoiceEvent.Level(levelOf(rmsdB)))
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults.firstTranscript()
            if (text.isNullOrBlank()) return
            lastPartial = text
            scope.trySend(VoiceEvent.Partial(text))
        }

        override fun onResults(results: Bundle?) {
            // Google's service can end with an empty bundle (seen when input ends) after
            // already streaming the whole utterance as partials.
            val text = results.firstTranscript()?.takeIf { it.isNotBlank() } ?: lastPartial
            finish(if (text == null) VoiceEvent.Failed(VoiceError.NoMatch) else VoiceEvent.Final(text))
        }

        override fun onError(error: Int) {
            log.i { "Recognizer error $error" }
            finish(VoiceEvent.Failed(voiceErrorOf(error)))
        }

        private fun finish(event: VoiceEvent) {
            finished = true
            scope.trySend(event)
            scope.close()
        }

        override fun onBeginningOfSpeech() = Unit

        override fun onBufferReceived(buffer: ByteArray?) = Unit

        override fun onEndOfSpeech() = Unit

        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    companion object {
        const val PERMISSION = Manifest.permission.RECORD_AUDIO
        private val log = Logger.withTag("VoiceRecognizer")
    }
}

private fun Bundle?.firstTranscript(): String? =
    this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
