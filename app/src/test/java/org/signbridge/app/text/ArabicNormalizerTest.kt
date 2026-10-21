package org.signbridge.app.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ArabicNormalizerTest {

    @Test
    fun `removes tashkeel and tatweel`() {
        assertEquals("السلام عليكم", ArabicNormalizer.normalize("السَّلَامُ عَلَيْكُمْ"))
        assertEquals("شكرا", ArabicNormalizer.normalize("شكـــرًا"))
    }

    @Test
    fun `unifies hamza and madda alef forms only`() {
        assertEquals("احتاج", ArabicNormalizer.normalize("أحتاج")) // U+0623
        assertEquals("الى", ArabicNormalizer.normalize("إلى")) // U+0625, ى kept
        assertEquals("امن", ArabicNormalizer.normalize("آمن")) // U+0622
        assertEquals("الله", ArabicNormalizer.normalize("ٱلله")) // U+0671
        assertEquals("مساعدة", ArabicNormalizer.normalize("مساعدة")) // ة kept
    }

    @Test
    fun `documented hamza ambiguity - these different words do become equal`() {
        // Known, accepted cost of the alef rule (see ArabicNormalizer KDoc).
        assertEquals(ArabicNormalizer.normalize("إن"), ArabicNormalizer.normalize("أن"))
        assertEquals(ArabicNormalizer.normalize("أكل"), ArabicNormalizer.normalize("آكل"))
        assertEquals(ArabicNormalizer.normalize("إمام"), ArabicNormalizer.normalize("أمام"))
    }

    @Test
    fun `regression - ta marbuta and ha stay distinct`() {
        // Each pair is two different words that a global ة/ه substitution would merge.
        val pairs = listOf(
            "كتابة" to "كتابه", // writing / his book
            "عمة" to "عمه", // aunt / his uncle
            "رحمة" to "رحمه", // mercy / he had mercy on him
            "جنة" to "جنه", // paradise / his jinn
            "مدة" to "مده", // duration / extend it
        )
        for ((a, b) in pairs) assertNotEquals("$a / $b", ArabicNormalizer.normalize(a), ArabicNormalizer.normalize(b))
    }

    @Test
    fun `variant key is looser and only for suggestions`() {
        assertEquals(ArabicNormalizer.variantKey("في المدرسة"), ArabicNormalizer.variantKey("في المدرسه"))
        assertEquals(ArabicNormalizer.variantKey("على"), ArabicNormalizer.variantKey("علي"))
        assertNotEquals(ArabicNormalizer.normalize("في المدرسة"), ArabicNormalizer.normalize("في المدرسه"))
    }

    @Test
    fun `keeps distinct letters distinct`() {
        // alef maqsura and ya are different letters (على / علي)
        assertNotEquals(ArabicNormalizer.normalize("على"), ArabicNormalizer.normalize("علي"))
        // no other letter pairs are merged
        assertNotEquals(ArabicNormalizer.normalize("سلام"), ArabicNormalizer.normalize("صلاه"))
        assertNotEquals(ArabicNormalizer.normalize("ذهب"), ArabicNormalizer.normalize("زهب"))
        assertNotEquals(ArabicNormalizer.normalize("ؤ"), ArabicNormalizer.normalize("و"))
        assertNotEquals(ArabicNormalizer.normalize("ئ"), ArabicNormalizer.normalize("ي"))
    }

    @Test
    fun `hamza-less spelling matches recognizer spelling, ha for ta marbuta does not`() {
        // Synthetic sentences written without hamza, as research annotations often are.
        assertEquals(ArabicNormalizer.normalize("انا ذاهب الى البيت"), ArabicNormalizer.normalize("أنا ذاهب إلى البيت."))
        // Written with ه for ة: no longer equal for matching (offered as a suggestion instead).
        assertNotEquals(ArabicNormalizer.normalize("اين الحديقه"), ArabicNormalizer.normalize("أين الحديقة؟"))
    }

    @Test
    fun `normalization never changes the stored surface text`() {
        val text = "مع السلامة"
        assertEquals(listOf("مع", "السلامة"), ArabicNormalizer.tokenize(text).map { it.surface })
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
        assertEquals(listOf("احتاج", "مساعدة"), tokens.map { it.normalized })
    }

    @Test
    fun `empty and symbol-only input give no tokens`() {
        assertEquals(emptyList<Token>(), ArabicNormalizer.tokenize(""))
        assertEquals(emptyList<Token>(), ArabicNormalizer.tokenize(" ؟ ، ... "))
    }
}
