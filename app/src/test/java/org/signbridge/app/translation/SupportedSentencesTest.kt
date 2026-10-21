package org.signbridge.app.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.signbridge.app.content.ReviewStatus
import org.signbridge.app.entry
import org.signbridge.app.sampleEntries

class SupportedSentencesTest {

    private val entries = sampleEntries + listOf(
        entry("fixture.need", "انا بحاجه الى كتاب جديد"),
        entry("fixture.where", "اين المكتبه"),
    )

    @Test
    fun `rejected entries are never listed or suggested`() {
        assertTrue(SupportedSentences.all(entries).none { it.reviewStatus == ReviewStatus.REJECTED })
        assertTrue(SupportedSentences.suggest(entries, "مع السلامة").isEmpty())
    }

    @Test
    fun `blank search lists every supported sentence in catalog order`() {
        assertEquals(SupportedSentences.all(entries), SupportedSentences.search(entries, "  "))
    }

    @Test
    fun `search is normalized substring matching over phrases and aliases`() {
        assertEquals(listOf("fixture.where"), SupportedSentences.search(entries, "أين").map { it.id })
        assertEquals(listOf("fixture.need"), SupportedSentences.search(entries, "كتاب").map { it.id })
        // alias text is searchable too
        assertEquals(listOf("question.how_are_you"), SupportedSentences.search(entries, "كيفك").map { it.id })
        assertTrue(SupportedSentences.search(entries, "مطار").isEmpty())
    }

    @Test
    fun `suggestions share whole words and are ranked by shared words`() {
        // 3 shared words ("انا", "بحاجه", "الى") beat 1 shared word ("الى" in an alias).
        val ids = SupportedSentences.suggest(entries, "أنا بحاجة إلى طبيب").map { it.entry.id }
        assertEquals(listOf("fixture.need", "request.need_help"), ids)
    }

    @Test
    fun `no shared word means no suggestion`() {
        assertTrue(SupportedSentences.suggest(entries, "متى يبدأ الدرس").isEmpty())
        assertTrue(SupportedSentences.suggest(entries, "").isEmpty())
    }

    @Test
    fun `partial words and different letters are not treated as shared`() {
        // "مكتبات" is not the word "المكتبه".
        assertTrue(SupportedSentences.suggest(entries, "مكتبات").isEmpty())
    }

    @Test
    fun `ta marbuta or alef maqsura spelling is offered explicitly, first, and never matched`() {
        // Catalog spells it with ه (like research annotations); the user types ة.
        val input = "أين المكتبة"
        assertEquals(Coverage.NONE, PhraseMatcher(entries).match(input).coverage)
        val first = SupportedSentences.suggest(entries, input).first()
        assertEquals("fixture.where", first.entry.id)
        assertEquals(SuggestionKind.SPELLING_VARIANT, first.kind)
        assertEquals("اين المكتبه", first.entry.phraseAr) // offered with the catalog text unchanged

        val ali = SupportedSentences.suggest(listOf(entry("x.ali", "علي")), "على").single()
        assertEquals(SuggestionKind.SPELLING_VARIANT, ali.kind)
    }

    @Test
    fun `shared-word suggestions are labelled as such`() {
        val s = SupportedSentences.suggest(entries, "أنا بحاجة إلى طبيب")
        assertTrue(s.all { it.kind == SuggestionKind.SHARED_WORDS })
    }

    @Test
    fun `search finds catalog spellings from either spelling`() {
        assertEquals(listOf("fixture.where"), SupportedSentences.search(entries, "المكتبة").map { it.id })
    }

    @Test
    fun `already matched entries are excluded and the limit is applied`() {
        val ids = SupportedSentences.suggest(entries, "اين المكتبه", exclude = setOf("fixture.where")).map { it.entry.id }
        assertTrue("fixture.where" !in ids)
        val many = (1..10).map { entry("x.$it", "كلمة $it") }
        assertEquals(SupportedSentences.MAX_SUGGESTIONS, SupportedSentences.suggest(many, "كلمة").size)
    }
}
