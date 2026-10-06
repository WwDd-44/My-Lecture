package org.signbridge.app.translation

import org.signbridge.app.content.ReviewStatus
import org.signbridge.app.content.SignEntry
import org.signbridge.app.text.ArabicNormalizer

/**
 * Finds approved complete phrases and explicitly defined aliases in the input.
 *
 * Matching is whole-word and greedy longest-first, so an alias with more words
 * wins over a shorter phrase it starts with. Words that are not part of an
 * approved phrase are kept as [Segment.Unsupported]; nothing is dropped, and a
 * single word is only matched when that word is itself an approved catalog phrase.
 */
class PhraseMatcher(entries: List<SignEntry>) {

    private class Pattern(
        val tokens: List<String>,
        val contentId: String,
        val form: String,
        val viaAlias: Boolean,
    )

    /** Patterns grouped by first token, longest first. */
    private val index: Map<String, List<Pattern>> = entries
        .asSequence()
        .filter { it.reviewStatus != ReviewStatus.REJECTED }
        .flatMap { entry ->
            sequenceOf(Pattern(tokensOf(entry.phraseAr), entry.id, entry.phraseAr, viaAlias = false)) +
                entry.aliases.asSequence().map { Pattern(tokensOf(it), entry.id, it, viaAlias = true) }
        }
        .filter { it.tokens.isNotEmpty() }
        .groupBy { it.tokens.first() }
        .mapValues { (_, patterns) -> patterns.sortedByDescending { it.tokens.size } }

    fun match(input: String): TranslationResult {
        val tokens = ArabicNormalizer.tokenize(input)
        val segments = mutableListOf<Segment>()
        val pending = mutableListOf<String>()

        fun flushUnsupported() {
            if (pending.isNotEmpty()) {
                segments += Segment.Unsupported(pending.joinToString(" "))
                pending.clear()
            }
        }

        var i = 0
        while (i < tokens.size) {
            val pattern = index[tokens[i].normalized]?.firstOrNull { p ->
                i + p.tokens.size <= tokens.size &&
                    p.tokens.indices.all { k -> tokens[i + k].normalized == p.tokens[k] }
            }
            if (pattern == null) {
                pending += tokens[i].surface
                i++
            } else {
                flushUnsupported()
                val surface = tokens.subList(i, i + pattern.tokens.size).joinToString(" ") { it.surface }
                segments += Segment.Matched(surface, pattern.contentId, pattern.form, pattern.viaAlias)
                i += pattern.tokens.size
            }
        }
        flushUnsupported()
        return TranslationResult(input, segments)
    }

    private fun tokensOf(text: String) = ArabicNormalizer.tokenize(text).map { it.normalized }
}
