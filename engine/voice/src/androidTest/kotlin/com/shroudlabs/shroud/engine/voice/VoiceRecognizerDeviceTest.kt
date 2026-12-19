package com.shroudlabs.shroud.engine.voice

import android.content.Context
import android.media.AudioFormat
import android.os.Build
import android.os.ParcelFileDescriptor
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Feeds recorded speech (macOS `say`, voices Zuzana and Samantha, 16 kHz mono PCM) through
 * EXTRA_AUDIO_SOURCE, because an emulator has no one talking into it. Live microphone input
 * is checked by hand on a device.
 */
@RunWith(AndroidJUnit4::class)
class VoiceRecognizerDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = instrumentation.targetContext
    private val recognizer = VoiceRecognizer(context)

    @Test
    fun reportsMissingPermissionThenTranscribesCzechAndEnglish() = runBlocking<Unit> {
        // One method so the order holds: revoking later would kill this process.
        if (!recognizer.hasPermission()) {
            val events = recognizer.listen(Locale.US).toList()
            assertEquals(listOf<VoiceEvent>(VoiceEvent.Failed(VoiceError.MissingPermission)), events)
            Log.i(TAG, "missing permission reported")
        }
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, VoiceRecognizer.PERMISSION)
        assertTrue(recognizer.hasPermission())
        assumeTrue("No recognition service on this device", recognizer.isAvailable())

        val czech = transcribe("request_cs.wav", Locale.forLanguageTag("cs-CZ"))
        val english = transcribe("request_en.wav", Locale.US)

        assertTrue(czech.contains("tlačítko"), "Czech transcript: $czech")
        assertTrue(english.contains("button"), "English transcript: $english")
    }

    private suspend fun transcribe(asset: String, language: Locale): String {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        val pcm = pcmOf(asset) + ByteArray(SAMPLE_RATE * 2 * TRAILING_SILENCE_SECONDS)
        val (source, sink) = ParcelFileDescriptor.createPipe()
        val writer = thread {
            ParcelFileDescriptor.AutoCloseOutputStream(sink).use { it.write(pcm) }
        }
        val events = withTimeout(30_000) {
            recognizer.session(
                language,
                configure = {
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, SAMPLE_RATE)
                },
                create = { SpeechRecognizer.createSpeechRecognizer(context) },
            ).toList()
        }
        writer.join()
        source.close()
        Log.i(TAG, "$language events: ${events.filterNot { it is VoiceEvent.Level }}")
        assertTrue(events.any { it is VoiceEvent.Partial }, "no partial transcript for $language")
        return assertIs<VoiceEvent.Final>(events.last()).text.lowercase(language)
    }

    /** Returns the PCM payload of a WAV file (skips any extra chunks before `data`). */
    private fun pcmOf(asset: String): ByteArray {
        val bytes = context.assets.open(asset).use { it.readBytes() }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = buffer.getInt(offset + 4)
            if (id == "data") return bytes.copyOfRange(offset + 8, offset + 8 + size)
            offset += 8 + size + (size and 1)
        }
        error("$asset has no data chunk")
    }

    private companion object {
        const val TAG = "VoiceRecognizerTest"
        const val SAMPLE_RATE = 16_000
        const val TRAILING_SILENCE_SECONDS = 2
    }
}
