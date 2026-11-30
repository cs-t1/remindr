package io.github.cst1.remindr.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String = "",
    val pinned: Boolean = false,
    val eventId: Long? = null,
    val reminderId: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(tableName = "reminders", indices = [Index("dueAt"), Index("done")])
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val dueAt: Long? = null,
    val allDay: Boolean = false,
    val durationMinutes: Int = 30,
    val energy: Int? = null,
    val repeat: String = "NONE",
    val done: Boolean = false,
    val doneAt: Long? = null,
    val location: String? = null,
    val tags: String = "",
    val createdAt: Long,
)

@Entity(tableName = "event_meta")
data class EventMetaEntity(
    @PrimaryKey val eventId: Long,
    val energy: Int? = null,
    val noteId: Long? = null,
    val travelMinutes: Int? = null,
)

@Entity(tableName = "sleep", indices = [Index(value = ["start"], unique = true)])
data class SleepEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val start: Long,
    val end: Long,
    val source: String,
)

@Entity(tableName = "check_ins", indices = [Index("at")])
data class CheckInEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val energy: Int,
    val note: String? = null,
)

@Entity(tableName = "title_categories")
data class TitleCategoryEntity(
    @PrimaryKey val titleKey: String,
    val category: String,
)

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY pinned DESC, updatedAt DESC")
    fun all(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE title LIKE '%' || :q || '%' OR body LIKE '%' || :q || '%' ORDER BY updatedAt DESC")
    fun search(q: String): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes WHERE id = :id")
    suspend fun get(id: Long): NoteEntity?

    @Query("SELECT * FROM notes WHERE eventId = :eventId LIMIT 1")
    suspend fun forEvent(eventId: Long): NoteEntity?

    @Query("SELECT * FROM notes WHERE reminderId = :reminderId LIMIT 1")
    suspend fun forReminder(reminderId: Long): NoteEntity?

    @Insert
    suspend fun insert(note: NoteEntity): Long

    @Update
    suspend fun update(note: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE done = 0 ORDER BY dueAt IS NULL, dueAt")
    fun open(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE done = 0 AND dueAt IS NOT NULL AND dueAt >= :from AND dueAt < :to ORDER BY dueAt")
    fun dueBetween(from: Long, to: Long): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminders WHERE done = 0 AND dueAt IS NOT NULL AND dueAt < :to ORDER BY dueAt")
    suspend fun openDueBefore(to: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE done = 0 AND dueAt IS NULL")
    suspend fun openUndated(): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE done = 0 AND dueAt IS NOT NULL AND dueAt > :now")
    suspend fun upcoming(now: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE done = 1 AND doneAt >= :since")
    suspend fun doneSince(since: Long): List<ReminderEntity>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun get(id: Long): ReminderEntity?

    @Insert
    suspend fun insert(r: ReminderEntity): Long

    @Update
    suspend fun update(r: ReminderEntity)

    @Query("DELETE FROM reminders WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface EventMetaDao {
    @Query("SELECT * FROM event_meta")
    fun all(): Flow<List<EventMetaEntity>>

    @Query("SELECT * FROM event_meta")
    suspend fun allOnce(): List<EventMetaEntity>

    @Query("SELECT * FROM event_meta WHERE eventId = :id")
    suspend fun get(id: Long): EventMetaEntity?

    @Upsert
    suspend fun upsert(meta: EventMetaEntity)
}

@Dao
interface CheckInDao {
    @Query("SELECT * FROM check_ins WHERE at >= :since ORDER BY at DESC")
    fun since(since: Long): Flow<List<CheckInEntity>>

    @Query("SELECT * FROM check_ins WHERE at >= :since ORDER BY at DESC")
    suspend fun sinceOnce(since: Long): List<CheckInEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(c: CheckInEntity): Long
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM title_categories")
    suspend fun all(): List<TitleCategoryEntity>

    @Upsert
    suspend fun upsert(items: List<TitleCategoryEntity>)
}

@Dao
interface SleepDao {
    @Query("SELECT * FROM sleep ORDER BY `end` DESC LIMIT :limit")
    suspend fun latest(limit: Int): List<SleepEntity>

    @Query("SELECT * FROM sleep ORDER BY `end` DESC LIMIT 1")
    fun latestFlow(): Flow<SleepEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(s: SleepEntity): Long
}

@Database(
    entities = [
        NoteEntity::class, ReminderEntity::class, EventMetaEntity::class, CheckInEntity::class, TitleCategoryEntity::class,
        SleepEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
abstract class RemindrDatabase : RoomDatabase() {
    abstract fun notes(): NoteDao
    abstract fun reminders(): ReminderDao
    abstract fun eventMeta(): EventMetaDao
    abstract fun checkIns(): CheckInDao
    abstract fun categories(): CategoryDao
    abstract fun sleep(): SleepDao

    companion object {
        fun build(context: Context): RemindrDatabase =
            Room.databaseBuilder(context, RemindrDatabase::class.java, "remindr.db").build()
    }
}
