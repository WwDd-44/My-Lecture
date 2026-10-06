package org.signbridge.app.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.signbridge.app.content.ReviewStatus
import org.signbridge.app.content.SignEntry
import org.signbridge.app.entry
import org.signbridge.app.media.MediaPolicy
import org.signbridge.app.media.MediaResolution

class TranslationOutcomeTest {

    private fun outcome(text: String, entries: List<SignEntry>, existingFiles: Set<String>): TranslationOutcome {
        val result = PhraseMatcher(entries).match(text)
        val byId = entries.associateBy { it.id }
        return TranslationOutcome.build(
            result = result,
            entryFor = byId::get,
            mediaFor = { e -> MediaPolicy.resolve(e, { it in existingFiles }, { "asset:///content/$it" }) },
        )
    }

    @Test
    fun `approved phrase with existing video is a complete translation`() {
        val entries = listOf(entry("greeting.salam", "السلام عليكم"))
        val o = outcome("السلام عليكم", entries, setOf("videos/greeting.salam.mp4"))
        assertEquals(Verdict.COMPLETE, o.verdict)
        assertTrue(o.isCompleteTranslation)
        assertEquals("asset:///content/videos/greeting.salam.mp4", o.items.single().media.playableUri)
    }

    @Test
    fun `approved phrase whose video file is missing is not a translation`() {
        val entries = listOf(entry("greeting.salam", "السلام عليكم"))
        val o = outcome("السلام عليكم", entries, existingFiles = emptySet())
        assertEquals(Verdict.PHRASE_WITHOUT_REVIEWED_SIGN, o.verdict)
        assertFalse(o.isCompleteTranslation)
        assertEquals(MediaResolution.FileMissing("videos/greeting.salam.mp4"), o.items.single().media)
        assertNull(o.items.single().media.playableUri)
    }

    @Test
    fun `phrase with no supplied video shows not-supplied state`() {
        val entries = listOf(
            entry("greeting.salam", "السلام عليكم", status = ReviewStatus.DEMO_PLACEHOLDER, mediaPath = null, isDemo = true),
        )
        val o = outcome("السلام عليكم", entries, emptySet())
        assertEquals(Verdict.PHRASE_WITHOUT_REVIEWED_SIGN, o.verdict)
        assertEquals(MediaResolution.NotSupplied, o.items.single().media)
    }

    @Test
    fun `unreviewed video is never playable even if the file exists`() {
        val entries = listOf(entry("greeting.salam", "السلام عليكم", status = ReviewStatus.PENDING_REVIEW))
        val o = outcome("السلام عليكم", entries, setOf("videos/greeting.salam.mp4"))
        assertEquals(Verdict.PHRASE_WITHOUT_REVIEWED_SIGN, o.verdict)
        assertEquals(MediaResolution.NotReviewed(ReviewStatus.PENDING_REVIEW), o.items.single().media)
        assertNull(o.items.single().media.playableUri)
    }

    @Test
    fun `demo entry can never resolve as an approved sign`() {
        val entries = listOf(entry("greeting.salam", "السلام عليكم", status = ReviewStatus.APPROVED, isDemo = true))
        val o = outcome("السلام عليكم", entries, setOf("videos/greeting.salam.mp4"))
        assertFalse(o.isCompleteTranslation)
    }

    @Test
    fun `playback test clip plays but is not a translation`() {
        val entries = listOf(
            entry("demo.playback_test", "اختبار تشغيل الفيديو", status = ReviewStatus.PLAYBACK_TEST, isDemo = true),
        )
        val o = outcome("اختبار تشغيل الفيديو", entries, setOf("videos/demo.playback_test.mp4"))
        assertEquals(Verdict.PLAYBACK_TEST_ONLY, o.verdict)
        assertFalse(o.isCompleteTranslation)
        assertTrue(o.items.single().media is MediaResolution.PlaybackTestOnly)
    }

    @Test
    fun `partial input is never complete even when the matched phrase has a video`() {
        val entries = listOf(entry("greeting.salam", "السلام عليكم"))
        val o = outcome("السلام عليكم يا صديقي", entries, setOf("videos/greeting.salam.mp4"))
        assertEquals(Verdict.PARTIAL, o.verdict)
        assertFalse(o.isCompleteTranslation)
        assertEquals(listOf("يا صديقي"), o.result.unsupportedText)
    }

    @Test
    fun `several phrases are not combined into a sentence translation`() {
        val entries = listOf(entry("greeting.salam", "السلام عليكم"), entry("question.how_are_you", "كيف حالك"))
        val files = setOf("videos/greeting.salam.mp4", "videos/question.how_are_you.mp4")
        val o = outcome("السلام عليكم كيف حالك", entries, files)
        assertEquals(Verdict.MULTIPLE_PHRASES, o.verdict)
        assertFalse(o.isCompleteTranslation)
        assertEquals(2, o.items.size)
    }

    @Test
    fun `unsupported input`() {
        val o = outcome("مرحبا بالجميع", listOf(entry("greeting.salam", "السلام عليكم")), emptySet())
        assertEquals(Verdict.UNSUPPORTED, o.verdict)
        assertTrue(o.items.isEmpty())
        assertEquals(listOf("مرحبا بالجميع"), o.result.unsupportedText)
    }

    @Test
    fun `matched id missing from the catalog becomes unsupported text`() {
        val result = PhraseMatcher(listOf(entry("greeting.salam", "السلام عليكم"))).match("السلام عليكم")
        val o = TranslationOutcome.build(result, entryFor = { null }, mediaFor = { MediaResolution.NotSupplied })
        assertEquals(Verdict.UNSUPPORTED, o.verdict)
        assertEquals(listOf("السلام عليكم"), o.result.unsupportedText)
    }
}
