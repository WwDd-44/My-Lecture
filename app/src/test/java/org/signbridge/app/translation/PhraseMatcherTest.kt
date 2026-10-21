package org.signbridge.app.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.signbridge.app.entry
import org.signbridge.app.sampleEntries

class PhraseMatcherTest {

    private val matcher = PhraseMatcher(sampleEntries)

    @Test
    fun `exact approved phrase is a single-phrase match`() {
        val result = matcher.match("السلام عليكم")
        assertEquals(Coverage.SINGLE_PHRASE, result.coverage)
        assertEquals(listOf("greeting.salam"), result.matchedContentIds)
        assertTrue(result.unsupportedText.isEmpty())
        assertFalse((result.segments.single() as Segment.Matched).viaAlias)
    }

    @Test
    fun `diacritics, hamza variants and punctuation still match`() {
        val result = matcher.match("السَّلامُ عليكم!")
        assertEquals(Coverage.SINGLE_PHRASE, result.coverage)
        assertEquals(listOf("greeting.salam"), result.matchedContentIds)

        assertEquals(listOf("request.need_help"), matcher.match("احتاج مساعدة").matchedContentIds)
    }

    @Test
    fun `ta marbuta and ha are not interchangeable`() {
        // "مساعده" is a different spelling; it is no longer silently treated as "مساعدة".
        assertEquals(Coverage.NONE, matcher.match("احتاج مساعده").coverage)

        // Regression: global ة/ه substitution would merge these different words.
        val m = PhraseMatcher(
            listOf(
                entry("x.writing", "كتابة الرسالة"), // writing the letter
                entry("x.aunt", "عمة احمد"), // Ahmad's aunt (father's sister)
                entry("x.mercy", "رحمة"), // mercy
            ),
        )
        assertEquals(Coverage.NONE, m.match("كتابه الرسالة").coverage) // "his book, the letter"
        assertEquals(Coverage.NONE, m.match("عمه احمد").coverage) // "his uncle, Ahmad"
        assertEquals(Coverage.NONE, m.match("رحمه").coverage) // "he had mercy on him"
        assertEquals(listOf("x.writing"), m.match("كتابة الرسالة").matchedContentIds)
    }

    @Test
    fun `alef maqsura and ya are not interchangeable`() {
        val m = PhraseMatcher(listOf(entry("x.on", "على الطاولة"), entry("x.ali", "علي هنا")))
        assertEquals(Coverage.NONE, m.match("علي الطاولة").coverage)
        assertEquals(Coverage.NONE, m.match("على هنا").coverage)
        assertEquals(listOf("x.on"), m.match("على الطاولة").matchedContentIds)
    }

    @Test
    fun `explicit alias maps to the same content id`() {
        val result = matcher.match("كيفك")
        assertEquals(Coverage.SINGLE_PHRASE, result.coverage)
        val segment = result.segments.single() as Segment.Matched
        assertEquals("question.how_are_you", segment.contentId)
        assertTrue(segment.viaAlias)
        assertEquals("كيفك", segment.matchedForm)
    }

    @Test
    fun `longer alias wins over a shorter phrase it starts with`() {
        val result = matcher.match("شكرا لك")
        assertEquals(Coverage.SINGLE_PHRASE, result.coverage)
        assertEquals("شكرا لك", (result.segments.single() as Segment.Matched).matchedForm)

        val help = matcher.match("أحتاج إلى مساعدة")
        assertEquals(listOf("request.need_help"), help.matchedContentIds)
        assertTrue((help.segments.single() as Segment.Matched).viaAlias)
    }

    @Test
    fun `unsupported input is reported, not dropped`() {
        val result = matcher.match("أين المحطة")
        assertEquals(Coverage.NONE, result.coverage)
        assertTrue(result.matchedContentIds.isEmpty())
        assertEquals(listOf("أين المحطة"), result.unsupportedText)
    }

    @Test
    fun `a single word of a phrase is not matched on its own`() {
        // "السلام" is part of an approved phrase but is not itself approved.
        val result = matcher.match("السلام")
        assertEquals(Coverage.NONE, result.coverage)
        assertEquals(listOf("السلام"), result.unsupportedText)
    }

    @Test
    fun `phrase plus extra words is partial and keeps every word in order`() {
        val result = matcher.match("السلام عليكم يا أحمد")
        assertEquals(Coverage.PARTIAL, result.coverage)
        assertEquals(listOf("greeting.salam"), result.matchedContentIds)
        assertEquals(listOf("يا أحمد"), result.unsupportedText)
        assertEquals("السلام عليكم يا أحمد", result.segments.joinToString(" ") { it.text })
    }

    @Test
    fun `two approved phrases are reported separately, not as one sentence`() {
        val result = matcher.match("السلام عليكم كيف حالك")
        assertEquals(Coverage.MULTIPLE_PHRASES, result.coverage)
        assertEquals(listOf("greeting.salam", "question.how_are_you"), result.matchedContentIds)
    }

    @Test
    fun `rejected entries are never matched`() {
        val result = matcher.match("مع السلامة")
        assertEquals(Coverage.NONE, result.coverage)
        assertEquals(listOf("مع السلامة"), result.unsupportedText)
    }

    @Test
    fun `empty input`() {
        assertEquals(Coverage.EMPTY, matcher.match("   ").coverage)
        assertEquals(Coverage.EMPTY, matcher.match("؟").coverage)
    }

    @Test
    fun `surface text preserves what the user typed`() {
        val result = matcher.match("أَحتاجُ مساعدةً")
        assertEquals("أَحتاجُ مساعدةً", result.segments.single().text)
    }
}
