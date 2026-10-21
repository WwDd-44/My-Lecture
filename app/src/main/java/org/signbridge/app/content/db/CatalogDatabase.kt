package org.signbridge.app.content.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import org.signbridge.app.memo.MemoDao
import org.signbridge.app.memo.MemoEntity

@Entity(tableName = "sign_entries")
data class SignEntryEntity(
    @PrimaryKey val id: String,
    val phraseAr: String,
    val signLanguage: String,
    val mediaPath: String?,
    val contentVersion: Int,
    val reviewStatus: String,
    val reviewedBy: String?,
    val reviewedOn: String?,
    val reviewNotes: String?,
    val isDemo: Boolean,
    /** [org.signbridge.app.content.ManifestSource] as JSON, or null. */
    val sourceJson: String?,
    /** [org.signbridge.app.content.ManifestProcessing] as JSON, or null. */
    val processingJson: String?,
)

@Entity(
    tableName = "sign_aliases",
    foreignKeys = [
        ForeignKey(
            entity = SignEntryEntity::class,
            parentColumns = ["id"],
            childColumns = ["entryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("entryId")],
)
data class SignAliasEntity(
    @PrimaryKey(autoGenerate = true) val rowId: Long = 0,
    val entryId: String,
    val aliasAr: String,
    val position: Int,
)

/** Single row describing which catalog file the tables were imported from. */
@Entity(tableName = "catalog_meta")
data class CatalogMetaEntity(
    @PrimaryKey val singleton: Int = 0,
    val source: String,
    val contentRoot: String,
    val catalogVersion: Int,
    val signLanguage: String,
    val signLanguageName: String,
    val contentHash: String,
    val importedAtMillis: Long,
)

@Dao
abstract class CatalogDao {
    @Query("SELECT * FROM sign_entries ORDER BY id")
    abstract suspend fun entries(): List<SignEntryEntity>

    @Query("SELECT * FROM sign_aliases ORDER BY entryId, position")
    abstract suspend fun aliases(): List<SignAliasEntity>

    @Query("SELECT * FROM catalog_meta WHERE singleton = 0")
    abstract suspend fun meta(): CatalogMetaEntity?

    @Query("DELETE FROM sign_entries")
    protected abstract suspend fun deleteEntries()

    @Insert
    protected abstract suspend fun insertEntries(entries: List<SignEntryEntity>)

    @Insert
    protected abstract suspend fun insertAliases(aliases: List<SignAliasEntity>)

    @Upsert
    protected abstract suspend fun upsertMeta(meta: CatalogMetaEntity)

    /** Replaces all content atomically; aliases are removed by the foreign-key cascade. */
    @Transaction
    open suspend fun replaceCatalog(
        entries: List<SignEntryEntity>,
        aliases: List<SignAliasEntity>,
        meta: CatalogMetaEntity,
    ) {
        deleteEntries()
        insertEntries(entries)
        insertAliases(aliases)
        upsertMeta(meta)
    }
}

@Database(
    entities = [SignEntryEntity::class, SignAliasEntity::class, CatalogMetaEntity::class, MemoEntity::class],
    version = 3,
    exportSchema = true,
)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao
    abstract fun memoDao(): MemoDao

    companion object {
        const val NAME = "sign_catalog.db"

        fun create(context: Context): CatalogDatabase =
            Room.databaseBuilder(context, CatalogDatabase::class.java, NAME)
                // No destructive fallback: the database holds the user's memos, so every
                // version step needs an explicit migration (a missing one fails loudly).
                .addMigrations(*MIGRATIONS)
                .build()

        /** Adds provenance columns. The catalog meta row is cleared so the next start re-imports the catalog. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `sign_entries` ADD COLUMN `sourceJson` TEXT")
                db.execSQL("ALTER TABLE `sign_entries` ADD COLUMN `processingJson` TEXT")
                db.execSQL("DELETE FROM `catalog_meta`")
            }
        }

        /** Adds the memos table; catalog tables are left untouched. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `memos` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`title` TEXT NOT NULL, `body` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, " +
                        "`updatedAtMillis` INTEGER NOT NULL)",
                )
            }
        }

        val MIGRATIONS = arrayOf(MIGRATION_1_2, MIGRATION_2_3)
    }
}
