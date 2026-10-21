package org.signbridge.app.translation

import org.signbridge.app.content.ReviewStatus
import org.signbridge.app.content.SignEntry
import org.signbridge.app.text.ArabicNormalizer

enum class SuggestionKind {
    /**
     * The whole input equals the sentence (or an alias) except for ة/ه or ى/ي.
     * Those letters can distinguish different words, so this is never a match;
     * the user has to choose the sentence explicitly.
     */
    SPELLING_VARIANT,

    /** The sentence shares at least one whole word with the input. Not the same meaning. */
    SHARED_WORDS,
}

data class Suggestion(val entry: SignEntry, val kind: SuggestionKind)

/**
 * Browsing and suggesting catalog sentences, entirely local and rule-based.
 *
 * Suggestions are *alternatives the user may choose instead*. They are never
 * presented as having the same meaning, never count as a match, and choosing
 * one never plays it.
 */
object SupportedSentences {

    /** Every entry the matcher can match (everything except REJECTED), in catalog order. */
    fun all(entries: List<SignEntry>): List<SignEntry> = entries.filter { it.reviewStatus != ReviewStatus.REJECTED }

    /**
     * Entries whose phrase or an alias contains [query]. Browsing is lenient: the
     * comparison uses [ArabicNormalizer.variantKey], so "المدرسة" also finds
     * "المدرسه". A blank query returns every supported entry.
     */
    fun search(entries: List<SignEntry>, query: String): List<SignEntry> {
        val needle = ArabicNormalizer.variantKey(query)
        if (needle.isEmpty()) return all(entries)
        return all(entries).filter { entry ->
            forms(entry).any { ArabicNormalizer.variantKey(it).contains(needle) }
        }
    }

    /**
     * Up to [limit] suggestions: first sentences that differ from the whole input
     * only by ة/ه or ى/ي ([SuggestionKind.SPELLING_VARIANT]), then sentences sharing
     * whole words (compared the same lenient way), most shared words first, ties in
     * catalog order. Entries in [exclude] (already matched) are left out.
     * No stemming, synonyms or fuzzy matching beyond those two letter pairs.
     */
    fun suggest(
        entries: List<SignEntry>,
        input: String,
        exclude: Set<String> = emptySet(),
        limit: Int = MAX_SUGGESTIONS,
    ): List<Suggestion> {
        val inputKey = ArabicNormalizer.variantKey(input)
        if (inputKey.isEmpty()) return emptyList()
        val words = inputKey.split(' ').toSet()
        val candidates = all(entries).filter { it.id !in exclude }

        val variants = candidates.filter { entry -> forms(entry).any { ArabicNormalizer.variantKey(it) == inputKey } }
        val shared = (candidates - variants.toSet())
            .map { entry ->
                val entryWords = forms(entry).flatMap { ArabicNormalizer.variantKey(it).split(' ') }.toSet()
                entry to entryWords.count { it in words }
            }
            .filter { (_, count) -> count > 0 }
            .sortedByDescending { (_, count) -> count } // stable: ties keep catalog order

        return (
            variants.map { Suggestion(it, SuggestionKind.SPELLING_VARIANT) } +
                shared.map { (entry, _) -> Suggestion(entry, SuggestionKind.SHARED_WORDS) }
            ).take(limit)
    }

    private fun forms(entry: SignEntry) = listOf(entry.phraseAr) + entry.aliases

    const val MAX_SUGGESTIONS = 3
}
