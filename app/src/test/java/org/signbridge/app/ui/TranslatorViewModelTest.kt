package org.signbridge.app.ui

import androidx.media3.common.Player
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.signbridge.app.content.CatalogInfo
import org.signbridge.app.content.CatalogProvider
import org.signbridge.app.content.CatalogSnapshot
import org.signbridge.app.content.CatalogSourceKind
import org.signbridge.app.content.CatalogState
import org.signbridge.app.content.ReviewStatus
import org.signbridge.app.entry
import org.signbridge.app.syntheticSource
import org.signbridge.app.media.MediaPolicy
import org.signbridge.app.playback.PlaybackState
import org.signbridge.app.playback.SignPlayer
import org.signbridge.app.speech.SpeechError
import org.signbridge.app.speech.SpeechEvent
import org.signbridge.app.speech.SpeechRecognitionEngine
import org.signbridge.app.translation.PhraseMatcher
import org.signbridge.app.translation.SuggestionKind
import org.signbridge.app.translation.TranslationOutcome
import org.signbridge.app.translation.TranslationService
import org.signbridge.app.translation.Verdict

@OptIn(ExperimentalCoroutinesApi::class)
class TranslatorViewModelTest {

    private class FakeSpeech : SpeechRecognitionEngine {
        val sessions = mutableListOf<Channel<SpeechEvent>>()
        var active = 0
        var finishCalls = 0

        override fun isAvailable() = true
        override fun finishListening() {
            finishCalls++
        }

        override fun recognize(languageTag: String): Flow<SpeechEvent> = flow {
            val channel = Channel<SpeechEvent>(Channel.UNLIMITED)
            sessions += channel
            active++
            try {
                for (event in channel) {
                    emit(event)
                    if (event is SpeechEvent.Final || event is SpeechEvent.Failed) break
                }
            } finally {
                active--
            }
        }
    }

    private class FakePlayer : SignPlayer {
        val played = mutableListOf<String>()
        var releasedForBackground = false
        var released = false
        override val state: StateFlow<PlaybackState> = MutableStateFlow(PlaybackState())
        override val surfacePlayer: StateFlow<Player?> = MutableStateFlow(null)
        override val supportedSpeeds = listOf(0.5f, 0.75f, 1f)
        override fun play(uri: String) {
            played += uri
        }
        override fun togglePlayPause() = Unit
        override fun replay() = Unit
        override fun rewind() = Unit
        override fun setSpeed(speed: Float) = Unit
        override fun pause() = Unit
        override fun stop() = Unit
        override fun releaseForBackground() {
            releasedForBackground = true
        }
        override fun restoreAfterBackground() = Unit
        override fun release() {
            released = true
        }
    }

    private val previewText = "جملة تجريبية للاختبار"

    private val entries = listOf(
        entry("greeting.salam", "السلام عليكم"),
        entry(
            "fixture.preview",
            previewText,
            status = ReviewStatus.EDUCATIONAL_PREVIEW,
            source = syntheticSource(previewText),
        ),
    )

    private val catalog = object : CatalogProvider {
        override val state = MutableStateFlow<CatalogState>(
            CatalogState.Ready(
                CatalogSnapshot(CatalogInfo(CatalogSourceKind.BUNDLED_ASSETS, "content", 1, "sdl", ""), entries),
                warnings = emptyList(),
                rejectedDeviceCatalog = emptyList(),
            ),
        )
        override suspend fun ensureLoaded() = Unit
        override suspend fun reload() = Unit
    }

    private var gate: CompletableDeferred<Unit>? = null

    private val translation = TranslationService { text ->
        gate?.await()
        val byId = entries.associateBy { it.id }
        TranslationOutcome.build(PhraseMatcher(entries).match(text), byId::get) { e ->
            MediaPolicy.resolve(e, { true }, { "asset:///content/$it" })
        }
    }

    private lateinit var speech: FakeSpeech
    private lateinit var player: FakePlayer
    private lateinit var vm: TranslatorViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        speech = FakeSpeech()
        player = FakePlayer()
        vm = TranslatorViewModel(speech, translation, catalog, player)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `second start while listening does not open a second session`() = runTest {
        vm.startListening()
        vm.startListening()
        assertEquals(1, speech.sessions.size)
        assertEquals(1, speech.active)
    }

    @Test
    fun `final result fills the editable transcript without translating`() = runTest {
        vm.startListening()
        speech.sessions.last().send(SpeechEvent.ReadyForSpeech)
        assertTrue(vm.state.value.mic is MicState.Listening)
        speech.sessions.last().send(SpeechEvent.Final(listOf("السلام عليكم", "سلام عليكم")))

        val state = vm.state.value
        assertEquals(MicState.Idle, state.mic)
        assertEquals("السلام عليكم", state.transcript)
        assertEquals(listOf("السلام عليكم", "سلام عليكم"), state.alternatives)
        assertNull(state.outcome)
        assertEquals(0, speech.active)
    }

    @Test
    fun `pressing the mic while listening finishes instead of restarting`() = runTest {
        vm.startListening()
        vm.finishListening()
        assertEquals(1, speech.finishCalls)
        assertEquals(MicState.Processing, vm.state.value.mic)
        assertEquals(1, speech.sessions.size)
    }

    @Test
    fun `results from a cancelled session are ignored`() = runTest {
        vm.startListening()
        val old = speech.sessions.last()
        vm.cancelListening()
        assertEquals(0, speech.active)

        old.trySend(SpeechEvent.Final(listOf("نص قديم")))
        assertEquals("", vm.state.value.transcript)
        assertEquals(MicState.Idle, vm.state.value.mic)
    }

    @Test
    fun `recognition failure shows an error state`() = runTest {
        vm.startListening()
        speech.sessions.last().send(SpeechEvent.Failed(SpeechError.NO_MATCH))
        assertEquals(MicState.Error(MicProblem.NO_MATCH), vm.state.value.mic)
    }

    @Test
    fun `complete translation auto-plays its video`() = runTest {
        vm.onTranscriptChange("السلام عليكم")
        vm.translate()
        assertEquals(Verdict.COMPLETE, vm.state.value.outcome?.verdict)
        assertEquals(listOf("asset:///content/videos/greeting.salam.mp4"), player.played)
        assertEquals(0, vm.state.value.playingItem)
    }

    @Test
    fun `educational preview needs an explicit tap to play`() = runTest {
        vm.onTranscriptChange(previewText)
        vm.translate()
        assertEquals(Verdict.EDUCATIONAL_PREVIEW_ONLY, vm.state.value.outcome?.verdict)
        assertFalse(vm.state.value.outcome!!.isCompleteTranslation)
        assertTrue(player.played.isEmpty())
        assertNull(vm.state.value.playingItem)

        vm.playItem(0)
        assertEquals(listOf("asset:///content/videos/fixture.preview.mp4"), player.played)
        assertEquals(0, vm.state.value.playingItem)
    }

    @Test
    fun `partial translation does not auto-play`() = runTest {
        vm.onTranscriptChange("السلام عليكم يا صديقي")
        vm.translate()
        assertEquals(Verdict.PARTIAL, vm.state.value.outcome?.verdict)
        assertTrue(player.played.isEmpty())
    }

    @Test
    fun `translation result is discarded if the text changed meanwhile`() = runTest {
        gate = CompletableDeferred()
        vm.onTranscriptChange("السلام عليكم")
        vm.translate()
        assertTrue(vm.state.value.isTranslating)
        vm.onTranscriptChange("نص آخر")
        gate!!.complete(Unit)

        assertNull(vm.state.value.outcome)
        assertFalse(vm.state.value.isTranslating)
        assertTrue(player.played.isEmpty())
    }

    @Test
    fun `editing after translating marks the result stale`() = runTest {
        vm.onTranscriptChange("السلام عليكم")
        vm.translate()
        vm.onTranscriptChange("السلام عليكم ورحمة الله")
        assertTrue(vm.state.value.outcomeIsStale)
        vm.onTranscriptChange("السلام عليكم")
        assertFalse(vm.state.value.outcomeIsStale)
    }

    @Test
    fun `transcript cannot be edited while listening`() = runTest {
        vm.startListening()
        vm.onTranscriptChange("كتابة")
        assertEquals("", vm.state.value.transcript)
        assertFalse(vm.state.value.canTranslate)
    }

    @Test
    fun `going to background releases microphone and player`() = runTest {
        vm.startListening()
        vm.onAppBackgrounded()
        assertEquals(0, speech.active)
        assertEquals(MicState.Idle, vm.state.value.mic)
        assertTrue(player.releasedForBackground)
    }

    @Test
    fun `speech failure keeps typed text editable`() = runTest {
        vm.onTranscriptChange("نص مكتوب")
        vm.startListening()
        speech.sessions.last().send(SpeechEvent.Failed(SpeechError.NETWORK))
        assertEquals("نص مكتوب", vm.state.value.transcript)
        assertTrue(vm.state.value.canTranslate)
        vm.onTranscriptChange("نص مكتوب ومعدل")
        assertEquals("نص مكتوب ومعدل", vm.state.value.transcript)
    }

    @Test
    fun `recognized text replacing typed text can be undone`() = runTest {
        vm.onTranscriptChange("نص مكتوب")
        vm.startListening()
        speech.sessions.last().send(SpeechEvent.Final(listOf("السلام عليكم")))
        assertEquals("السلام عليكم", vm.state.value.transcript)
        assertEquals("نص مكتوب", vm.state.value.replacedText)
        vm.undoReplace()
        assertEquals("نص مكتوب", vm.state.value.transcript)
        assertNull(vm.state.value.replacedText)
    }

    @Test
    fun `unsupported sentence offers supported alternatives without playing`() = runTest {
        vm.onTranscriptChange("عليكم الدرس اليوم")
        vm.translate()
        assertEquals(Verdict.UNSUPPORTED, vm.state.value.outcome?.verdict)
        assertEquals(listOf("greeting.salam"), vm.state.value.suggestions.map { it.entry.id })
        assertTrue(player.played.isEmpty())
    }

    @Test
    fun `choosing an alternative fills the field visibly and never translates or plays`() = runTest {
        vm.onTranscriptChange("عليكم الدرس اليوم")
        vm.translate()
        val outcome = vm.state.value.outcome

        vm.useText("السلام عليكم")
        val state = vm.state.value
        assertEquals("السلام عليكم", state.transcript)
        assertEquals("عليكم الدرس اليوم", state.replacedText)
        assertTrue(state.outcomeIsStale)
        assertEquals(outcome, state.outcome)
        assertTrue(player.played.isEmpty())

        vm.undoReplace()
        assertEquals("عليكم الدرس اليوم", vm.state.value.transcript)
    }

    @Test
    fun `typing after a replacement drops the undo`() = runTest {
        vm.onTranscriptChange("أ")
        vm.useText("السلام عليكم")
        vm.onTranscriptChange("السلام عليكم ورحمة الله")
        assertNull(vm.state.value.replacedText)
    }

    @Test
    fun `memo text goes into an empty field without an undo notice`() = runTest {
        vm.useText("نص من مذكرة")
        assertEquals("نص من مذكرة", vm.state.value.transcript)
        assertNull(vm.state.value.replacedText)
        assertNull(vm.state.value.outcome)
    }

    @Test
    fun `spelling variant is suggested, not matched, and not played`() = runTest {
        // The preview fixture is spelled with ة; type it with ه instead.
        vm.onTranscriptChange(previewText.replace('ة', 'ه'))
        vm.translate()
        assertEquals(Verdict.UNSUPPORTED, vm.state.value.outcome?.verdict)
        val first = vm.state.value.suggestions.first()
        assertEquals("fixture.preview", first.entry.id)
        assertEquals(SuggestionKind.SPELLING_VARIANT, first.kind)
        assertTrue(player.played.isEmpty())

        vm.useText(first.entry.phraseAr)
        assertEquals(previewText, vm.state.value.transcript)
        assertTrue(player.played.isEmpty())
        vm.translate()
        assertEquals(Verdict.EDUCATIONAL_PREVIEW_ONLY, vm.state.value.outcome?.verdict)
        assertTrue(player.played.isEmpty()) // still needs an explicit tap
    }

    @Test
    fun `supported sentence has no suggestions`() = runTest {
        vm.onTranscriptChange(previewText)
        vm.translate()
        assertTrue(vm.state.value.suggestions.isEmpty())
    }

    @Test
    fun `leaving the screen stops listening`() = runTest {
        vm.startListening()
        vm.onLeaveScreen()
        assertEquals(0, speech.active)
        assertEquals(MicState.Idle, vm.state.value.mic)
    }

    @Test
    fun `denied permission shows the matching error`() = runTest {
        vm.onPermissionDenied(permanently = true)
        assertEquals(MicState.Error(MicProblem.PERMISSION_PERMANENTLY_DENIED), vm.state.value.mic)
        assertTrue(speech.sessions.isEmpty())
    }
}
