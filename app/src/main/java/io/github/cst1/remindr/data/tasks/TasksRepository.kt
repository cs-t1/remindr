package io.github.cst1.remindr.data.tasks

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

enum class TaskProvider(val authority: String, val packageName: String, val label: String, val read: String, val write: String) {
    OPEN_TASKS("org.dmfs.tasks", "org.dmfs.tasks", "OpenTasks", "org.dmfs.permission.READ_TASKS", "org.dmfs.permission.WRITE_TASKS"),
    TASKS_ORG("org.tasks.opentasks", "org.tasks", "Tasks.org", "org.tasks.permission.READ_TASKS", "org.tasks.permission.WRITE_TASKS"),
}

data class TaskList(val id: Long, val name: String, val color: Int, val account: String)

data class TaskItem(
    val id: Long,
    val instanceId: Long?,
    val listId: Long,
    val title: String,
    val notes: String?,
    val due: LocalDateTime?,
    val allDay: Boolean,
    val priority: Int,
    val listName: String,
    val color: Int,
    val recurring: Boolean,
    val uid: String? = null,
    val length: Int? = null,
) {
    val key: String get() = "t$id@${instanceId ?: 0}"
}

class TasksRepository(private val context: Context) {
    private val resolver get() = context.contentResolver

    fun provider(): TaskProvider? = TaskProvider.entries.firstOrNull {
        runCatching { context.packageManager.resolveContentProvider(it.authority, 0) }.getOrNull() != null
    }

    fun granted(p: TaskProvider): Boolean = listOf(p.read, p.write).all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun uri(p: TaskProvider, path: String): Uri = Uri.parse("content://${p.authority}/$path")

    fun changes(p: TaskProvider): Flow<Unit> = callbackFlow {
        trySend(Unit)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        val registered = granted(p) && runCatching { resolver.registerContentObserver(Uri.parse("content://${p.authority}"), true, observer) }.isSuccess
        awaitClose { if (registered) resolver.unregisterContentObserver(observer) }
    }

    suspend fun lists(p: TaskProvider): List<TaskList> = withContext(Dispatchers.IO) {
        if (!granted(p)) return@withContext emptyList()
        runCatching {
            resolver.query(uri(p, "tasklists"), arrayOf("_id", "list_name", "list_color", "account_name", "visible"), null, null, "list_name")?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        if (c.int("visible", 1) != 1) continue
                        add(TaskList(c.getLong(0), c.getString(1).orEmpty(), c.getInt(2), c.getString(3).orEmpty()))
                    }
                }
            }
        }.getOrNull().orEmpty()
    }

    suspend fun open(p: TaskProvider): List<TaskItem> = withContext(Dispatchers.IO) {
        if (!granted(p)) return@withContext emptyList()
        val lists = lists(p).associateBy { it.id }
        val instances = if (p == TaskProvider.OPEN_TASKS) runCatching { query(p, "instances", "distance_from_current = 0 AND is_closed = 0", lists) }.getOrNull() else null
        val found = instances ?: query(p, "tasks", "is_closed = 0 AND _deleted = 0", lists)
        if (found.none { it.uid == null }) return@withContext found
        val uids = runCatching {
            resolver.query(uri(p, "tasks"), arrayOf("_id", "_uid"), "is_closed = 0", null, null)?.use { c ->
                buildMap { while (c.moveToNext()) c.getString(1)?.let { put(c.getLong(0), it) } }
            }
        }.getOrNull().orEmpty()
        found.map { if (it.uid == null) it.copy(uid = uids[it.id] ?: "local-${p.name.lowercase()}-${it.id}") else it }
    }

    private fun query(p: TaskProvider, path: String, where: String, lists: Map<Long, TaskList>): List<TaskItem> =
        runCatching { query(p, path, where, lists, withUid = true) }.getOrElse { query(p, path, where, lists, withUid = false) }

    private fun query(p: TaskProvider, path: String, where: String, lists: Map<Long, TaskList>, withUid: Boolean): List<TaskItem> {
        val instances = path == "instances"
        val projection = buildList {
            add(if (instances) "task_id" else "_id")
            addAll(listOf("list_id", "title", "description", "due", "is_allday", "tz", "priority", "rrule", "parent_id"))
            if (instances) {
                add("_id")
                add("instance_due")
            }
            if (withUid) add("_uid")
        }.toTypedArray()
        return resolver.query(uri(p, path), projection, where, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val list = lists[c.getLong(1)] ?: continue
                    val allDay = c.int("is_allday", 0) == 1
                    val dueMs = (if (instances) c.longOrNull("instance_due") else null) ?: c.longOrNull("due")
                    add(
                        TaskItem(
                            id = c.getLong(0),
                            instanceId = if (instances) c.longOrNull("_id") else null,
                            listId = list.id,
                            title = c.getString(2)?.ifBlank { null } ?: "(No title)",
                            notes = io.github.cst1.remindr.domain.LengthMarker.write(c.getString(3), null).ifBlank { null },
                            due = dueMs?.let { toLocal(it, allDay, c.stringOrNull("tz")) },
                            allDay = allDay,
                            priority = c.int("priority", 0),
                            listName = list.name,
                            color = list.color,
                            recurring = !c.stringOrNull("rrule").isNullOrBlank(),
                            uid = c.stringOrNull("_uid"),
                            length = io.github.cst1.remindr.domain.LengthMarker.read(c.getString(3)),
                        ),
                    )
                }
            }
        }.orEmpty()
    }

    private fun toLocal(ms: Long, allDay: Boolean, tz: String?): LocalDateTime {
        val instant = Instant.ofEpochMilli(ms)
        if (allDay) return instant.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay()
        val zone = tz?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
        return instant.atZone(zone).withZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
    }

    private fun target(p: TaskProvider, t: TaskItem): Uri =
        t.instanceId?.let { ContentUris.withAppendedId(uri(p, "instances"), it) } ?: ContentUris.withAppendedId(uri(p, "tasks"), t.id)

    suspend fun complete(p: TaskProvider, t: TaskItem, done: Boolean): Boolean = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put("status", if (done) STATUS_COMPLETED else STATUS_NEEDS_ACTION)
            if (done) put("completed", System.currentTimeMillis()) else putNull("completed")
        }
        runCatching { resolver.update(target(p, t), values, null, null) > 0 }.getOrDefault(false)
    }

    suspend fun schedule(p: TaskProvider, t: TaskItem, due: LocalDateTime?, allDay: Boolean): Boolean = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            when {
                due == null -> {
                    putNull("due")
                    putNull("dtstart")
                }
                allDay -> {
                    put("due", due.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
                    put("is_allday", 1)
                    putNull("tz")
                    putNull("dtstart")
                }
                else -> {
                    val zone = ZoneId.systemDefault()
                    put("due", due.atZone(zone).toInstant().toEpochMilli())
                    put("is_allday", 0)
                    put("tz", zone.id)
                    putNull("dtstart")
                }
            }
        }
        runCatching { resolver.update(target(p, t), values, null, null) > 0 }.getOrDefault(false)
    }

    suspend fun setLength(p: TaskProvider, t: TaskItem, minutes: Int?): Boolean = withContext(Dispatchers.IO) {
        val uri = ContentUris.withAppendedId(uri(p, "tasks"), t.id)
        val current = runCatching { resolver.query(uri, arrayOf("description"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }.getOrNull()
        val values = ContentValues().apply { put("description", io.github.cst1.remindr.domain.LengthMarker.write(current, minutes).ifBlank { null }) }
        runCatching { resolver.update(uri, values, null, null) > 0 }.getOrDefault(false)
    }

        suspend fun add(p: TaskProvider, listId: Long, title: String, due: LocalDate?): Boolean = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put("list_id", listId)
            put("title", title)
            due?.let {
                put("due", it.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
                put("is_allday", 1)
            }
        }
        runCatching { resolver.insert(uri(p, "tasks"), values) != null }.getOrDefault(false)
    }

    private fun Cursor.index(name: String) = getColumnIndex(name).takeIf { it >= 0 }
    private fun Cursor.int(name: String, default: Int) = index(name)?.takeIf { !isNull(it) }?.let(::getInt) ?: default
    private fun Cursor.longOrNull(name: String) = index(name)?.takeIf { !isNull(it) }?.let(::getLong)
    private fun Cursor.stringOrNull(name: String) = index(name)?.takeIf { !isNull(it) }?.let(::getString)

    companion object {
        const val STATUS_NEEDS_ACTION = 0
        const val STATUS_COMPLETED = 2
    }
}
