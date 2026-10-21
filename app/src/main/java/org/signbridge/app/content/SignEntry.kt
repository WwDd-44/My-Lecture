package org.signbridge.app.content

/**
 * Review state of a catalog entry's sign video.
 *
 * Only [APPROVED] media can produce a completed translation. Everything else is
 * shown honestly as "not available" (or, for [PLAYBACK_TEST], as a labelled
 * technical demonstration that is not sign language).
 */
enum class ReviewStatus {
    /** Video reviewed and approved by fluent Deaf signers; see reviewedBy / reviewedOn. */
    APPROVED,

    /** Video supplied but not yet reviewed. Never played as a translation. */
    PENDING_REVIEW,

    /** Demo phrase record with no valid sign content. */
    DEMO_PLACEHOLDER,

    /** Neutral clip used only to verify the video player works. Not sign language. */
    PLAYBACK_TEST,

    /**
     * Clip from a research dataset (see [SignEntry.source]), shown only as a clearly
     * labelled educational preview. Dataset provenance is not an independent review,
     * so this never counts as a completed translation and is never auto-played.
     */
    EDUCATIONAL_PREVIEW,

    /** Withdrawn after review. Excluded from matching. */
    REJECTED,
}

/** One approved Arabic phrase and the sign content linked to it. */
data class SignEntry(
    /** Stable content ID, e.g. "greeting.salam". Never reused for a different meaning. */
    val id: String,
    val phraseAr: String,
    /** Explicitly approved alternative wordings that carry the same meaning. */
    val aliases: List<String>,
    /** ISO 639-3 code of the target sign language ("sdl" = Saudi Arabian Sign Language). */
    val signLanguage: String,
    /** Media path relative to the catalog's content folder, or null if no video was supplied. */
    val mediaPath: String?,
    val contentVersion: Int,
    val reviewStatus: ReviewStatus,
    val reviewedBy: String?,
    val reviewedOn: String?,
    val reviewNotes: String?,
    val isDemo: Boolean,
    /** Third-party provenance, or null for content made for this app. */
    val source: ManifestSource? = null,
    val processing: ManifestProcessing? = null,
)

enum class CatalogSourceKind {
    /** catalog.json bundled in the APK under assets/content/. */
    BUNDLED_ASSETS,

    /** catalog.json placed in the app's external files folder (no rebuild needed). */
    DEVICE_FOLDER,
}

data class CatalogInfo(
    val source: CatalogSourceKind,
    /** Absolute folder for [CatalogSourceKind.DEVICE_FOLDER]; asset folder otherwise. */
    val contentRoot: String,
    val catalogVersion: Int,
    val signLanguage: String,
    val signLanguageName: String,
)

data class CatalogSnapshot(
    val info: CatalogInfo,
    val entries: List<SignEntry>,
) {
    private val byId = entries.associateBy { it.id }
    fun entry(id: String): SignEntry? = byId[id]
}
