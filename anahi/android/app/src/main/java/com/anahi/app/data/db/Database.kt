package com.anahi.app.data.db

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

/**
 * Almacén local genérico, espejo del servidor: una fila por registro de cada colección.
 * dirty = cambio local pendiente de subir. deleted = lápida para propagar borrados.
 */
@Entity(tableName = "records", primaryKeys = ["collection", "id"], indices = [Index("collection", "date"), Index("dirty")])
data class RecordEntity(
    val collection: String,
    val id: String,
    val date: String?,
    val data: String,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val dirty: Boolean = false,
)

@Dao
interface RecordDao {
    @Query("SELECT * FROM records WHERE collection = :c AND deleted = 0 ORDER BY date, updatedAt")
    fun observe(c: String): Flow<List<RecordEntity>>

    @Query("SELECT * FROM records WHERE collection = :c AND deleted = 0 AND date >= :from AND date <= :to ORDER BY date, updatedAt")
    fun observeRange(c: String, from: String, to: String): Flow<List<RecordEntity>>

    @Query("SELECT * FROM records WHERE collection = :c AND deleted = 0 ORDER BY date, updatedAt")
    suspend fun all(c: String): List<RecordEntity>

    @Query("SELECT * FROM records WHERE collection = :c AND deleted = 0 AND date >= :from AND date <= :to ORDER BY date, updatedAt")
    suspend fun range(c: String, from: String, to: String): List<RecordEntity>

    @Query("SELECT * FROM records WHERE collection = :c AND id = :id")
    suspend fun get(c: String, id: String): RecordEntity?

    @Query("SELECT * FROM records WHERE collection = :c AND id = :id AND deleted = 0")
    fun observeOne(c: String, id: String): Flow<RecordEntity?>

    @Upsert
    suspend fun upsert(r: RecordEntity)

    @Upsert
    suspend fun upsertAll(r: List<RecordEntity>)

    @Query("SELECT * FROM records WHERE dirty = 1 LIMIT :limit")
    suspend fun dirty(limit: Int = 500): List<RecordEntity>

    @Query("SELECT COUNT(*) FROM records WHERE dirty = 1")
    fun observeDirtyCount(): Flow<Int>

    @Query("UPDATE records SET dirty = 0 WHERE collection = :c AND id = :id AND updatedAt = :updatedAt")
    suspend fun markClean(c: String, id: String, updatedAt: Long)

    @Query("SELECT * FROM records WHERE deleted = 0")
    suspend fun everything(): List<RecordEntity>

    @Query("UPDATE records SET dirty = 1")
    suspend fun markAllDirty()

    @Query("DELETE FROM records")
    suspend fun clear()
}

@Database(entities = [RecordEntity::class], version = 1, exportSchema = true)
abstract class AnahiDatabase : RoomDatabase() {
    abstract fun records(): RecordDao

    companion object {
        fun build(ctx: Context, name: String? = "anahi.db"): AnahiDatabase =
            if (name == null) Room.inMemoryDatabaseBuilder(ctx, AnahiDatabase::class.java).allowMainThreadQueries().build()
            else Room.databaseBuilder(ctx, AnahiDatabase::class.java, name).build()
    }
}
