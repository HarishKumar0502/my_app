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

@Entity(tableName = "action_log")
data class ActionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long = System.currentTimeMillis(),
    val message: String,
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
interface ActionLogDao {
    @Query("SELECT * FROM action_log ORDER BY at DESC LIMIT 200")
    fun observeRecent(): Flow<List<ActionLogEntity>>

    @Insert suspend fun insert(entry: ActionLogEntity)
    @Query("DELETE FROM action_log") suspend fun deleteAll()
}

@Database(entities = [TaskEntity::class, ActionLogEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tasks(): TaskDao
    abstract fun actionLog(): ActionLogDao

    companion object {
        @Volatile private var instance: AppDatabase? = null
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "mylife.db")
                .build().also { instance = it }
        }
    }
}
