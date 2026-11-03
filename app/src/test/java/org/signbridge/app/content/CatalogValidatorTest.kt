package org.signbridge.app.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CatalogValidatorTest {

    private fun manifest(vararg entries: ManifestEntry) =
        CatalogManifest(schemaVersion = 1, catalogVersion = 1, signLanguage = "sdl", entries = entries.toList())

    private fun approved(id: String, phrase: String, aliases: List<String> = emptyList()) = ManifestEntry(
        id = id,
        phraseAr = phrase,
        aliases = aliases,
        mediaPath = "videos/$id.mp4",
        reviewStatus = "APPROVED",
        reviewedBy = "Review panel",
        reviewedOn = "2026-10-01",
    )

    private fun errorsOf(vararg entries: ManifestEntry) = CatalogValidator.validate(manifest(*entries)).errors

    @Test
    fun `valid approved entry passes`() {
        val report = CatalogValidator.validate(manifest(approved("greeting.salam", "السلام عليكم", listOf("سلام عليكم"))))
        assertTrue(report.errors.toString(), report.isValid)
        assertEquals(listOf("سلام عليكم"), report.entries.single().aliases)
        assertEquals("sdl", report.entries.single().signLanguage)
    }

    @Test
    fun `approved entries need media and reviewer details`() {
        assertFalse(errorsOf(approved("a", "س").copy(mediaPath = null)).isEmpty())
        assertFalse(errorsOf(approved("a", "س").copy(reviewedBy = null)).isEmpty())
        assertFalse(errorsOf(approved("a", "س").copy(reviewedOn = "October")).isEmpty())
        assertFalse(errorsOf(approved("a", "س").copy(isDemo = true)).isEmpty())
    }

    @Test
    fun `alias shared by two entries is rejected as ambiguous`() {
        val errors = errorsOf(
            approved("greeting.salam", "السلام عليكم", listOf("سلام")),
            approved("greeting.short", "سلام"),
        )
        assertTrue(errors.any { "already used" in it.message })
    }

    @Test
    fun `phrases differing only in diacritics or hamza are duplicates`() {
        val errors = errorsOf(approved("a", "أحتاج مساعدة"), approved("b", "احتاجُ مساعدة"))
        assertTrue(errors.any { "already used" in it.message })
    }

    @Test
    fun `phrases differing in ta marbuta or alef maqsura are different phrases`() {
        assertTrue(errorsOf(approved("a", "كتابة الدرس"), approved("b", "كتابه الدرس")).isEmpty())
        assertTrue(errorsOf(approved("a", "على الطاولة"), approved("b", "علي الطاولة")).isEmpty())
    }

    @Test
    fun `duplicate ids, bad ids and unknown status are errors`() {
        assertFalse(errorsOf(approved("a", "س"), approved("a", "ص")).isEmpty())
        assertFalse(errorsOf(approved("Bad Id", "س")).isEmpty())
        assertFalse(errorsOf(approved("a", "س").copy(reviewStatus = "OK")).isEmpty())
    }

    @Test
    fun `media paths must stay inside the catalog folder`() {
        assertFalse(errorsOf(approved("a", "س").copy(mediaPath = "../secret.mp4")).isEmpty())
        assertFalse(errorsOf(approved("a", "س").copy(mediaPath = "/sdcard/x.mp4")).isEmpty())
        assertFalse(errorsOf(approved("a", "س").copy(mediaPath = "C:/x.mp4")).isEmpty())
        assertTrue(CatalogValidator.isSafeRelativePath("videos/a.v2.mp4"))
    }

    @Test
    fun `demo statuses must be marked demo`() {
        val placeholder = ManifestEntry(id = "a", phraseAr = "س", reviewStatus = "DEMO_PLACEHOLDER", isDemo = false)
        assertFalse(errorsOf(placeholder).isEmpty())
        assertTrue(errorsOf(placeholder.copy(isDemo = true)).isEmpty())
        val playback = ManifestEntry(id = "b", phraseAr = "ص", mediaPath = "t.mp4", reviewStatus = "PLAYBACK_TEST")
        assertFalse(errorsOf(playback).isEmpty())
    }

    @Test
    fun `duplicate alias within one entry is a warning, not an error`() {
        val report = CatalogValidator.validate(manifest(approved("a", "شكرا", listOf("شكرًا", "شكرا لك"))))
        assertTrue(report.isValid)
        assertEquals(1, report.warnings.size)
        assertEquals(listOf("شكرا لك"), report.entries.single().aliases)
    }

    @Test
    fun `unsupported schema version is rejected`() {
        val report = CatalogValidator.validate(manifest(approved("a", "س")).copy(schemaVersion = 3))
        assertFalse(report.isValid)
    }

    @Test
    fun `parser rejects unknown fields so typos are caught`() {
        val json = """{"schemaVersion":1,"catalogVersion":1,"signLanguage":"sdl","entries":[],"entrys":[]}"""
        assertTrue(runCatching { CatalogParser.parse(json) }.isFailure)
    }

    @Test
    fun `documented example catalog is valid`() {
        val file = File("../docs/catalog.example.json")
        assertTrue(file.isFile)
        val report = CatalogValidator.validate(CatalogParser.parse(file.readText()))
        assertTrue(report.errors.toString(), report.isValid)
        assertEquals(ReviewStatus.APPROVED, report.entries.first().reviewStatus)
    }

    /** The catalog shipped in the APK must always import cleanly and stay honest. */
    @Test
    fun `bundled catalog is valid and contains no approved content`() {
        val file = File("src/main/assets/content/catalog.json")
        assertTrue("Run from the app module directory", file.isFile)
        val report = CatalogValidator.validate(CatalogParser.parse(file.readText()))
        assertTrue(report.errors.toString(), report.isValid)
        assertTrue(report.entries.isNotEmpty())
        // Only demo records and Isharah educational previews (bundled with the authors' permission).
        assertTrue(report.entries.all { it.isDemo || it.reviewStatus == ReviewStatus.EDUCATIONAL_PREVIEW })
        assertTrue(report.entries.any { it.reviewStatus == ReviewStatus.EDUCATIONAL_PREVIEW })
        assertTrue(report.entries.none { it.reviewStatus == ReviewStatus.APPROVED })
        report.entries.mapNotNull { it.mediaPath }.forEach { path ->
            assertTrue("Missing bundled media $path", File("src/main/assets/content", path).isFile)
        }
    }
}
