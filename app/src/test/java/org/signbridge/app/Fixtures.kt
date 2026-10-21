package org.signbridge.app

import org.signbridge.app.content.ManifestSource
import org.signbridge.app.content.ReviewStatus
import org.signbridge.app.content.SignEntry

fun entry(
    id: String,
    phrase: String,
    aliases: List<String> = emptyList(),
    status: ReviewStatus = ReviewStatus.APPROVED,
    mediaPath: String? = "videos/$id.mp4",
    isDemo: Boolean = false,
    source: ManifestSource? = null,
) = SignEntry(
    id = id,
    phraseAr = phrase,
    aliases = aliases,
    signLanguage = "sdl",
    mediaPath = mediaPath,
    contentVersion = 1,
    reviewStatus = status,
    reviewedBy = if (status == ReviewStatus.APPROVED) "Review panel" else null,
    reviewedOn = if (status == ReviewStatus.APPROVED) "2026-10-01" else null,
    reviewNotes = null,
    isDemo = isDemo,
    source = source,
)

/** Synthetic provenance record. Not taken from any real dataset. */
fun syntheticSource(text: String = "جملة تجريبية للاختبار") = ManifestSource(
    dataset = "Synthetic-Fixture",
    downloadId = "fixture.zip",
    sampleId = "99_9999",
    annotationFile = "fixture.txt",
    originalText = text,
    originalGloss = "تجربه",
    citation = "Synthetic test fixture",
    doi = null,
    termsUrl = "https://example.invalid/terms",
    accessedOn = "2026-10-21",
)

val sampleEntries = listOf(
    entry("greeting.salam", "السلام عليكم", aliases = listOf("سلام عليكم")),
    entry("question.how_are_you", "كيف حالك", aliases = listOf("كيف الحال", "كيفك")),
    entry("courtesy.thank_you", "شكرا", aliases = listOf("شكرا لك")),
    entry("request.need_help", "أحتاج مساعدة", aliases = listOf("أحتاج إلى مساعدة")),
    entry("farewell.goodbye", "مع السلامة", status = ReviewStatus.REJECTED),
)
