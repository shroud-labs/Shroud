package com.shroudlabs.shroud.engine.voice

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale
import kotlin.test.assertIs

/**
 * Manual check with a person speaking into the device microphone. Skipped unless run with
 * `-e live cs-CZ` (or any language tag); transcripts go to logcat tag `LiveMicrophone`.
 */
@RunWith(AndroidJUnit4::class)
class LiveMicrophoneTest {

    @Test
    fun transcribesLiveSpeech() = runBlocking<Unit> {
        val language = InstrumentationRegistry.getArguments().getString("live")
        assumeTrue("Pass -e live <language-tag> to run", language != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, VoiceRecognizer.PERMISSION)

        val events = withTimeout(30_000) {
            VoiceRecognizer(context).listen(Locale.forLanguageTag(language!!))
                .onEach { if (it !is VoiceEvent.Level) Log.i("LiveMicrophone", it.toString()) }
                .toList()
        }
        assertIs<VoiceEvent.Final>(events.last())
    }
}
