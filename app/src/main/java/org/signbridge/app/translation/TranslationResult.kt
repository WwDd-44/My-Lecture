package org.signbridge.app.translation

/** A run of the input, in order. Every input word ends up in exactly one segment. */
sealed interface Segment {
    /** The words the user actually wrote (diacritics and hamza forms preserved). */
    val text: String

    data class Matched(
        override val text: String,
        val contentId: String,
        /** The approved phrase or alias that matched. */
        val matchedForm: String,
        val viaAlias: Boolean,
    ) : Segment

    data class Unsupported(override val text: String) : Segment
}

enum class Coverage {
    /** No words in the input. */
    EMPTY,

    /** No approved phrase found. */
    NONE,

    /** The whole input is exactly one approved phrase or alias. */
    SINGLE_PHRASE,

    /** Several approved phrases and nothing else. Shown separately, never as a sentence translation. */
    MULTIPLE_PHRASES,

    /** Some approved phrases plus unsupported words. */
    PARTIAL,
}

/** Structured output of a [PhraseTranslator]. */
data class TranslationResult(
    val input: String,
    val segments: List<Segment>,
) {
    val matchedContentIds: List<String> = segments.filterIsInstance<Segment.Matched>().map { it.contentId }
    val unsupportedText: List<String> = segments.filterIsInstance<Segment.Unsupported>().map { it.text }

    val coverage: Coverage = when {
        segments.isEmpty() -> Coverage.EMPTY
        matchedContentIds.isEmpty() -> Coverage.NONE
        unsupportedText.isNotEmpty() -> Coverage.PARTIAL
        matchedContentIds.size == 1 -> Coverage.SINGLE_PHRASE
        else -> Coverage.MULTIPLE_PHRASES
    }
}

/** Replaceable text → sign-content step. A future model-based translator would implement this. */
fun interface PhraseTranslator {
    suspend fun translate(text: String): TranslationResult
}
