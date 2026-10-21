package org.signbridge.app.translation

import org.signbridge.app.content.ReviewStatus
import org.signbridge.app.content.SignEntry
import org.signbridge.app.media.MediaResolution

/** Overall answer shown to the user. Only [COMPLETE] is presented as a translation. */
enum class Verdict {
    EMPTY,
    UNSUPPORTED,

    /** Whole input is one approved phrase and its reviewed sign video is available. */
    COMPLETE,

    /** Whole input is one approved phrase, but no reviewed sign video is available. */
    PHRASE_WITHOUT_REVIEWED_SIGN,

    /** Whole input matched the playback-test record. Video plays but is not sign language. */
    PLAYBACK_TEST_ONLY,

    /** Whole input matched a research-dataset clip. Viewable on request, labelled, never a translation. */
    EDUCATIONAL_PREVIEW_ONLY,

    /** Several approved phrases; shown one by one, not as a sentence translation. */
    MULTIPLE_PHRASES,

    /** Some phrases matched, other words are unsupported. */
    PARTIAL,
}

data class OutcomeItem(
    val contentId: String,
    val spokenText: String,
    val phraseAr: String,
    val viaAlias: Boolean,
    val reviewStatus: ReviewStatus,
    val isDemo: Boolean,
    val media: MediaResolution,
)

data class TranslationOutcome(
    val result: TranslationResult,
    /** One item per matched segment, in input order. */
    val items: List<OutcomeItem>,
) {
    val verdict: Verdict = when (result.coverage) {
        Coverage.EMPTY -> Verdict.EMPTY
        Coverage.NONE -> Verdict.UNSUPPORTED
        Coverage.PARTIAL -> Verdict.PARTIAL
        Coverage.MULTIPLE_PHRASES -> Verdict.MULTIPLE_PHRASES
        Coverage.SINGLE_PHRASE -> when (items.single().media) {
            is MediaResolution.Ready -> Verdict.COMPLETE
            is MediaResolution.PlaybackTestOnly -> Verdict.PLAYBACK_TEST_ONLY
            is MediaResolution.EducationalPreview -> Verdict.EDUCATIONAL_PREVIEW_ONLY
            else -> Verdict.PHRASE_WITHOUT_REVIEWED_SIGN
        }
    }

    val isCompleteTranslation: Boolean get() = verdict == Verdict.COMPLETE

    companion object {
        /**
         * Joins the matcher output with catalog entries and resolved media.
         * A matched ID missing from the catalog (e.g. catalog reloaded meanwhile)
         * is turned back into unsupported text rather than silently dropped.
         */
        fun build(
            result: TranslationResult,
            entryFor: (String) -> SignEntry?,
            mediaFor: (SignEntry) -> MediaResolution,
        ): TranslationOutcome {
            val segments = result.segments.map { segment ->
                if (segment is Segment.Matched && entryFor(segment.contentId) == null) {
                    Segment.Unsupported(segment.text)
                } else {
                    segment
                }
            }
            val checked = TranslationResult(result.input, segments)
            val items = checked.segments.filterIsInstance<Segment.Matched>().map { segment ->
                val entry = requireNotNull(entryFor(segment.contentId))
                OutcomeItem(
                    contentId = entry.id,
                    spokenText = segment.text,
                    phraseAr = entry.phraseAr,
                    viaAlias = segment.viaAlias,
                    reviewStatus = entry.reviewStatus,
                    isDemo = entry.isDemo,
                    media = mediaFor(entry),
                )
            }
            return TranslationOutcome(checked, items)
        }
    }
}
