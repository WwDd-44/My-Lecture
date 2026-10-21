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
    private val sha256 = Regex("^[0-9a-f]{64}$")
    private const val MAX_FRAME_RATE = 120.0

    fun validate(manifest: CatalogManifest): ValidationReport {
        val errors = mutableListOf<CatalogIssue>()
        val warnings = mutableListOf<CatalogIssue>()
        val entries = mutableListOf<SignEntry>()

        if (manifest.schemaVersion !in CatalogParser.SUPPORTED_SCHEMA_VERSIONS) {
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

            val usesSchema2 = raw.source != null || raw.processing != null ||
                status == ReviewStatus.EDUCATIONAL_PREVIEW
            if (usesSchema2 && manifest.schemaVersion < 2) {
                error("source, processing and EDUCATIONAL_PREVIEW need schemaVersion 2")
            }
            raw.source?.let { src -> checkSource(src) { msg -> error(msg) } }
            raw.processing?.let { p ->
                if (p.sourceFile.isBlank() || p.command.isBlank()) error("processing needs sourceFile and command")
                if (!sha256.matches(p.sourceSha256) || !sha256.matches(p.outputSha256)) {
                    error("processing hashes must be lower-case SHA-256 hex")
                }
                p.assumedFrameRate?.let { fps ->
                    if (!(fps > 0.0 && fps <= MAX_FRAME_RATE)) error("processing.assumedFrameRate must be in (0, $MAX_FRAME_RATE]")
                }
            }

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
                ReviewStatus.EDUCATIONAL_PREVIEW -> {
                    val source = raw.source
                    if (source == null) error("EDUCATIONAL_PREVIEW entries need source")
                    if (mediaPath == null) error("EDUCATIONAL_PREVIEW entries need mediaPath")
                    if (raw.isDemo) error("EDUCATIONAL_PREVIEW entries are real dataset content and cannot be demo")
                    // Provenance is not review: these entries must not claim a reviewer.
                    if (!raw.reviewedBy.isNullOrBlank() || raw.reviewedOn != null) {
                        error("EDUCATIONAL_PREVIEW entries must not set reviewedBy or reviewedOn")
                    }
                    // Aliases would claim the clip also covers other wording, which nobody reviewed.
                    if (raw.aliases.isNotEmpty()) error("EDUCATIONAL_PREVIEW entries must not define aliases")
                    if (source != null &&
                        ArabicNormalizer.normalize(source.originalText) != ArabicNormalizer.normalize(raw.phraseAr)
                    ) {
                        error("phraseAr must be the dataset's original text")
                    }
                }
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
                source = raw.source,
                processing = raw.processing,
            )
        }

        return ValidationReport(entries, errors, warnings)
    }

    private fun checkSource(source: ManifestSource, error: (String) -> Unit) {
        val required = listOf(
            "dataset" to source.dataset,
            "downloadId" to source.downloadId,
            "sampleId" to source.sampleId,
            "originalText" to source.originalText,
            "citation" to source.citation,
            "termsUrl" to source.termsUrl,
        )
        required.filter { it.second.isBlank() }.forEach { error("source.${it.first} is required") }
        if (!isoDate.matches(source.accessedOn)) error("source.accessedOn must be YYYY-MM-DD")
    }

    internal fun isSafeRelativePath(path: String): Boolean {
        if (path.startsWith("/") || path.startsWith("\\") || path.contains(':')) return false
        val parts = path.split('/', '\\')
        return parts.none { it.isEmpty() || it == "." || it == ".." }
    }
}
