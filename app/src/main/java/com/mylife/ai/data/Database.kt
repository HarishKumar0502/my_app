package com.mylife.ai.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val category: String = "personal",
    val priority: String = "normal",
    /** Epoch millis, or null for "no due time". */
    val dueAt: Long? = null,
    /** none | daily | weekly */
    val repeat: String = "none",
    val completed: Boolean = false,
    val completedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * A note the user explicitly asked Friday to keep ("idha note pannu: ..."). Ordinary conversation is never stored.
 * source = "voice" or "call" (a note taken about a phone call).
 */
@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val source: String = "voice",
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY completed ASC, CASE WHEN dueAt IS NULL THEN 1 ELSE 0 END, dueAt ASC, createdAt DESC")
    fun observeAll(): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE completed = 0 AND dueAt BETWEEN :from AND :to ORDER BY dueAt")
    suspend fun openDueBetween(from: Long, to: Long): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE completed = 0 ORDER BY createdAt DESC")
    suspend fun openTasks(): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE completed = 0 AND title LIKE '%' || :query || '%' ORDER BY createdAt DESC")
    suspend fun searchOpen(query: String): List<TaskEntity>

    @Query("SELECT * FROM tasks WHERE title LIKE '%' || :query || '%' ORDER BY createdAt DESC")
    fun search(query: String): Flow<List<TaskEntity>>

    @Query("SELECT * FROM tasks WHERE id = :id")
    suspend fun byId(id: Long): TaskEntity?

    @Query("SELECT * FROM tasks WHERE completed = 0 AND dueAt IS NOT NULL AND dueAt > :now")
    suspend fun upcoming(now: Long): List<TaskEntity>

    @Insert suspend fun insert(task: TaskEntity): Long
    @Update suspend fun update(task: TaskEntity)
    @Delete suspend fun delete(task: TaskEntity)
    @Query("DELETE FROM tasks") suspend fun deleteAll()
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes ORDER BY createdAt DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun byId(id: Long): NoteEntity?

    @Insert suspend fun insert(note: NoteEntity): Long
    @Delete suspend fun delete(note: NoteEntity)
    @Query("DELETE FROM notes") suspend fun deleteAll()
}

@Database(entities = [TaskEntity::class, NoteEntity::class], version = 2, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tasks(): TaskDao
    abstract fun notes(): NoteDao

    companion object {
        @Volatile private var instance: AppDatabase? = null
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "mylife.db")
                .addMigrations(MIGRATION_1_2)
                .build().also { instance = it }
        }

        /**
         * v1 -> v2: drop the stored action log (it kept commands and AI answers on disk, which the privacy rules
         * forbid; the log now lives in memory only) and add explicit notes. Tasks and reminders are kept.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `action_log`")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`text` TEXT NOT NULL, `source` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
            }
        }
    }
}
