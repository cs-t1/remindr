package io.github.cst1.remindr.data.calendar

import io.github.cst1.remindr.domain.EnergyMarker
import io.github.cst1.remindr.domain.MeetLink
import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.ExtendedProperties
import android.provider.CalendarContract.Instances
import androidx.core.content.ContextCompat
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.Repeat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

data class CalendarInfo(
    val id: Long,
    val name: String,
    val account: String,
    val accountType: String,
    val color: Int,
    val writable: Boolean,
    val visible: Boolean,
)

data class CalendarEvent(
    val eventId: Long,
    val calendarId: Long,
    val title: String,
    val begin: Instant,
    val end: Instant,
    val allDay: Boolean,
    val location: String?,
    val description: String?,
    val color: Int,
    val calendarName: String,
    val energy: Energy?,
    val recurring: Boolean = false,
    val writable: Boolean = false,
    val selfStatus: Int = CalendarContract.Attendees.ATTENDEE_STATUS_NONE,
    val organizer: String? = null,
    val owner: String? = null,
    val guests: Boolean = false,
    val synced: Boolean = false,
) {
    val movable: Boolean get() = writable && !recurring && !allDay
    val invited: Boolean
        get() = selfStatus != CalendarContract.Attendees.ATTENDEE_STATUS_NONE && !organizer.isNullOrBlank() && !organizer.equals(owner, ignoreCase = true)
    val declined: Boolean get() = invited && selfStatus == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED
    val meetLink: String? get() = MeetLink.find(location, description, title)
}

data class NewEvent(
    val calendarId: Long,
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val location: String? = null,
    val description: String? = null,
    val repeat: Repeat = Repeat.NONE,
    val energy: Energy? = null,
    val alertMinutes: Int? = 10,
)

class CalendarRepository(private val context: Context) {
    private val resolver get() = context.contentResolver

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun changes(): Flow<Unit> = callbackFlow {
        trySend(Unit)
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        if (hasPermission()) resolver.registerContentObserver(CalendarContract.CONTENT_URI, true, observer)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }

    suspend fun calendars(): List<CalendarInfo> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()
        val projection = arrayOf(
            Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE,
            Calendars.CALENDAR_COLOR, Calendars.CALENDAR_ACCESS_LEVEL, Calendars.VISIBLE,
        )
        resolver.query(Calendars.CONTENT_URI, projection, null, null, Calendars.ACCOUNT_NAME)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        CalendarInfo(
                            id = c.getLong(0),
                            name = c.getString(1) ?: "",
                            account = c.getString(2) ?: "",
                            accountType = c.getString(3) ?: "",
                            color = c.getInt(4),
                            writable = c.getInt(5) >= Calendars.CAL_ACCESS_CONTRIBUTOR,
                            visible = c.getInt(6) == 1,
                        ),
                    )
                }
            }
        } ?: emptyList()
    }

    suspend fun requestSync() = withContext(Dispatchers.IO) {
        calendars().map { it.account to it.accountType }.distinct()
            .filter { (name, type) -> name.isNotBlank() && type != CalendarContract.ACCOUNT_TYPE_LOCAL }
            .forEach { (name, type) ->
                val extras = android.os.Bundle().apply {
                    putBoolean(android.content.ContentResolver.SYNC_EXTRAS_MANUAL, true)
                    putBoolean(android.content.ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
                }
                runCatching { android.content.ContentResolver.requestSync(android.accounts.Account(name, type), CalendarContract.AUTHORITY, extras) }
            }
    }

    suspend fun resolve(name: String?, tags: List<String> = emptyList(), fallback: Long? = null): Long? {
        val writable = calendars().filter { it.writable && it.visible }
        if (writable.isEmpty()) return null
        fun match(q: String) = writable.firstOrNull { it.name.equals(q, true) }
            ?: writable.firstOrNull { it.name.contains(q, true) || q.contains(it.name, true) }
        name?.trim()?.takeIf { it.isNotEmpty() }?.let { q -> match(q)?.let { return it.id } }
        tags.forEach { t -> match(t)?.let { return it.id } }
        fallback?.let { id -> writable.firstOrNull { it.id == id }?.let { return it.id } }
        return (writable.firstOrNull { it.name.equals(it.account, true) } ?: writable.first()).id
    }

    suspend fun writableNames(): List<String> = calendars().filter { it.writable && it.visible }.map { it.name }.distinct()

    suspend fun instances(from: Instant, to: Instant): List<CalendarEvent> = withContext(Dispatchers.IO) {
        if (!hasPermission()) return@withContext emptyList()
        val uri = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from.toEpochMilli())
            ContentUris.appendId(it, to.toEpochMilli())
        }.build()
        val projection = arrayOf(
            Instances.EVENT_ID, Instances.CALENDAR_ID, Instances.TITLE, Instances.BEGIN, Instances.END,
            Instances.ALL_DAY, Instances.EVENT_LOCATION, Instances.DESCRIPTION, Instances.DISPLAY_COLOR,
            Instances.CALENDAR_DISPLAY_NAME, Instances.VISIBLE, Instances.RRULE, Instances.CALENDAR_ACCESS_LEVEL,
            Instances.SELF_ATTENDEE_STATUS, Instances.ORGANIZER, Instances.OWNER_ACCOUNT,
        )
        val events = resolver.query(uri, projection, null, null, "${Instances.BEGIN} ASC")?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    if (c.getInt(10) != 1) continue
                    val allDay = c.getInt(5) == 1
                    val description = c.getString(7)
                    add(
                        CalendarEvent(
                            eventId = c.getLong(0),
                            calendarId = c.getLong(1),
                            title = c.getString(2)?.ifBlank { null } ?: "(No title)",
                            begin = Instant.ofEpochMilli(c.getLong(3)).let { if (allDay) utcDayToLocal(it) else it },
                            end = Instant.ofEpochMilli(c.getLong(4)).let { if (allDay) utcDayToLocal(it) else it },
                            allDay = allDay,
                            location = c.getString(6)?.ifBlank { null },
                            description = description,
                            color = c.getInt(8),
                            calendarName = c.getString(9) ?: "",
                            energy = EnergyMarker.read(description),
                            recurring = !c.getString(11).isNullOrBlank(),
                            writable = c.getInt(12) >= Calendars.CAL_ACCESS_CONTRIBUTOR,
                            selfStatus = c.getInt(13),
                            organizer = c.getString(14),
                            owner = c.getString(15),
                        ),
                    )
                }
            }
        } ?: emptyList()
        val props = energyProperties(events.map { it.eventId }.distinct())
        val withGuests = eventsWithGuests(events)
        val synced = syncedSeries(events)
        events.map { e ->
            (props[e.eventId]?.let { e.copy(energy = it) } ?: e).copy(guests = e.eventId in withGuests, synced = e.eventId in synced)
        }
    }

    private fun syncedSeries(events: List<CalendarEvent>): Set<Long> {
        val ids = events.filter { it.recurring }.map { it.eventId }.distinct()
        if (ids.isEmpty()) return emptySet()
        val out = HashSet<Long>()
        ids.chunked(400).forEach { chunk ->
            runCatching {
                resolver.query(
                    Events.CONTENT_URI, arrayOf(Events._ID, Events._SYNC_ID),
                    "${Events._ID} IN (${chunk.joinToString(",")})", null, null,
                )?.use { c -> while (c.moveToNext()) if (!c.getString(1).isNullOrBlank()) out += c.getLong(0) }
            }
        }
        return out
    }

    private fun eventsWithGuests(events: List<CalendarEvent>): Set<Long> {
        val ids = events.filter { !it.allDay }.map { it.eventId }.distinct()
        if (ids.isEmpty()) return emptySet()
        val owners = events.associate { it.eventId to it.owner.orEmpty().lowercase() }
        val out = HashSet<Long>()
        ids.chunked(400).forEach { chunk ->
            runCatching {
                resolver.query(
                    CalendarContract.Attendees.CONTENT_URI,
                    arrayOf(CalendarContract.Attendees.EVENT_ID, CalendarContract.Attendees.ATTENDEE_EMAIL),
                    "${CalendarContract.Attendees.EVENT_ID} IN (${chunk.joinToString(",")})",
                    null, null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val email = c.getString(1).orEmpty().lowercase()
                        if (email.isNotBlank() && email != owners[id]) out += id
                    }
                }
            }
        }
        return out
    }

    private fun energyProperties(ids: List<Long>): Map<Long, Energy> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<Long, Energy>()
        ids.chunked(400).forEach { chunk ->
            resolver.query(
                ExtendedProperties.CONTENT_URI,
                arrayOf(ExtendedProperties.EVENT_ID, ExtendedProperties.VALUE),
                "${ExtendedProperties.NAME} = ? AND ${ExtendedProperties.EVENT_ID} IN (${chunk.joinToString(",")})",
                arrayOf(EnergyMarker.PROPERTY),
                null,
            )?.use { c ->
                while (c.moveToNext()) {
                    c.getString(1)?.toIntOrNull()?.let { out[c.getLong(0)] = Energy.of(it) }
                }
            }
        }
        return out
    }

    private fun utcDayToLocal(utc: Instant): Instant {
        val d = utc.atZone(ZoneId.of("UTC")).toLocalDate()
        return d.atStartOfDay(ZoneId.systemDefault()).toInstant()
    }

    suspend fun insert(event: NewEvent): Long = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val values = ContentValues().apply {
            put(Events.CALENDAR_ID, event.calendarId)
            put(Events.TITLE, event.title)
            put(Events.DESCRIPTION, EnergyMarker.write(event.description, event.energy))
            event.location?.let { put(Events.EVENT_LOCATION, it) }
            if (event.allDay) {
                val utc = ZoneId.of("UTC")
                put(Events.DTSTART, event.start.toLocalDate().atStartOfDay(utc).toInstant().toEpochMilli())
                put(Events.ALL_DAY, 1)
                put(Events.EVENT_TIMEZONE, "UTC")
                if (event.repeat == Repeat.NONE) {
                    put(Events.DTEND, event.end.toLocalDate().atStartOfDay(utc).toInstant().toEpochMilli())
                } else {
                    put(Events.DURATION, "P1D")
                }
            } else {
                put(Events.DTSTART, event.start.atZone(zone).toInstant().toEpochMilli())
                put(Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
                if (event.repeat == Repeat.NONE) {
                    put(Events.DTEND, event.end.atZone(zone).toInstant().toEpochMilli())
                } else {
                    val minutes = java.time.Duration.between(event.start, event.end).toMinutes()
                    put(Events.DURATION, "PT${minutes}M")
                }
            }
            event.repeat.rrule()?.let { put(Events.RRULE, it) }
            put(Events.HAS_ALARM, if (event.alertMinutes != null) 1 else 0)
        }
        val uri = resolver.insert(Events.CONTENT_URI, values) ?: error("Calendar refused the event")
        val id = ContentUris.parseId(uri)
        event.alertMinutes?.let { minutes ->
            resolver.insert(
                CalendarContract.Reminders.CONTENT_URI,
                ContentValues().apply {
                    put(CalendarContract.Reminders.EVENT_ID, id)
                    put(CalendarContract.Reminders.MINUTES, minutes)
                    put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
                },
            )
        }
        id
    }

    suspend fun setEnergy(eventId: Long, energy: Energy?) = withContext(Dispatchers.IO) {
        val current = resolver.query(
            ContentUris.withAppendedId(Events.CONTENT_URI, eventId), arrayOf(Events.DESCRIPTION), null, null, null,
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
        resolver.update(
            ContentUris.withAppendedId(Events.CONTENT_URI, eventId),
            ContentValues().apply { put(Events.DESCRIPTION, EnergyMarker.write(current, energy)) },
            null, null,
        )
    }

    suspend fun setFlex(eventId: Long, flex: io.github.cst1.remindr.domain.Flex?) = withContext(Dispatchers.IO) {
        val current = resolver.query(
            ContentUris.withAppendedId(Events.CONTENT_URI, eventId), arrayOf(Events.DESCRIPTION), null, null, null,
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
        resolver.update(
            ContentUris.withAppendedId(Events.CONTENT_URI, eventId),
            ContentValues().apply { put(Events.DESCRIPTION, io.github.cst1.remindr.domain.FlexMarker.write(current, flex)) },
            null, null,
        )
    }

    suspend fun group(eventId: Long): io.github.cst1.remindr.domain.GroupTag? = withContext(Dispatchers.IO) {
        resolver.query(ContentUris.withAppendedId(Events.CONTENT_URI, eventId), arrayOf(Events.DESCRIPTION), null, null, null)
            ?.use { if (it.moveToFirst()) io.github.cst1.remindr.domain.GroupMarker.read(it.getString(0)) else null }
    }

    suspend fun setGroup(eventId: Long, tag: io.github.cst1.remindr.domain.GroupTag?) = withContext(Dispatchers.IO) {
        val current = resolver.query(
            ContentUris.withAppendedId(Events.CONTENT_URI, eventId), arrayOf(Events.DESCRIPTION), null, null, null,
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
        resolver.update(
            ContentUris.withAppendedId(Events.CONTENT_URI, eventId),
            ContentValues().apply { put(Events.DESCRIPTION, io.github.cst1.remindr.domain.GroupMarker.write(current, tag)) },
            null, null,
        )
    }

    suspend fun moveOccurrence(eventId: Long, originalBegin: Instant, start: LocalDateTime, end: LocalDateTime): Long? = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val uri = runCatching {
            resolver.insert(
                ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, eventId),
                ContentValues().apply {
                    put(Events.ORIGINAL_INSTANCE_TIME, originalBegin.toEpochMilli())
                    put(Events.DTSTART, start.atZone(zone).toInstant().toEpochMilli())
                    put(Events.DURATION, "P${java.time.Duration.between(start, end).seconds}S")
                },
            )
        }.onFailure { android.util.Log.w("remindr", "moveOccurrence", it) }.getOrNull()
        uri?.let { ContentUris.parseId(it) }
    }

    suspend fun updateTitle(eventId: Long, title: String): Boolean = withContext(Dispatchers.IO) {
        resolver.update(
            ContentUris.withAppendedId(Events.CONTENT_URI, eventId),
            ContentValues().apply { put(Events.TITLE, title) },
            null, null,
        ) > 0
    }

    suspend fun move(eventId: Long, start: LocalDateTime, end: LocalDateTime) = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val uri = ContentUris.withAppendedId(Events.CONTENT_URI, eventId)
        val description = resolver.query(uri, arrayOf(Events.DESCRIPTION), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        val tag = io.github.cst1.remindr.domain.TaskMarker.read(description)
        resolver.update(
            uri,
            ContentValues().apply {
                put(Events.DTSTART, start.atZone(zone).toInstant().toEpochMilli())
                put(Events.DTEND, end.atZone(zone).toInstant().toEpochMilli())
                if (tag?.auto == true) put(Events.DESCRIPTION, io.github.cst1.remindr.domain.TaskMarker.write(description, tag.copy(auto = false)))
            },
            null, null,
        )
    }

    suspend fun respond(event: CalendarEvent, status: Int): Boolean = withContext(Dispatchers.IO) {
        val owner = event.owner ?: return@withContext false
        runCatching {
            resolver.update(
                CalendarContract.Attendees.CONTENT_URI,
                ContentValues().apply { put(CalendarContract.Attendees.ATTENDEE_STATUS, status) },
                "${CalendarContract.Attendees.EVENT_ID} = ? AND LOWER(${CalendarContract.Attendees.ATTENDEE_EMAIL}) = LOWER(?)",
                arrayOf(event.eventId.toString(), owner),
            ) > 0
        }.getOrDefault(false)
    }

    suspend fun delete(eventId: Long) = withContext(Dispatchers.IO) {
        resolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI, eventId), null, null)
    }
}
