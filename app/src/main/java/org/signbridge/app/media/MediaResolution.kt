package org.signbridge.app.media

import org.signbridge.app.content.ManifestProcessing
import org.signbridge.app.content.ManifestSource
import org.signbridge.app.content.ReviewStatus
import org.signbridge.app.content.SignEntry

/** What can be shown for one matched entry. Only [Ready] is a reviewed sign video. */
sealed interface MediaResolution {
    /** Approved sign video exists and can be played. */
    data class Ready(val uri: String) : MediaResolution

    /** Neutral playback-test clip. Playable, but must be labelled "not sign language". */
    data class PlaybackTestOnly(val uri: String) : MediaResolution

    /**
     * Research-dataset clip. Playable only on explicit request, always shown with its
     * source and a "not independently reviewed" disclaimer. Never a translation.
     */
    data class EducationalPreview(
        val uri: String,
        val source: ManifestSource,
        val processing: ManifestProcessing? = null,
    ) : MediaResolution

    /** The catalog has no video for this entry ("sign video not supplied"). */
    data object NotSupplied : MediaResolution

    /** The catalog names a file that is not present on the device. */
    data class FileMissing(val path: String) : MediaResolution

    /** A file exists but has not been approved. It is never played. */
    data class NotReviewed(val status: ReviewStatus) : MediaResolution

    val playableUri: String?
        get() = when (this) {
            is Ready -> uri
            is PlaybackTestOnly -> uri
            is EducationalPreview -> uri
            else -> null
        }
}

/** Replaceable lookup from a catalog entry to its media (bundled assets, device folder, later a CDN). */
fun interface MediaResolver {
    suspend fun resolve(entry: SignEntry): MediaResolution
}

/**
 * The single place that decides whether media may be played.
 * Kept free of Android types so it is covered by JVM unit tests.
 */
object MediaPolicy {

    fun resolve(
        entry: SignEntry,
        fileExists: (relativePath: String) -> Boolean,
        uriFor: (relativePath: String) -> String,
    ): MediaResolution {
        val path = entry.mediaPath?.takeIf { it.isNotBlank() } ?: return MediaResolution.NotSupplied
        if (!fileExists(path)) return MediaResolution.FileMissing(path)
        return when (entry.reviewStatus) {
            ReviewStatus.APPROVED ->
                if (entry.isDemo) MediaResolution.NotReviewed(entry.reviewStatus) else MediaResolution.Ready(uriFor(path))
            ReviewStatus.PLAYBACK_TEST -> MediaResolution.PlaybackTestOnly(uriFor(path))
            ReviewStatus.EDUCATIONAL_PREVIEW ->
                entry.source?.let { MediaResolution.EducationalPreview(uriFor(path), it, entry.processing) }
                    ?: MediaResolution.NotReviewed(entry.reviewStatus)
            ReviewStatus.PENDING_REVIEW,
            ReviewStatus.DEMO_PLACEHOLDER,
            ReviewStatus.REJECTED,
            -> MediaResolution.NotReviewed(entry.reviewStatus)
        }
    }
}
