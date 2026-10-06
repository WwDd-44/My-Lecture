package org.signbridge.app.content

import org.signbridge.app.text.ArabicNormalizer

data class CatalogIssue(val entryId: String?, val message: String)

data class ValidationReport(
    val entries: List<SignEntry>,
    /** Any error rejects the whole catalog, so content is never half-imported. */
    val errors: List<CatalogIssue>,
    val warnings: List<CatalogIssue>,
) {
    val isValid: Boolean get() = errors.isEmpty()
}

/**
 * Checks a parsed catalog before it is imported. The rules protect the
 * "never show unreviewed media as a translation" guarantee at the data level,
 * in addition to [org.signbridge.app.media.MediaPolicy] at runtime.
 */
object CatalogValidator {

    private val idPattern = Regex("^[a-z0-9]+([._-][a-z0-9]+)*$")
    private val isoDate = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun validate(manifest: CatalogManifest): ValidationReport {
        val errors = mutableListOf<CatalogIssue>()
        val warnings = mutableListOf<CatalogIssue>()
        val entries = mutableListOf<SignEntry>()

        if (manifest.schemaVersion != CatalogParser.SUPPORTED_SCHEMA_VERSION) {
            errors += CatalogIssue(null, "Unsupported schemaVersion ${manifest.schemaVersion}")
        }
        if (manifest.catalogVersion < 1) errors += CatalogIssue(null, "catalogVersion must be >= 1")
        if (manifest.signLanguage.isBlank()) errors += CatalogIssue(null, "signLanguage is required")

        val seenIds = mutableSetOf<String>()
        // normalized phrase/alias → owning entry ID, to reject ambiguous wording.
        val owners = mutableMapOf<String, String>()

        for (raw in manifest.entries) {
            val id = raw.id
            fun error(msg: String) { errors += CatalogIssue(id, msg) }
            fun warn(msg: String) { warnings += CatalogIssue(id, msg) }

            if (!idPattern.matches(id)) error("id must be lower-case ASCII words separated by '.', '_' or '-'")
            if (!seenIds.add(id)) error("duplicate id")

            val status = ReviewStatus.entries.firstOrNull { it.name == raw.reviewStatus }
            if (status == null) {
                error("unknown reviewStatus '${raw.reviewStatus}'")
                continue
            }

            val mediaPath = raw.mediaPath?.trim()?.takeIf { it.isNotEmpty() }
            if (mediaPath != null && !isSafeRelativePath(mediaPath)) {
                error("mediaPath must be a relative path inside the catalog folder")
            }
            if (raw.contentVersion < 1) error("contentVersion must be >= 1")

            when (status) {
                ReviewStatus.APPROVED -> {
                    if (raw.isDemo) error("demo entries cannot be APPROVED")
                    if (mediaPath == null) error("APPROVED entries need mediaPath")
                    if (raw.reviewedBy.isNullOrBlank()) error("APPROVED entries need reviewedBy")
                    if (raw.reviewedOn == null || !isoDate.matches(raw.reviewedOn)) {
                        error("APPROVED entries need reviewedOn as YYYY-MM-DD")
                    }
                }
                ReviewStatus.PLAYBACK_TEST -> if (!raw.isDemo) error("PLAYBACK_TEST entries must be marked demo")
                ReviewStatus.PENDING_REVIEW -> if (mediaPath == null) warn("PENDING_REVIEW without mediaPath")
                ReviewStatus.DEMO_PLACEHOLDER -> if (!raw.isDemo) error("DEMO_PLACEHOLDER entries must be marked demo")
                ReviewStatus.REJECTED -> Unit
            }

            val phraseKey = ArabicNormalizer.normalize(raw.phraseAr)
            if (phraseKey.isEmpty()) {
                error("phraseAr is empty after normalization")
                continue
            }

            val aliases = mutableListOf<String>()
            val ownKeys = mutableSetOf(phraseKey)
            for (alias in raw.aliases) {
                val key = ArabicNormalizer.normalize(alias)
                when {
                    key.isEmpty() -> error("alias '$alias' is empty after normalization")
                    !ownKeys.add(key) -> warn("alias '$alias' duplicates this entry's phrase or another alias; ignored")
                    else -> aliases += alias.trim()
                }
            }

            if (status != ReviewStatus.REJECTED) {
                for (key in ownKeys) {
                    val other = owners.putIfAbsent(key, id)
                    if (other != null && other != id) {
                        error("phrase or alias '$key' is already used by '$other'")
                    }
                }
            }

            entries += SignEntry(
                id = id,
                phraseAr = raw.phraseAr.trim(),
                aliases = aliases,
                signLanguage = raw.signLanguage?.takeIf { it.isNotBlank() } ?: manifest.signLanguage,
                mediaPath = mediaPath,
                contentVersion = raw.contentVersion,
                reviewStatus = status,
                reviewedBy = raw.reviewedBy?.takeIf { it.isNotBlank() },
                reviewedOn = raw.reviewedOn,
                reviewNotes = raw.reviewNotes,
                isDemo = raw.isDemo,
            )
        }

        return ValidationReport(entries, errors, warnings)
    }

    internal fun isSafeRelativePath(path: String): Boolean {
        if (path.startsWith("/") || path.startsWith("\\") || path.contains(':')) return false
        val parts = path.split('/', '\\')
        return parts.none { it.isEmpty() || it == "." || it == ".." }
    }
}
