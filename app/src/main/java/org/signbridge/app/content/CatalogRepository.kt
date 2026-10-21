package org.signbridge.app.content

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.signbridge.app.content.db.CatalogDao
import org.signbridge.app.content.db.CatalogMetaEntity
import org.signbridge.app.content.db.SignAliasEntity
import org.signbridge.app.content.db.SignEntryEntity
import java.io.File
import java.io.IOException
import java.security.MessageDigest

sealed interface CatalogState {
    data object Loading : CatalogState

    data class Ready(
        val snapshot: CatalogSnapshot,
        val warnings: List<CatalogIssue>,
        /** Problems in a device-folder catalog that was rejected in favour of the bundled one. */
        val rejectedDeviceCatalog: List<CatalogIssue>,
    ) : CatalogState

    data class Failed(val issues: List<CatalogIssue>) : CatalogState
}

/** Read access to the current phrase catalog. */
interface CatalogProvider {
    val state: StateFlow<CatalogState>

    /** Imports the catalog if needed. Safe to call repeatedly. */
    suspend fun ensureLoaded()

    /** Re-reads catalog files (e.g. after `adb push` of new content). */
    suspend fun reload()

    fun currentSnapshot(): CatalogSnapshot? = (state.value as? CatalogState.Ready)?.snapshot
}

/**
 * Imports `content/catalog.json` into Room and exposes it as a [CatalogSnapshot].
 *
 * Sources, in priority order:
 * 1. `<external files>/content/catalog.json` on the device (reviewed content added without a rebuild)
 * 2. `assets/content/catalog.json` bundled in the APK
 *
 * A catalog with any validation error is rejected as a whole.
 */
class RoomCatalogRepository(
    private val context: Context,
    private val dao: CatalogDao,
    private val io: CoroutineDispatcher,
) : CatalogProvider {

    private val _state = MutableStateFlow<CatalogState>(CatalogState.Loading)
    override val state: StateFlow<CatalogState> = _state.asStateFlow()

    private val mutex = Mutex()

    override suspend fun ensureLoaded() {
        if (_state.value is CatalogState.Ready) return
        reload()
    }

    override suspend fun reload() = mutex.withLock {
        _state.value = withContext(io) { importAndRead() }
    }

    private suspend fun importAndRead(): CatalogState {
        val rejectedDevice = mutableListOf<CatalogIssue>()

        val deviceRoot = context.getExternalFilesDir(null)?.let { File(it, CONTENT_DIR) }
        val deviceFile = deviceRoot?.let { File(it, CATALOG_FILE) }
        if (deviceRoot != null && deviceFile != null && deviceFile.isFile) {
            val text = try {
                deviceFile.readText()
            } catch (e: IOException) {
                rejectedDevice += CatalogIssue(null, "Cannot read ${deviceFile.path}: ${e.message}")
                null
            }
            if (text != null) {
                when (val parsed = parseAndValidate(text)) {
                    is Parsed.Invalid -> rejectedDevice += parsed.issues
                    is Parsed.Valid -> return store(
                        parsed,
                        CatalogSourceKind.DEVICE_FOLDER,
                        deviceRoot.absolutePath,
                        text,
                        rejectedDevice,
                    )
                }
            }
        }

        val bundledText = try {
            context.assets.open("$CONTENT_DIR/$CATALOG_FILE").bufferedReader().use { it.readText() }
        } catch (e: IOException) {
            return CatalogState.Failed(rejectedDevice + CatalogIssue(null, "Bundled catalog missing: ${e.message}"))
        }
        return when (val parsed = parseAndValidate(bundledText)) {
            is Parsed.Invalid -> CatalogState.Failed(rejectedDevice + parsed.issues)
            is Parsed.Valid -> store(parsed, CatalogSourceKind.BUNDLED_ASSETS, CONTENT_DIR, bundledText, rejectedDevice)
        }
    }

    private sealed interface Parsed {
        data class Valid(val manifest: CatalogManifest, val report: ValidationReport) : Parsed
        data class Invalid(val issues: List<CatalogIssue>) : Parsed
    }

    private fun parseAndValidate(text: String): Parsed {
        val manifest = try {
            CatalogParser.parse(text)
        } catch (e: SerializationException) {
            return Parsed.Invalid(listOf(CatalogIssue(null, "Invalid catalog JSON: ${e.message}")))
        } catch (e: IllegalArgumentException) {
            return Parsed.Invalid(listOf(CatalogIssue(null, "Invalid catalog JSON: ${e.message}")))
        }
        val report = CatalogValidator.validate(manifest)
        return if (report.isValid) Parsed.Valid(manifest, report) else Parsed.Invalid(report.errors)
    }

    private suspend fun store(
        parsed: Parsed.Valid,
        source: CatalogSourceKind,
        contentRoot: String,
        text: String,
        rejectedDevice: List<CatalogIssue>,
    ): CatalogState {
        val manifest = parsed.manifest
        val hash = sha256("${source.name}\n$contentRoot\n$text")
        if (dao.meta()?.contentHash != hash) {
            val entries = parsed.report.entries
            dao.replaceCatalog(
                entries = entries.map { it.toEntity() },
                aliases = entries.flatMap { entry ->
                    entry.aliases.mapIndexed { i, alias -> SignAliasEntity(entryId = entry.id, aliasAr = alias, position = i) }
                },
                meta = CatalogMetaEntity(
                    source = source.name,
                    contentRoot = contentRoot,
                    catalogVersion = manifest.catalogVersion,
                    signLanguage = manifest.signLanguage,
                    signLanguageName = manifest.signLanguageName,
                    contentHash = hash,
                    importedAtMillis = System.currentTimeMillis(),
                ),
            )
        }
        val snapshot = readSnapshot() ?: return CatalogState.Failed(listOf(CatalogIssue(null, "Catalog import failed")))
        return CatalogState.Ready(snapshot, parsed.report.warnings, rejectedDevice)
    }

    private suspend fun readSnapshot(): CatalogSnapshot? {
        val meta = dao.meta() ?: return null
        val aliases = dao.aliases().groupBy({ it.entryId }, { it.aliasAr })
        val entries = dao.entries().map { it.toDomain(aliases[it.id].orEmpty()) }
        val info = CatalogInfo(
            source = CatalogSourceKind.valueOf(meta.source),
            contentRoot = meta.contentRoot,
            catalogVersion = meta.catalogVersion,
            signLanguage = meta.signLanguage,
            signLanguageName = meta.signLanguageName,
        )
        return CatalogSnapshot(info, entries)
    }

    companion object {
        const val CONTENT_DIR = "content"
        const val CATALOG_FILE = "catalog.json"

        private const val HEX = "0123456789abcdef"

        private fun sha256(text: String): String = buildString {
            for (byte in MessageDigest.getInstance("SHA-256").digest(text.toByteArray())) {
                append(HEX[(byte.toInt() shr 4) and 0xF])
                append(HEX[byte.toInt() and 0xF])
            }
        }
    }
}

private fun SignEntry.toEntity() = SignEntryEntity(
    id = id,
    phraseAr = phraseAr,
    signLanguage = signLanguage,
    mediaPath = mediaPath,
    contentVersion = contentVersion,
    reviewStatus = reviewStatus.name,
    reviewedBy = reviewedBy,
    reviewedOn = reviewedOn,
    reviewNotes = reviewNotes,
    isDemo = isDemo,
    sourceJson = source?.let { provenanceJson.encodeToString(ManifestSource.serializer(), it) },
    processingJson = processing?.let { provenanceJson.encodeToString(ManifestProcessing.serializer(), it) },
)

private val provenanceJson = Json { ignoreUnknownKeys = false }

private fun SignEntryEntity.toDomain(aliases: List<String>) = SignEntry(
    id = id,
    phraseAr = phraseAr,
    aliases = aliases,
    signLanguage = signLanguage,
    mediaPath = mediaPath,
    contentVersion = contentVersion,
    // Unknown values (should not happen after validation) are treated as not reviewed.
    reviewStatus = ReviewStatus.entries.firstOrNull { it.name == reviewStatus } ?: ReviewStatus.PENDING_REVIEW,
    reviewedBy = reviewedBy,
    reviewedOn = reviewedOn,
    reviewNotes = reviewNotes,
    isDemo = isDemo,
    source = sourceJson?.let { provenanceJson.decodeFromString(ManifestSource.serializer(), it) },
    processing = processingJson?.let { provenanceJson.decodeFromString(ManifestProcessing.serializer(), it) },
)
