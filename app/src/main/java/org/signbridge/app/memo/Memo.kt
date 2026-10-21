package org.signbridge.app.memo

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** A local text note. Saving text says nothing about whether a sign translation exists for it. */
data class Memo(
    val id: Long,
    val title: String,
    val body: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

/**
 * Stored in the same database as the catalog index, but never touched by catalog
 * imports: [org.signbridge.app.content.db.CatalogDao.replaceCatalog] only clears catalog tables.
 */
@Entity(tableName = "memos")
data class MemoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long,
)

@Dao
interface MemoDao {
    @Query("SELECT * FROM memos ORDER BY updatedAtMillis DESC, id DESC")
    fun observeAll(): Flow<List<MemoEntity>>

    @Query("SELECT * FROM memos WHERE id = :id")
    suspend fun get(id: Long): MemoEntity?

    @Insert
    suspend fun insert(memo: MemoEntity): Long

    @Query("UPDATE memos SET title = :title, body = :body, updatedAtMillis = :updatedAtMillis WHERE id = :id")
    suspend fun update(id: Long, title: String, body: String, updatedAtMillis: Long): Int

    @Query("DELETE FROM memos WHERE id = :id")
    suspend fun delete(id: Long): Int
}

/** Replaceable memo storage. Local only: no accounts, sync or audio. */
interface MemoRepository {
    val memos: Flow<List<Memo>>
    suspend fun get(id: Long): Memo?

    /** Returns the new memo's ID. */
    suspend fun create(title: String, body: String): Long
    suspend fun update(id: Long, title: String, body: String)
    suspend fun delete(id: Long)
}

class RoomMemoRepository(
    private val dao: MemoDao,
    private val io: CoroutineDispatcher,
    private val clock: () -> Long = System::currentTimeMillis,
) : MemoRepository {

    override val memos: Flow<List<Memo>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    override suspend fun get(id: Long): Memo? = withContext(io) { dao.get(id)?.toDomain() }

    override suspend fun create(title: String, body: String): Long = withContext(io) {
        val now = clock()
        dao.insert(MemoEntity(title = title, body = body, createdAtMillis = now, updatedAtMillis = now))
    }

    override suspend fun update(id: Long, title: String, body: String) {
        withContext(io) { dao.update(id, title, body, clock()) }
    }

    override suspend fun delete(id: Long) {
        withContext(io) { dao.delete(id) }
    }
}

private fun MemoEntity.toDomain() = Memo(id, title, body, createdAtMillis, updatedAtMillis)
