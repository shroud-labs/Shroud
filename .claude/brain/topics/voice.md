# Voice (engine:voice)

Created by E6.

## API
- `VoiceRecognizer(context)` (Koin `voiceModule`, single). `listen(language: Locale = default): Flow<VoiceEvent>` is cold: one collection = one session, on `Dispatchers.Main.immediate` (SpeechRecognizer needs the main thread), buffer unlimited so partials/finals are never dropped.
- `VoiceEvent`: `Ready`, `Level(0..1)` (from `onRmsChanged`, -2..10 dB mapped), `Partial(text)`, `Final(text)`, `Failed(VoiceError)`. A session ends after exactly one `Final` or `Failed`.
- `VoiceError`: MissingPermission, Unavailable, NoSpeech, NoMatch, Network, Busy, LanguageUnsupported, Audio, Unknown (mapping in `voiceErrorOf`).
- `stop()` (@MainThread) = `stopListening()`: the session still delivers its final transcript. Cancelling the collection cancels without a result.
- `hasPermission()` checks `RECORD_AUDIO` fresh every time (never cached); `listen` checks it too and catches `SecurityException` from `startListening`.
- Manifest: `RECORD_AUDIO` + `<queries>` for `android.speech.RecognitionService` (without it `isRecognitionAvailable` is false on API 30+).

## Behaviour seen on Pixel_10_Pro API 37 emulator
- Default service is `com.google.android.tts/.GoogleTTSRecognitionService` (network). It handles cs-CZ and en-US with streaming partials.
- `createOnDeviceSpeechRecognizer` (Private Compute Services) rejects cs-CZ with `ERROR_LANGUAGE_NOT_SUPPORTED` (12). So `listen` uses the default recognizer; offline Czech is not available there.
- With audio from `EXTRA_AUDIO_SOURCE` the final `onResults` bundle is **empty** after the whole utterance arrived as partials. `Final` falls back to the last partial.
- Calling `cancel()` while releasing a finished session races: Google's service applies the late cancel to the next session (immediate `ERROR_NETWORK`, "User cancelled, closing S3 stream"). `cancel()` is only sent when the collector abandons an unfinished session; `destroy()` always.

## Tests
- JVM: `:engine:voice:testDebugUnitTest` (error mapping, level clamp).
- Device: `:engine:voice:connectedDebugAndroidTest`. `VoiceRecognizerDeviceTest` feeds `androidTest/assets/request_{cs,en}.wav` (macOS `say`, voices Zuzana/Samantha, `afconvert -d LEI16@16000 -c 1`) through `EXTRA_AUDIO_SOURCE` (API 33+). AGP installs the test APK with the permission granted, so the MissingPermission branch only runs when installed with `installDebugAndroidTest`, then `pm revoke com.shroudlabs.shroud.engine.voice.test android.permission.RECORD_AUDIO`, then `am instrument -w -e class com.shroudlabs.shroud.engine.voice.VoiceRecognizerDeviceTest com.shroudlabs.shroud.engine.voice.test/androidx.test.runner.AndroidJUnitRunner`.
- Live mic (manual): `LiveMicrophoneTest`, skipped unless `-e live cs-CZ` (or `en-US`). Install the test APK, run `am instrument -w -e live cs-CZ -e class com.shroudlabs.shroud.engine.voice.LiveMicrophoneTest com.shroudlabs.shroud.engine.voice.test/androidx.test.runner.AndroidJUnitRunner`, speak, read `adb logcat -s LiveMicrophone`. The emulator must run with audio (not `-no-audio`) and the host mic enabled in Extended controls → Microphone, or use a phone.

## For P2 (Studio)
- The permission request UI belongs to Studio: check grant → rationale if `shouldShowRequestPermissionRationale` → `RequestPermission` contract; after a denial with no rationale, offer `ACTION_APPLICATION_DETAILS_SETTINGS`. No retry loops.
- Language: pass the user's chosen language (settings, P4) or the device locale.
- Map `VoiceError` to string resources; offline → voice disabled state (ARCHITECTURE §5), not a raw `Network` error.
- Show the live transcript from `Partial`, let the user edit before sending (ARCHITECTURE §3).
