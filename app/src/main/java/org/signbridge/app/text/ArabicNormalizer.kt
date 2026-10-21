package org.signbridge.app.text

/**
 * One word of input: [surface] is what the user wrote, [normalized] is the
 * comparison form produced by [ArabicNormalizer].
 */
data class Token(val surface: String, val normalized: String)

/**
 * Conservative normalization used to compare user input with catalog phrases and
 * aliases. It removes marks that keyboards and recognizers add or drop for the
 * *same* word; apart from the hamza/madda alef forms below, it never maps one
 * letter to another.
 *
 * - removes tashkeel (harakat, tanween, shadda, sukun), Quranic marks and tatweel
 * - unifies hamza/madda alef forms: أ U+0623, إ U+0625, آ U+0622 and ٱ U+0671
 *   all become ا U+0627, in any position. Keyboards, recognizers and datasets
 *   often omit the hamza ("انا" / "أنا"). Known ambiguity: words that differ
 *   only in this seat become equal, e.g. the particles إن / أن, "أكل" (ate) /
 *   "آكل" (I eat), "إمام" (imam) / "أمام" (in front of). Catalog entries are
 *   whole sentences, so a single merged word cannot by itself match a different
 *   sentence, but the merge is real and covered by tests.
 * - converts Arabic-Indic and Persian digits to ASCII digits
 * - treats punctuation and symbols as word boundaries
 * - lower-cases Latin letters
 *
 * Deliberately NOT done for matching: ة → ه ("كتابة" writing ≠ "كتابه" his book)
 * and ى → ي ("على" ≠ "علي"). Those spelling variants are only used by
 * [variantKey] to *offer* a sentence the user must choose explicitly.
 */
object ArabicNormalizer {

    fun normalize(text: String): String = tokenize(text).joinToString(" ") { it.normalized }

    /**
     * Looser key for suggestions only, never for matching: [normalize] plus
     * ة → ه and ى → ي. Two texts with the same key may be different words, so a
     * sentence found this way is offered as a choice and never treated as a match.
     */
    fun variantKey(text: String): String = normalize(text).replace('ة', 'ه').replace('ى', 'ي')

    fun tokenize(text: String): List<Token> {
        val tokens = mutableListOf<Token>()
        val surface = StringBuilder()
        val normalized = StringBuilder()

        fun flush() {
            if (normalized.isNotEmpty()) {
                tokens += Token(surface.toString(), normalized.toString())
            }
            surface.clear()
            normalized.clear()
        }

        for (ch in text) {
            if (isIgnoredMark(ch)) {
                // Keep the mark in the surface form so the user's text is shown unchanged.
                if (surface.isNotEmpty()) surface.append(ch)
                continue
            }
            val mapped = mapChar(ch)
            if (mapped == null) {
                flush()
            } else {
                surface.append(ch)
                normalized.append(mapped)
            }
        }
        flush()
        return tokens
    }

    private fun isIgnoredMark(ch: Char): Boolean =
        ch in 'ؐ'..'ؚ' ||
            ch in 'ً'..'ٟ' ||
            ch == 'ٰ' ||
            ch in 'ۖ'..'ۭ' ||
            ch == 'ـ' ||
            ch in '‌'..'‏'

    private fun mapChar(ch: Char): Char? = when (ch) {
        'أ', 'إ', 'آ', 'ٱ' -> 'ا' // أ إ آ ٱ → ا
        in '٠'..'٩' -> '0' + (ch - '٠')
        in '۰'..'۹' -> '0' + (ch - '۰')
        else -> if (ch.isLetterOrDigit()) ch.lowercaseChar() else null
    }
}
