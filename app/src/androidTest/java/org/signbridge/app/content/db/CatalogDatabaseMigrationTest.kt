package org.signbridge.app.content.db

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.signbridge.app.memo.MemoEntity

/** Runs on a device or emulator: `gradlew connectedDebugAndroidTest`. Uses synthetic data only. */
@RunWith(AndroidJUnit4::class)
class CatalogDatabaseMigrationTest {

    @get:Rule
    val helper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), CatalogDatabase::class.java)

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun cleanUp() {
        context.deleteDatabase(TEST_DB)
        context.deleteDatabase(PERSIST_DB)
    }

    @Test
    fun migrate2To3KeepsCatalogRowsAndAddsMemos() {
        helper.createDatabase(TEST_DB, 2).use { db ->
            db.execSQL(
                "INSERT INTO sign_entries (id, phraseAr, signLanguage, mediaPath, contentVersion, reviewStatus, " +
                    "reviewedBy, reviewedOn, reviewNotes, isDemo, sourceJson, processingJson) " +
                    "VALUES ('fixture.one', 'جملة تجريبية', 'sdl', 'videos/x.mp4', 1, 'EDUCATIONAL_PREVIEW', " +
                    "NULL, NULL, NULL, 0, '{\"dataset\":\"Synthetic\"}', NULL)",
            )
            db.execSQL(
                "INSERT INTO catalog_meta VALUES (0, 'DEVICE_FOLDER', '/x', 1, 'sdl', '', 'hash', 1)",
            )
        }

        helper.runMigrationsAndValidate(TEST_DB, 3, true, CatalogDatabase.MIGRATION_2_3).use { db ->
            db.query("SELECT phraseAr, sourceJson FROM sign_entries WHERE id = 'fixture.one'").use { c ->
                c.moveToFirst()
                assertEquals("جملة تجريبية", c.getString(0))
                assertEquals("{\"dataset\":\"Synthetic\"}", c.getString(1))
            }
            // The catalog stays imported: no forced re-import for this step.
            db.query("SELECT contentHash FROM catalog_meta").use { c ->
                c.moveToFirst()
                assertEquals("hash", c.getString(0))
            }
            db.execSQL("INSERT INTO memos (title, body, createdAtMillis, updatedAtMillis) VALUES ('t', 'b', 1, 2)")
            db.query("SELECT COUNT(*) FROM memos").use { c ->
                c.moveToFirst()
                assertEquals(1, c.getInt(0))
            }
        }
    }

    @Test
    fun migrate1To3KeepsRowsAndForcesCatalogReimport() {
        helper.createDatabase(TEST_DB, 1).use { db ->
            db.execSQL(
                "INSERT INTO sign_entries (id, phraseAr, signLanguage, mediaPath, contentVersion, reviewStatus, " +
                    "reviewedBy, reviewedOn, reviewNotes, isDemo) " +
                    "VALUES ('demo.one', 'عبارة', 'sdl', NULL, 1, 'DEMO_PLACEHOLDER', NULL, NULL, NULL, 1)",
            )
            db.execSQL("INSERT INTO catalog_meta VALUES (0, 'BUNDLED_ASSETS', 'content', 1, 'sdl', '', 'old', 1)")
        }

        helper.runMigrationsAndValidate(TEST_DB, 3, true, *CatalogDatabase.MIGRATIONS).use { db ->
            db.query("SELECT phraseAr, sourceJson FROM sign_entries").use { c ->
                c.moveToFirst()
                assertEquals("عبارة", c.getString(0))
                assertNull(c.getString(1))
            }
            db.query("SELECT COUNT(*) FROM catalog_meta").use { c ->
                c.moveToFirst()
                assertEquals(0, c.getInt(0))
            }
        }
    }

    @Test
    fun memosSurviveCatalogReplacementAndReopening() = runTest {
        val first = Room.databaseBuilder(context, CatalogDatabase::class.java, PERSIST_DB)
            .addMigrations(*CatalogDatabase.MIGRATIONS)
            .build()
        val id = first.memoDao().insert(MemoEntity(title = "عنوان", body = "نص المذكرة", createdAtMillis = 10, updatedAtMillis = 20))
        first.catalogDao().replaceCatalog(
            entries = listOf(
                SignEntryEntity("demo.a", "أ", "sdl", null, 1, "DEMO_PLACEHOLDER", null, null, null, true, null, null),
            ),
            aliases = emptyList(),
            meta = CatalogMetaEntity(0, "BUNDLED_ASSETS", "content", 2, "sdl", "", "h2", 3),
        )
        first.close()

        // Same file opened again, as after an app restart.
        val second = Room.databaseBuilder(context, CatalogDatabase::class.java, PERSIST_DB)
            .addMigrations(*CatalogDatabase.MIGRATIONS)
            .build()
        val memo = second.memoDao().get(id)
        assertNotNull(memo)
        assertEquals("عنوان", memo!!.title)
        assertEquals("نص المذكرة", memo.body)
        assertEquals(10L, memo.createdAtMillis)
        assertEquals(1, second.memoDao().observeAll().first().size)
        assertEquals(listOf("demo.a"), second.catalogDao().entries().map { it.id })
        second.close()
    }

    private companion object {
        const val TEST_DB = "migration-test.db"
        const val PERSIST_DB = "persistence-test.db"
    }
}
