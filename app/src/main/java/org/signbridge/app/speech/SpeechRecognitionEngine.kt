package org.signbridge.app.speech

import kotlinx.coroutines.flow.Flow

/** What the recognizer listens for. Only Arabic has sign content; English is transcription only. */
enum class SpeechLanguage(val primaryTag: String) {
    /** Arabic or English, chosen by the recognizer. Needs [SpeechRecognitionEngine.supportsLanguageDetection]. */
    AUTO("ar-SA"),
    ARABIC("ar-SA"),
    ENGLISH("en-US"),
    ;

    companion object {
        /** Languages offered to automatic detection, primary first. */
        val DETECTION_TAGS = listOf(ARABIC.primaryTag, ENGLISH.primaryTag)
    }
}

enum class RecognitionMode {
    /** Audio is processed by an on-device model. */
    ON_DEVICE,

    /** The system recognition service is used; depending on the device it may send audio over the network. */
    SYSTEM_SERVICE,
}

/** Why a [RecognitionMode] was chosen, so the UI can explain it honestly. */
enum class ModeReason {
    ON_DEVICE_LANGUAGE_INSTALLED,
    /** On-device recognizer exists but its Arabic support could not be checked (Android 12). */
    ON_DEVICE_UNVERIFIED,
    NO_ON_DEVICE_RECOGNIZER,
    ON_DEVICE_LANGUAGE_NOT_INSTALLED,
    ON_DEVICE_LANGUAGE_UNSUPPORTED,
    ON_DEVICE_FAILED,
}

enum class SpeechError {
    NO_MATCH,
    SPEECH_TIMEOUT,
    AUDIO,
    PERMISSION,
    NETWORK,
    BUSY,
    LANGUAGE_UNSUPPORTED,
    LANGUAGE_UNAVAILABLE,
    SERVICE_UNAVAILABLE,
    SERVER,
    CLIENT,
    UNKNOWN,
}

sealed interface SpeechEvent {
    data class SessionStarted(val mode: RecognitionMode, val reason: ModeReason) : SpeechEvent
    data object ReadyForSpeech : SpeechEvent
    data object SpeechBegan : SpeechEvent
    data class Level(val rmsDb: Float) : SpeechEvent
    data object SpeechEnded : SpeechEvent
    data class Partial(val text: String) : SpeechEvent

    /** The recognizer reported the spoken language (automatic detection, Android 14+). BCP 47 tag. */
    data class LanguageDetected(val languageTag: String) : SpeechEvent

    /** Terminal: best hypothesis first. */
    data class Final(val alternatives: List<String>) : SpeechEvent

    /** Terminal. */
    data class Failed(val error: SpeechError) : SpeechEvent
}

/**
 * Replaceable speech-to-text engine (Android SpeechRecognizer today; e.g. an
 * embedded model later).
 */
interface SpeechRecognitionEngine {
    fun isAvailable(): Boolean

    /**
     * True when the platform can ask the recognizer to detect and switch between
     * languages ([SpeechLanguage.AUTO]). The recognizer itself may still ignore it.
     */
    fun supportsLanguageDetection(): Boolean

    /**
     * Records one short utterance. Collecting starts the microphone; the flow
     * completes after a terminal event. Cancelling the collector stops
     * recognition and releases the microphone. Only one session may be active.
     */
    fun recognize(language: SpeechLanguage): Flow<SpeechEvent>

    /** Stops recording and asks the active session to deliver its final result. */
    fun finishListening()
}
