package org.signbridge.app.content

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * On-disk format of `content/catalog.json`. Documented in docs/CONTENT_GUIDE.md.
 * Adding or replacing reviewed content only requires editing this file and
 * adding video files; no application code changes.
 */
@Serializable
data class CatalogManifest(
    val schemaVersion: Int,
    val catalogVersion: Int,
    val signLanguage: String,
    val signLanguageName: String = "",
    val notice: String = "",
    val entries: List<ManifestEntry>,
)

@Serializable
data class ManifestEntry(
    val id: String,
    val phraseAr: String,
    val aliases: List<String> = emptyList(),
    /** Overrides the catalog-level sign language for this entry. */
    val signLanguage: String? = null,
    /** Relative to the catalog folder, e.g. "videos/greeting.salam.v1.mp4". */
    val mediaPath: String? = null,
    val contentVersion: Int = 1,
    val reviewStatus: String,
    val reviewedBy: String? = null,
    /** ISO date, e.g. "2026-11-02". */
    val reviewedOn: String? = null,
    val reviewNotes: String? = null,
    @SerialName("demo") val isDemo: Boolean = false,
    /** Where the content came from (schema 2). Provenance only; it is not a linguistic review. */
    val source: ManifestSource? = null,
    /** What was done to the original media file (schema 2). */
    val processing: ManifestProcessing? = null,
)

/** Provenance of third-party content, copied verbatim from the source dataset. */
@Serializable
data class ManifestSource(
    /** Dataset name and subset, e.g. "Isharah-500". */
    val dataset: String,
    /** Download identifier, e.g. the share folder and archive the clip came from. */
    val downloadId: String,
    /** The dataset's own sample ID, e.g. "00_0366". */
    val sampleId: String,
    /** Annotation file(s) the text was read from. */
    val annotationFile: String? = null,
    /** The dataset's Arabic translation, unchanged. */
    val originalText: String,
    /** The dataset's gloss annotation, unchanged. */
    val originalGloss: String? = null,
    val citation: String,
    val doi: String? = null,
    val termsUrl: String,
    /** ISO date the dataset was downloaded. */
    val accessedOn: String,
)

@Serializable
data class ManifestProcessing(
    /** Path of the original file inside the dataset, e.g. "00/00_0366.mp4". */
    val sourceFile: String,
    val sourceSha256: String,
    val outputSha256: String,
    /** Exact command used to produce the output file. */
    val command: String,
    val notes: String? = null,
    /**
     * Set when the clip was encoded from still frames whose original frame rate the
     * source does not state: the frames per second that was assumed. Shown to the user
     * so the playback speed is not mistaken for the original signing speed.
     */
    val assumedFrameRate: Double? = null,
)

object CatalogParser {
    /** Schema 1: original format. Schema 2: adds optional source/processing and EDUCATIONAL_PREVIEW. */
    val SUPPORTED_SCHEMA_VERSIONS = setOf(1, 2)

    private val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
    }

    fun parse(text: String): CatalogManifest = json.decodeFromString(CatalogManifest.serializer(), text)
}
