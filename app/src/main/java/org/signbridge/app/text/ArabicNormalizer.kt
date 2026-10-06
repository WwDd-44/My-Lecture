package org.signbridge.app.text

/**
 * One word of input: [surface] is what the user wrote, [normalized] is the
 * comparison form produced by [ArabicNormalizer].
 */
data class Token(val surface: String, val normalized: String)

/**
 * Conservative normalization used only to compare user input with approved
 * phrases and aliases. It removes spelling variation that speech recognizers and
 * keyboards produce for the *same* words; it never maps one word to another.
 *
 * - removes tashkeel (harakat, tanween, shadda, sukun), Quranic marks and tatweel
 * - unifies alef forms (أ إ آ ٱ → ا), alef maqsura (ى → ي) and ta marbuta (ة → ه)
 * - converts Arabic-Indic and Persian digits to ASCII digits
 * - treats punctuation and symbols as word boundaries
 * - lower-cases Latin letters
 */
object ArabicNormalizer {

    fun normalize(text: String): String = tokenize(text).joinToString(" ") { it.normalized }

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
        'ى' -> 'ي' // ى → ي
        'ة' -> 'ه' // ة → ه
        in '٠'..'٩' -> '0' + (ch - '٠')
        in '۰'..'۹' -> '0' + (ch - '۰')
        else -> if (ch.isLetterOrDigit()) ch.lowercaseChar() else null
    }
}
