package org.signbridge.app.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.signbridge.app.entry
import org.signbridge.app.media.MediaPolicy
import org.signbridge.app.media.MediaResolution
import org.signbridge.app.syntheticSource
import org.signbridge.app.translation.PhraseMatcher
import org.signbridge.app.translation.TranslationOutcome
import org.signbridge.app.translation.Verdict

/** Rules for research-dataset clips. All data here is synthetic. */
class EducationalPreviewTest {

    private val text = "جملة تجريبية للاختبار"
    private val hash = "a".repeat(64)

    private fun preview(
        source: ManifestSource? = syntheticSource(text),
        phrase: String = text,
        aliases: List<String> = emptyList(),
        reviewedBy: String? = null,
        isDemo: Boolean = false,
        mediaPath: String? = "videos/fixture.mp4",
        processing: ManifestProcessing? = ManifestProcessing("00/fixture.mp4", hash, hash, "ffmpeg -i in out"),
    ) = ManifestEntry(
        id = "fixture.preview",
        phraseAr = phrase,
        aliases = aliases,
        mediaPath = mediaPath,
        reviewStatus = "EDUCATIONAL_PREVIEW",
        reviewedBy = reviewedBy,
        isDemo = isDemo,
        source = source,
        processing = processing,
    )

    private fun manifest(vararg entries: ManifestEntry, schema: Int = 2) =
        CatalogManifest(schemaVersion = schema, catalogVersion = 1, signLanguage = "sdl", entries = entries.toList())

    private fun errors(vararg entries: ManifestEntry, schema: Int = 2) =
        CatalogValidator.validate(manifest(*entries, schema = schema)).errors

    @Test
    fun `valid preview entry keeps its provenance`() {
        val report = CatalogValidator.validate(manifest(preview()))
        assertTrue(report.errors.toString(), report.isValid)
        val entry = report.entries.single()
        assertEquals(ReviewStatus.EDUCATIONAL_PREVIEW, entry.reviewStatus)
        assertEquals("99_9999", entry.source?.sampleId)
        assertEquals(text, entry.source?.originalText)
        assertEquals("00/fixture.mp4", entry.processing?.sourceFile)
    }

    @Test
    fun `schema 1 catalogs stay valid but cannot use the new fields`() {
        val plain = ManifestEntry(id = "a", phraseAr = "س", reviewStatus = "DEMO_PLACEHOLDER", isDemo = true)
        assertTrue(errors(plain, schema = 1).isEmpty())
        assertFalse(errors(preview(), schema = 1).isEmpty())
    }

    @Test
    fun `preview needs source and media and must not claim review, aliases or demo`() {
        assertFalse(errors(preview(source = null)).isEmpty())
        assertFalse(errors(preview(mediaPath = null)).isEmpty())
        assertFalse(errors(preview(reviewedBy = "Someone")).isEmpty())
        assertFalse(errors(preview(aliases = listOf("صيغة أخرى"))).isEmpty())
        assertFalse(errors(preview(isDemo = true)).isEmpty())
    }

    @Test
    fun `phrase must be the dataset's original text`() {
        assertFalse(errors(preview(phrase = "نص مختلف")).isEmpty())
        // Only diacritic differences are accepted; a different letter (ه for ة) is not the original text.
        assertTrue(errors(preview(phrase = "جُملة تجريبية للاختبار")).isEmpty())
        assertFalse(errors(preview(phrase = "جمله تجريبيه للاختبار")).isEmpty())
    }

    @Test
    fun `source fields and processing hashes are checked`() {
        assertFalse(errors(preview(source = syntheticSource(text).copy(citation = " "))).isEmpty())
        assertFalse(errors(preview(source = syntheticSource(text).copy(accessedOn = "yesterday"))).isEmpty())
        assertFalse(
            errors(preview(processing = ManifestProcessing("in.mp4", "XYZ", hash, "ffmpeg"))).isEmpty(),
        )
    }

    @Test
    fun `assumed frame rate is optional, bounded and carried to the player`() {
        val base = ManifestProcessing("00/fixture.mp4", hash, hash, "ffmpeg -i in out")
        assertTrue(errors(preview(processing = base.copy(assumedFrameRate = 30.0))).isEmpty())
        assertFalse(errors(preview(processing = base.copy(assumedFrameRate = 0.0))).isEmpty())
        assertFalse(errors(preview(processing = base.copy(assumedFrameRate = 500.0))).isEmpty())

        val report = CatalogValidator.validate(manifest(preview(processing = base.copy(assumedFrameRate = 30.0))))
        val media = MediaPolicy.resolve(report.entries.single(), { true }, { "file:///$it" })
        assertEquals(30.0, (media as MediaResolution.EducationalPreview).processing?.assumedFrameRate)
    }

    @Test
    fun `catalogs written before assumedFrameRate existed still parse`() {
        val json = """{"schemaVersion":2,"catalogVersion":1,"signLanguage":"sdl","entries":[{"id":"fixture.preview",
            "phraseAr":"$text","mediaPath":"videos/fixture.mp4","contentVersion":1,"reviewStatus":"EDUCATIONAL_PREVIEW",
            "source":{"dataset":"Synthetic","downloadId":"f.zip","sampleId":"99_9999","originalText":"$text",
            "citation":"c","termsUrl":"https://example.invalid","accessedOn":"2026-10-21"},
            "processing":{"sourceFile":"f","sourceSha256":"$hash","outputSha256":"$hash","command":"ffmpeg"}}]}"""
        val report = CatalogValidator.validate(CatalogParser.parse(json))
        assertTrue(report.errors.toString(), report.isValid)
        assertNull(report.entries.single().processing?.assumedFrameRate)
    }

    @Test
    fun `preview media is playable only as a labelled preview`() {
        val e = entry("fixture.preview", text, status = ReviewStatus.EDUCATIONAL_PREVIEW, source = syntheticSource(text))
        val media = MediaPolicy.resolve(e, { true }, { "file:///$it" })
        assertTrue(media is MediaResolution.EducationalPreview)
        assertEquals("99_9999", (media as MediaResolution.EducationalPreview).source.sampleId)

        val noSource = e.copy(source = null)
        assertEquals(
            MediaResolution.NotReviewed(ReviewStatus.EDUCATIONAL_PREVIEW),
            MediaPolicy.resolve(noSource, { true }, { "file:///$it" }),
        )
        assertTrue(MediaPolicy.resolve(e, { false }, { it }) is MediaResolution.FileMissing)
    }

    @Test
    fun `preview never yields a completed translation`() {
        val e = entry("fixture.preview", text, status = ReviewStatus.EDUCATIONAL_PREVIEW, source = syntheticSource(text))
        val outcome = TranslationOutcome.build(PhraseMatcher(listOf(e)).match(text), { if (it == e.id) e else null }) {
            MediaPolicy.resolve(it, { true }, { p -> "file:///$p" })
        }
        assertEquals(Verdict.EDUCATIONAL_PREVIEW_ONLY, outcome.verdict)
        assertFalse(outcome.isCompleteTranslation)
    }

    @Test
    fun `approved behaviour is unchanged when a source is attached`() {
        val approved = entry("fixture.approved", text, status = ReviewStatus.APPROVED, source = syntheticSource(text))
        assertTrue(MediaPolicy.resolve(approved, { true }, { it }) is MediaResolution.Ready)
        assertNull(MediaPolicy.resolve(approved.copy(mediaPath = null), { true }, { it }).playableUri)
    }
}
