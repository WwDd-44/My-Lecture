package org.signbridge.app.speech

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * [SpeechRecognitionEngine] backed by [SpeechRecognizer].
 *
 * Mode selection:
 * - Android 13+: uses the on-device recognizer when it reports an installed Arabic model.
 * - Android 12: tries the on-device recognizer and falls back if it rejects the language.
 * - Otherwise: uses the system recognition service, which may use the network.
 *
 * Mode selection checks the language's primary tag (Arabic for [SpeechLanguage.AUTO]).
 * On Android 14+, AUTO also asks the recognizer to detect and switch between Arabic
 * and English; recognizers that don't implement this simply recognize Arabic.
 *
 * All SpeechRecognizer calls happen on the main thread, as the platform requires.
 */
class AndroidSpeechRecognitionEngine(context: Context) : SpeechRecognitionEngine {

    private val context = context.applicationContext

    /** Main-thread only. */
    private var activeRecognizer: SpeechRecognizer? = null

    override fun isAvailable(): Boolean =
        SpeechRecognizer.isRecognitionAvailable(context) || isOnDeviceAvailable()

    override fun finishListening() {
        activeRecognizer?.stopListening()
    }

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    override fun supportsLanguageDetection(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE

    override fun recognize(language: SpeechLanguage): Flow<SpeechEvent> = flow {
        if (!isAvailable()) {
            emit(SpeechEvent.Failed(SpeechError.SERVICE_UNAVAILABLE))
            return@flow
        }
        val (mode, reason) = chooseMode(language.primaryTag)
        if (mode == RecognitionMode.ON_DEVICE) {
            var fallBack = false
            session(RecognitionMode.ON_DEVICE, reason, language).collect { event ->
                if (event is SpeechEvent.Failed && event.error in LANGUAGE_ERRORS) fallBack = true else emit(event)
            }
            if (fallBack && SpeechRecognizer.isRecognitionAvailable(context)) {
                emitAll(session(RecognitionMode.SYSTEM_SERVICE, ModeReason.ON_DEVICE_FAILED, language))
            } else if (fallBack) {
                emit(SpeechEvent.Failed(SpeechError.LANGUAGE_UNAVAILABLE))
            }
        } else {
            emitAll(session(RecognitionMode.SYSTEM_SERVICE, reason, language))
        }
    }.flowOn(Dispatchers.Main.immediate)

    private suspend fun chooseMode(languageTag: String): Pair<RecognitionMode, ModeReason> {
        if (!isOnDeviceAvailable()) return RecognitionMode.SYSTEM_SERVICE to ModeReason.NO_ON_DEVICE_RECOGNIZER
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return RecognitionMode.ON_DEVICE to ModeReason.ON_DEVICE_UNVERIFIED
        }
        return when (checkOnDeviceLanguage(languageTag)) {
            LanguageSupport.INSTALLED -> RecognitionMode.ON_DEVICE to ModeReason.ON_DEVICE_LANGUAGE_INSTALLED
            LanguageSupport.NOT_INSTALLED -> RecognitionMode.SYSTEM_SERVICE to ModeReason.ON_DEVICE_LANGUAGE_NOT_INSTALLED
            LanguageSupport.UNSUPPORTED -> RecognitionMode.SYSTEM_SERVICE to ModeReason.ON_DEVICE_LANGUAGE_UNSUPPORTED
            LanguageSupport.UNKNOWN -> RecognitionMode.ON_DEVICE to ModeReason.ON_DEVICE_UNVERIFIED
        }
    }

    private enum class LanguageSupport { INSTALLED, NOT_INSTALLED, UNSUPPORTED, UNKNOWN }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun checkOnDeviceLanguage(languageTag: String): LanguageSupport {
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        try {
            return withTimeoutOrNull(SUPPORT_CHECK_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    recognizer.checkRecognitionSupport(
                        buildIntent(languageTag, RecognitionMode.ON_DEVICE, detectLanguage = false),
                        ContextCompat.getMainExecutor(context),
                        object : RecognitionSupportCallback {
                            override fun onSupportResult(support: RecognitionSupport) {
                                val result = when {
                                    support.installedOnDeviceLanguages.any { sameLanguage(it, languageTag) } ->
                                        LanguageSupport.INSTALLED
                                    (support.supportedOnDeviceLanguages + support.pendingOnDeviceLanguages)
                                        .any { sameLanguage(it, languageTag) } -> LanguageSupport.NOT_INSTALLED
                                    else -> LanguageSupport.UNSUPPORTED
                                }
                                if (cont.isActive) cont.resume(result)
                            }

                            override fun onError(error: Int) {
                                if (cont.isActive) cont.resume(LanguageSupport.UNKNOWN)
                            }
                        },
                    )
                }
            } ?: LanguageSupport.UNKNOWN
        } finally {
            recognizer.destroy()
        }
    }

    private fun session(mode: RecognitionMode, reason: ModeReason, language: SpeechLanguage): Flow<SpeechEvent> =
        callbackFlow {
            val recognizer = if (mode == RecognitionMode.ON_DEVICE && isOnDeviceAvailable()) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            activeRecognizer = recognizer

            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    trySend(SpeechEvent.ReadyForSpeech)
                }

                override fun onBeginningOfSpeech() {
                    trySend(SpeechEvent.SpeechBegan)
                }

                override fun onRmsChanged(rmsdB: Float) {
                    trySend(SpeechEvent.Level(rmsdB))
                }

                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    trySend(SpeechEvent.SpeechEnded)
                }

                override fun onError(error: Int) {
                    trySend(SpeechEvent.Failed(mapError(error)))
                    close()
                }

                override fun onResults(results: Bundle?) {
                    val texts = results.texts()
                    trySend(if (texts.isEmpty()) SpeechEvent.Failed(SpeechError.NO_MATCH) else SpeechEvent.Final(texts))
                    close()
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    partialResults.texts().firstOrNull()?.let { trySend(SpeechEvent.Partial(it)) }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit

                // Android 14+, only when language detection was requested.
                override fun onLanguageDetection(results: Bundle) {
                    results.getString(DETECTED_LANGUAGE)
                        ?.takeIf { it.isNotBlank() }
                        ?.let { trySend(SpeechEvent.LanguageDetected(it)) }
                }
            })

            trySend(SpeechEvent.SessionStarted(mode, reason))
            val detect = language == SpeechLanguage.AUTO && supportsLanguageDetection()
            recognizer.startListening(buildIntent(language.primaryTag, mode, detect))

            // Runs on completion and on cancellation (e.g. app backgrounded): frees the microphone.
            // Callbacks arriving after this point go to a closed channel and are ignored.
            awaitClose {
                recognizer.cancel()
                recognizer.destroy()
                if (activeRecognizer === recognizer) activeRecognizer = null
            }
        }.buffer(Channel.UNLIMITED)

    private fun buildIntent(languageTag: String, mode: RecognitionMode, detectLanguage: Boolean) =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, MAX_ALTERNATIVES)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            if (mode == RecognitionMode.ON_DEVICE) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            if (detectLanguage && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val allowed = ArrayList(SpeechLanguage.DETECTION_TAGS)
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
                putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, allowed)
                putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_SWITCH, RecognizerIntent.LANGUAGE_SWITCH_BALANCED)
                putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_SWITCH_ALLOWED_LANGUAGES, allowed)
            }
        }

    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
    private fun isOnDeviceAvailable(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    private companion object {
        const val MAX_ALTERNATIVES = 5
        const val SUPPORT_CHECK_TIMEOUT_MS = 2_000L

        // SpeechRecognizer error codes; literals avoid API-level lint noise for codes added in API 31.
        const val ERROR_NETWORK_TIMEOUT = 1
        const val ERROR_NETWORK = 2
        const val ERROR_AUDIO = 3
        const val ERROR_SERVER = 4
        const val ERROR_CLIENT = 5
        const val ERROR_SPEECH_TIMEOUT = 6
        const val ERROR_NO_MATCH = 7
        const val ERROR_RECOGNIZER_BUSY = 8
        const val ERROR_INSUFFICIENT_PERMISSIONS = 9
        const val ERROR_TOO_MANY_REQUESTS = 10
        const val ERROR_SERVER_DISCONNECTED = 11
        const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        const val ERROR_LANGUAGE_UNAVAILABLE = 13

        // SpeechRecognizer.DETECTED_LANGUAGE (API 34); only read in a callback that API 34+ invokes.
        const val DETECTED_LANGUAGE = "detected_language"

        val LANGUAGE_ERRORS = setOf(SpeechError.LANGUAGE_UNSUPPORTED, SpeechError.LANGUAGE_UNAVAILABLE)

        fun mapError(code: Int): SpeechError = when (code) {
            ERROR_NETWORK_TIMEOUT, ERROR_NETWORK, ERROR_SERVER_DISCONNECTED -> SpeechError.NETWORK
            ERROR_AUDIO -> SpeechError.AUDIO
            ERROR_SERVER, ERROR_TOO_MANY_REQUESTS -> SpeechError.SERVER
            ERROR_CLIENT -> SpeechError.CLIENT
            ERROR_SPEECH_TIMEOUT -> SpeechError.SPEECH_TIMEOUT
            ERROR_NO_MATCH -> SpeechError.NO_MATCH
            ERROR_RECOGNIZER_BUSY -> SpeechError.BUSY
            ERROR_INSUFFICIENT_PERMISSIONS -> SpeechError.PERMISSION
            ERROR_LANGUAGE_NOT_SUPPORTED -> SpeechError.LANGUAGE_UNSUPPORTED
            ERROR_LANGUAGE_UNAVAILABLE -> SpeechError.LANGUAGE_UNAVAILABLE
            else -> SpeechError.UNKNOWN
        }

        fun Bundle?.texts(): List<String> =
            this?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                .orEmpty()
                .map { it.trim() }
                .filter { it.isNotEmpty() }

        fun sameLanguage(candidate: String, languageTag: String): Boolean =
            candidate.substringBefore('-').substringBefore('_')
                .equals(languageTag.substringBefore('-'), ignoreCase = true)
    }
}
