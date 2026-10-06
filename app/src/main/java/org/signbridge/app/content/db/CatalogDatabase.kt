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
    entities = [SignEntryEntity::class, SignAliasEntity::class, CatalogMetaEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class CatalogDatabase : RoomDatabase() {
    abstract fun catalogDao(): CatalogDao

    companion object {
        fun create(context: Context): CatalogDatabase =
            Room.databaseBuilder(context, CatalogDatabase::class.java, "sign_catalog.db")
                // The database is a local index of catalog.json and is rebuilt on import,
                // so a schema change can safely drop and re-import instead of migrating.
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
