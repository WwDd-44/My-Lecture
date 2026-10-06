package org.signbridge.app.text

import org.junit.Assert.assertEquals
import org.junit.Test

class ArabicNormalizerTest {

    @Test
    fun `removes tashkeel and tatweel`() {
        assertEquals("السلام عليكم", ArabicNormalizer.normalize("السَّلَامُ عَلَيْكُمْ"))
        assertEquals("شكرا", ArabicNormalizer.normalize("شكـــرًا"))
    }

    @Test
    fun `unifies alef, alef maqsura and ta marbuta`() {
        assertEquals("احتاج", ArabicNormalizer.normalize("أحتاج"))
        assertEquals("الي", ArabicNormalizer.normalize("إلى"))
        assertEquals("مساعده", ArabicNormalizer.normalize("مساعدة"))
        assertEquals("امن", ArabicNormalizer.normalize("آمن"))
    }

    @Test
    fun `punctuation separates words and whitespace collapses`() {
        assertEquals("كيف حالك", ArabicNormalizer.normalize("  كيف،   حالك؟! "))
    }

    @Test
    fun `arabic-indic digits become ascii`() {
        assertEquals("123", ArabicNormalizer.normalize("١٢٣"))
    }

    @Test
    fun `tokens keep the original surface form`() {
        val tokens = ArabicNormalizer.tokenize("أَحتاجُ مساعدة.")
        assertEquals(listOf("أَحتاجُ", "مساعدة"), tokens.map { it.surface })
        assertEquals(listOf("احتاج", "مساعده"), tokens.map { it.normalized })
    }

    @Test
    fun `empty and symbol-only input give no tokens`() {
        assertEquals(emptyList<Token>(), ArabicNormalizer.tokenize(""))
        assertEquals(emptyList<Token>(), ArabicNormalizer.tokenize(" ؟ ، ... "))
    }
}
