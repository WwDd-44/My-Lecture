package org.signbridge.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.signbridge.app.content.CatalogProvider
import org.signbridge.app.content.CatalogState
import org.signbridge.app.playback.SignPlayer
import org.signbridge.app.speech.ModeReason
import org.signbridge.app.speech.RecognitionMode
import org.signbridge.app.speech.SpeechError
import org.signbridge.app.speech.SpeechEvent
import org.signbridge.app.speech.SpeechLanguage
import org.signbridge.app.speech.SpeechRecognitionEngine
import org.signbridge.app.text.TextScript
import org.signbridge.app.text.TextScripts
import org.signbridge.app.translation.EnglishToArabicTranslator
import org.signbridge.app.translation.TextTranslationException
import org.signbridge.app.translation.TranslationOutcome
import org.signbridge.app.translation.Suggestion
import org.signbridge.app.translation.SupportedSentences
import org.signbridge.app.translation.TranslationService
import org.signbridge.app.translation.Verdict

enum class MicProblem {
    PERMISSION_DENIED,
    PERMISSION_PERMANENTLY_DENIED,
    NO_RECOGNIZER,
    NO_MATCH,
    SPEECH_TIMEOUT,
    NETWORK,
    AUDIO,
    BUSY,
    LANGUAGE_UNAVAILABLE,
    SERVER,
    UNKNOWN,
}

enum class ToArabicProblem {
    /** The English–Arabic model could not be downloaded (first use needs internet). */
    MODEL_DOWNLOAD,
    FAILED,
}

sealed interface MicState {
    data object Idle : MicState
    data object Starting : MicState
    data class Listening(val level: Float, val heardSpeech: Boolean) : MicState
    data object Processing : MicState
    data class Error(val problem: MicProblem) : MicState

    val isActive: Boolean get() = this is Starting || this is Listening || this is Processing
}

data class TranslatorUiState(
    val speechAvailable: Boolean = true,
    val mic: MicState = MicState.Idle,
    val recognitionMode: RecognitionMode? = null,
    val modeReason: ModeReason? = null,
    /** Language the next recording listens for. */
    val language: SpeechLanguage = SpeechLanguage.ARABIC,
    /** Whether [SpeechLanguage.AUTO] can be offered on this device. */
    val autoDetectSupported: Boolean = false,
    /** Language of the last recognition result (reported by the recognizer, else from its script); null if unclear. */
    val heardLanguage: SpeechLanguage? = null,
    val partialTranscript: String = "",
    val transcript: String = "",
    val alternatives: List<String> = emptyList(),
    val isTranslating: Boolean = false,
    val outcome: TranslationOutcome? = null,
    /** True when the transcript was edited after [outcome] was produced. */
    val outcomeIsStale: Boolean = false,
    /** Index into [TranslationOutcome.items] currently loaded in the player. */
    val playingItem: Int? = null,
    val catalog: CatalogState = CatalogState.Loading,
    /**
     * Supported sentences offered for an unsupported or partly supported input: spelling
     * variants (ة/ه, ى/ي) and sentences sharing words. Alternatives to choose from,
     * never counted as a match or claimed to mean the same thing.
     */
    val suggestions: List<Suggestion> = emptyList(),
    /** Text that was in the field before a recognition result, suggestion or memo replaced it (for undo). */
    val replacedText: String? = null,
    /** Whether English text can be machine-translated into Arabic on this build. */
    val toArabicAvailable: Boolean = false,
    val isTranslatingToArabic: Boolean = false,
    val toArabicProblem: ToArabicProblem? = null,
    /** English source of the machine-translated Arabic now in the field; null otherwise. */
    val machineTranslatedFrom: String? = null,
) {
    val canTranslate: Boolean
        get() = transcript.isNotBlank() && !mic.isActive && !isTranslating && catalog is CatalogState.Ready

    /** Offered whenever the field contains English (Latin) letters. */
    val canTranslateToArabic: Boolean
        get() = toArabicAvailable && !mic.isActive && !isTranslating && !isTranslatingToArabic &&
            TextScripts.of(transcript).let { it == TextScript.LATIN || it == TextScript.MIXED }
}

class TranslatorViewModel(
    private val speech: SpeechRecognitionEngine,
    private val translation: TranslationService,
    private val catalog: CatalogProvider,
    val player: SignPlayer,
    private val toArabic: EnglishToArabicTranslator? = null,
    initialLanguage: SpeechLanguage? = null,
    /** Called when the user picks a language, so it can be remembered. */
    private val onLanguageSelected: (SpeechLanguage) -> Unit = {},
    private val maxUtteranceMillis: Long = MAX_UTTERANCE_MILLIS,
) : ViewModel() {

    private val _state = MutableStateFlow(
        speech.supportsLanguageDetection().let { auto ->
            TranslatorUiState(
                speechAvailable = speech.isAvailable(),
                // Arabic unless the user chose otherwise: many recognizers (e.g. Google's online
                // service) ignore the detection request, so Auto is opt-in.
                language = initialLanguage?.takeIf { it != SpeechLanguage.AUTO || auto } ?: SpeechLanguage.ARABIC,
                autoDetectSupported = auto,
                toArabicAvailable = toArabic != null,
            )
        },
    )
    val state: StateFlow<TranslatorUiState> = _state.asStateFlow()

    private var listenJob: Job? = null
    private var translateJob: Job? = null
    private var toArabicJob: Job? = null

    /** Incremented for every new or abandoned session; events from older sessions are ignored. */
    private var sessionId = 0L

    /** Language tag reported by the recognizer during the current session, if any. */
    private var detectedTag: String? = null

    init {
        viewModelScope.launch { catalog.state.collect { c -> _state.update { it.copy(catalog = c) } } }
        viewModelScope.launch { catalog.ensureLoaded() }
    }

    // region Speech

    fun selectLanguage(language: SpeechLanguage) {
        val current = _state.value
        if (current.mic.isActive || language == current.language) return
        if (language == SpeechLanguage.AUTO && !current.autoDetectSupported) return
        _state.update { it.copy(language = language) }
        onLanguageSelected(language)
    }

    /** Call only once microphone permission is granted. */
    fun startListening() {
        if (listenJob?.isActive == true) return // never two recognition sessions at once
        if (!speech.isAvailable()) {
            _state.update { it.copy(speechAvailable = false, mic = MicState.Error(MicProblem.NO_RECOGNIZER)) }
            return
        }
        player.pause()
        val id = ++sessionId
        detectedTag = null
        val language = _state.value.language
        _state.update { it.copy(mic = MicState.Starting, partialTranscript = "", alternatives = emptyList()) }

        listenJob = viewModelScope.launch {
            val limit = launch {
                delay(maxUtteranceMillis)
                if (id == sessionId) speech.finishListening()
            }
            try {
                speech.recognize(language).collect { event ->
                    if (id == sessionId) onSpeechEvent(event)
                }
            } finally {
                limit.cancel()
                if (id == sessionId) {
                    _state.update { if (it.mic.isActive) it.copy(mic = MicState.Idle, partialTranscript = "") else it }
                }
            }
        }
    }

    /** Stop recording and keep what was said (mic button pressed while listening). */
    fun finishListening() {
        if (listenJob?.isActive != true) return
        speech.finishListening()
        _state.update { if (it.mic.isActive) it.copy(mic = MicState.Processing) else it }
    }

    /** Abandon the session: any late result is discarded. */
    fun cancelListening() {
        sessionId++
        listenJob?.cancel()
        listenJob = null
        _state.update { if (it.mic.isActive) it.copy(mic = MicState.Idle, partialTranscript = "") else it }
    }

    fun onPermissionDenied(permanently: Boolean) {
        val problem = if (permanently) MicProblem.PERMISSION_PERMANENTLY_DENIED else MicProblem.PERMISSION_DENIED
        _state.update { it.copy(mic = MicState.Error(problem)) }
    }

    fun dismissMicError() {
        _state.update { if (it.mic is MicState.Error) it.copy(mic = MicState.Idle) else it }
    }

    private fun onSpeechEvent(event: SpeechEvent) {
        when (event) {
            is SpeechEvent.SessionStarted -> _state.update {
                it.copy(mic = MicState.Starting, recognitionMode = event.mode, modeReason = event.reason)
            }
            SpeechEvent.ReadyForSpeech -> _state.update { it.copy(mic = MicState.Listening(0f, heardSpeech = false)) }
            SpeechEvent.SpeechBegan -> _state.update { it.copy(mic = MicState.Listening(0f, heardSpeech = true)) }
            is SpeechEvent.Level -> _state.update {
                val mic = it.mic
                if (mic is MicState.Listening) it.copy(mic = mic.copy(level = normalizeLevel(event.rmsDb))) else it
            }
            SpeechEvent.SpeechEnded -> _state.update { it.copy(mic = MicState.Processing) }
            is SpeechEvent.Partial -> _state.update { it.copy(partialTranscript = event.text) }
            is SpeechEvent.LanguageDetected -> detectedTag = event.languageTag
            is SpeechEvent.Final -> _state.update {
                val best = event.alternatives.first()
                it.copy(
                    mic = MicState.Idle,
                    partialTranscript = "",
                    transcript = best,
                    heardLanguage = heardLanguage(detectedTag, best),
                    machineTranslatedFrom = null,
                    alternatives = event.alternatives.distinct().take(MAX_ALTERNATIVES),
                    outcomeIsStale = it.outcome != null && best.trim() != it.outcome.result.input,
                    replacedText = it.transcript.takeIf { old -> old.isNotBlank() && old != best },
                )
            }
            // The transcript is left exactly as it was, so typed text stays usable.
            is SpeechEvent.Failed -> _state.update {
                it.copy(mic = MicState.Error(event.error.toProblem()), partialTranscript = "")
            }
        }
    }

    // endregion

    // region Transcript and translation

    fun onTranscriptChange(text: String) {
        if (_state.value.mic.isActive) return
        _state.update {
            it.copy(
                transcript = text,
                outcomeIsStale = it.outcome != null && text.trim() != it.outcome.result.input,
                // Once the user edits, undoing would discard their edit.
                replacedText = null,
                toArabicProblem = null,
                machineTranslatedFrom = it.machineTranslatedFrom.takeIf { text.isNotBlank() },
            )
        }
    }

    /**
     * Puts a chosen supported sentence, recognizer alternative or memo body into the
     * editable field. It never translates or plays anything; the replaced text can be
     * restored with [undoReplace].
     */
    fun useText(text: String) {
        val current = _state.value
        if (current.mic.isActive || text == current.transcript) return
        _state.update {
            it.copy(
                transcript = text,
                outcomeIsStale = it.outcome != null && text.trim() != it.outcome.result.input,
                replacedText = it.transcript.takeIf { old -> old.isNotBlank() },
                toArabicProblem = null,
                machineTranslatedFrom = null,
            )
        }
    }

    fun undoReplace() {
        val previous = _state.value.replacedText ?: return
        if (_state.value.mic.isActive) return
        _state.update {
            it.copy(
                transcript = previous,
                outcomeIsStale = it.outcome != null && previous.trim() != it.outcome.result.input,
                replacedText = null,
                machineTranslatedFrom = null,
            )
        }
    }

    /**
     * Machine-translates the English in the field into Arabic and puts the result in the
     * field (undoable), so it can then be matched to Arabic sign phrases. Nothing is
     * translated to signs or played until the user asks.
     */
    fun translateToArabic() {
        val translator = toArabic ?: return
        val current = _state.value
        if (!current.canTranslateToArabic) return
        val english = current.transcript.trim()
        _state.update { it.copy(isTranslatingToArabic = true, toArabicProblem = null) }

        toArabicJob = viewModelScope.launch {
            val arabic = try {
                translator.toArabic(english)
            } catch (e: TextTranslationException) {
                val problem = if (e.modelDownload) ToArabicProblem.MODEL_DOWNLOAD else ToArabicProblem.FAILED
                _state.update { it.copy(toArabicProblem = problem) }
                return@launch
            } finally {
                _state.update { it.copy(isTranslatingToArabic = false) }
            }
            // Ignore the result if the user changed the text or started recording meanwhile.
            val now = _state.value
            if (now.transcript.trim() != english || now.mic.isActive) return@launch
            if (arabic.isBlank()) {
                _state.update { it.copy(toArabicProblem = ToArabicProblem.FAILED) }
                return@launch
            }
            useText(arabic)
            _state.update { it.copy(machineTranslatedFrom = english) }
        }
    }

    fun clearTranscript() {
        onTranscriptChange("")
        _state.update { it.copy(alternatives = emptyList()) }
    }

    fun translate() {
        val current = _state.value
        if (!current.canTranslate) return
        val text = current.transcript.trim()
        translateJob?.cancel()
        player.stop()
        _state.update { it.copy(isTranslating = true, playingItem = null) }

        translateJob = viewModelScope.launch {
            val outcome = try {
                translation.translate(text)
            } finally {
                _state.update { it.copy(isTranslating = false) }
            }
            // Ignore the result if the user changed the text while it was computed.
            if (_state.value.transcript.trim() != text) return@launch
            val suggestions = if (outcome.verdict == Verdict.UNSUPPORTED || outcome.verdict == Verdict.PARTIAL) {
                SupportedSentences.suggest(
                    entries = catalog.currentSnapshot()?.entries.orEmpty(),
                    input = text,
                    exclude = outcome.items.map { it.contentId }.toSet(),
                )
            } else {
                emptyList()
            }
            _state.update {
                it.copy(outcome = outcome, outcomeIsStale = false, playingItem = null, suggestions = suggestions)
            }

            // Auto-play only when the whole input maps to one playable item. Partial and
            // multi-phrase results are never played as if they were a sentence translation,
            // and EDUCATIONAL_PREVIEW clips always need an explicit tap on "عرض".
            if (outcome.verdict == Verdict.COMPLETE || outcome.verdict == Verdict.PLAYBACK_TEST_ONLY) {
                playItem(0)
            }
        }
    }

    fun playItem(index: Int) {
        val item = _state.value.outcome?.items?.getOrNull(index) ?: return
        val uri = item.media.playableUri ?: return
        _state.update { it.copy(playingItem = index) }
        player.play(uri)
    }

    fun reloadCatalog() {
        viewModelScope.launch {
            catalog.reload()
            _state.update { it.copy(outcomeIsStale = it.outcome != null) }
        }
    }

    // endregion

    // region Lifecycle

    /** Another screen (memos) is shown: stop listening and pause the video. */
    fun onLeaveScreen() {
        cancelListening()
        player.pause()
    }

    /** Activity stopped: release the microphone and the video decoder. */
    fun onAppBackgrounded() {
        cancelListening()
        player.releaseForBackground()
    }

    fun onAppForegrounded() {
        player.restoreAfterBackground()
    }

    override fun onCleared() {
        sessionId++
        toArabicJob?.cancel()
        toArabic?.close()
        player.release()
    }

    // endregion

    companion object {
        const val MAX_UTTERANCE_MILLIS = 15_000L
        const val MAX_ALTERNATIVES = 4

        /** Maps SpeechRecognizer RMS dB (roughly -2..10) to 0..1 for the level meter. */
        fun normalizeLevel(rmsDb: Float): Float = ((rmsDb + 2f) / 12f).coerceIn(0f, 1f)

        /** The recognizer's report wins; otherwise the result's alphabet decides. Mixed text stays unknown. */
        fun heardLanguage(detectedTag: String?, text: String): SpeechLanguage? {
            val reported = detectedTag?.substringBefore('-')?.substringBefore('_')?.lowercase()
            return when {
                reported == "ar" -> SpeechLanguage.ARABIC
                reported == "en" -> SpeechLanguage.ENGLISH
                else -> when (TextScripts.of(text)) {
                    TextScript.ARABIC -> SpeechLanguage.ARABIC
                    TextScript.LATIN -> SpeechLanguage.ENGLISH
                    TextScript.MIXED, TextScript.NONE -> null
                }
            }
        }

        private fun SpeechError.toProblem(): MicProblem = when (this) {
            SpeechError.NO_MATCH -> MicProblem.NO_MATCH
            SpeechError.SPEECH_TIMEOUT -> MicProblem.SPEECH_TIMEOUT
            SpeechError.AUDIO -> MicProblem.AUDIO
            SpeechError.PERMISSION -> MicProblem.PERMISSION_DENIED
            SpeechError.NETWORK -> MicProblem.NETWORK
            SpeechError.BUSY -> MicProblem.BUSY
            SpeechError.LANGUAGE_UNSUPPORTED, SpeechError.LANGUAGE_UNAVAILABLE -> MicProblem.LANGUAGE_UNAVAILABLE
            SpeechError.SERVICE_UNAVAILABLE -> MicProblem.NO_RECOGNIZER
            SpeechError.SERVER -> MicProblem.SERVER
            SpeechError.CLIENT, SpeechError.UNKNOWN -> MicProblem.UNKNOWN
        }
    }
}
