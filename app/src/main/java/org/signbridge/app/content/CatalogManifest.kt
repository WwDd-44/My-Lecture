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
)

object CatalogParser {
    const val SUPPORTED_SCHEMA_VERSION = 1

    private val json = Json {
        ignoreUnknownKeys = false
        isLenient = false
    }

    fun parse(text: String): CatalogManifest = json.decodeFromString(CatalogManifest.serializer(), text)
}
