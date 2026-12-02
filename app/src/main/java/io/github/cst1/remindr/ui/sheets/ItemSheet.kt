package io.github.cst1.remindr.ui.sheets

import android.content.ContentUris
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.container
import io.github.cst1.remindr.data.db.NoteEntity
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.EnergyModel
import io.github.cst1.remindr.domain.Repeat
import io.github.cst1.remindr.ui.AgendaItem
import io.github.cst1.remindr.ui.common.EnergyPicker
import io.github.cst1.remindr.ui.common.VSpace
import io.github.cst1.remindr.ui.common.describe
import io.github.cst1.remindr.ui.common.timeFormat
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

@Composable
fun ItemSheet(item: AgendaItem, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (item) {
                is AgendaItem.Reminder -> ReminderEditor(item, onDismiss)
                is AgendaItem.Event -> EventDetail(item, onDismiss)
            }
        }
    }
}

@Composable
private fun ReminderEditor(item: AgendaItem.Reminder, onDone: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val zone = ZoneId.systemDefault()
    var r by remember { mutableStateOf(item.reminder) }
    var pickDate by remember { mutableStateOf(false) }
    var pickTime by remember { mutableStateOf(false) }
    var repeatMenu by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<NoteEntity?>(null) }
    var noteText by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf<List<io.github.cst1.remindr.data.db.ReminderEntity>>(emptyList()) }
    var proposed by remember { mutableStateOf<List<io.github.cst1.remindr.ai.SmartService.Step>?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var workHours by remember { mutableStateOf(2) }
    LaunchedEffect(r.id) {
        note = c.db.notes().forReminder(r.id)
        noteText = note?.body.orEmpty()
        steps = c.reminders.children(r.id)
    }
    val due = r.dueAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }

    OutlinedTextField(r.title, { r = r.copy(title = it) }, Modifier.fillMaxWidth(), label = { Text("Reminder") }, shape = MaterialTheme.shapes.medium)
    Text("Energy", style = MaterialTheme.typography.labelLarge)
    EnergyPicker(Energy.ofOrNull(r.energy), { r = r.copy(energy = it?.value) }, Modifier.fillMaxWidth())
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { pickDate = true }) { Text(due?.let { describe(it, null, true) } ?: "Add date") }
        if (due != null) OutlinedButton(onClick = { pickTime = true }) { Text(if (r.allDay) "Add time" else due.format(timeFormat)) }
        Column {
            OutlinedButton(onClick = { repeatMenu = true }) { Text(Repeat.valueOf(r.repeat).label) }
            DropdownMenu(repeatMenu, { repeatMenu = false }) {
                Repeat.entries.forEach { rep -> DropdownMenuItem(text = { Text(rep.label) }, onClick = { r = r.copy(repeat = rep.name); repeatMenu = false }) }
            }
        }
    }
    val openFocus = io.github.cst1.remindr.ui.focus.LocalOpenFocus.current
    Button(onClick = {
        scope.launch {
            c.actions.saveReminder(r)
            val minutes = io.github.cst1.remindr.domain.Reality.padded(r.durationMinutes, c.focus.overrunFactor())
            c.focus.start(r.title, "r${r.id}", minutes, Energy.ofOrNull(r.energy))
            onDone()
            openFocus()
        }
    }) { Text("Focus on this now") }
    FilledTonalButton(onClick = {
        scope.launch {
            val slot = findSlot(c, Energy.ofOrNull(r.energy) ?: Energy.MEDIUM, io.github.cst1.remindr.domain.Reality.padded(r.durationMinutes, c.focus.overrunFactor()))
            if (slot != null) r = r.copy(dueAt = slot.atZone(zone).toInstant().toEpochMilli(), allDay = false)
        }
    }) {
        Icon(Icons.Rounded.AutoAwesome, null)
        Text("  Find a slot that fits my energy")
    }
    if (steps.isNotEmpty()) {
        Text("Steps · ${steps.count { it.done }}/${steps.size}", style = MaterialTheme.typography.labelLarge)
        steps.forEach { st ->
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                io.github.cst1.remindr.ui.common.CheckCircle(st.done) {
                    scope.launch {
                        if (st.done) c.actions.reopenReminder(st.id) else c.actions.completeReminder(st.id)
                        steps = c.reminders.children(r.id)
                    }
                }
                Text("  ${st.title}", style = MaterialTheme.typography.bodyMedium)
                Text("  ${st.durationMinutes} min", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = !busy, onClick = {
            scope.launch {
                busy = true
                proposed = c.smart.chunk(c.settings.current(), r.title, noteText)
                if (proposed == null) info = "Connect Hermes to break tasks down."
                busy = false
            }
        }) { Text(if (busy) "Thinking…" else "Break it down") }
    }
    if (due != null) {
        Text("Work needed before it's due", style = MaterialTheme.typography.labelLarge)
        val options = listOf(1, 2, 4, 8)
        io.github.cst1.remindr.ui.common.ChoiceRow(options.map { "$it h" }, options.indexOf(workHours), { workHours = options[it] })
        FilledTonalButton(onClick = {
            scope.launch {
                c.actions.saveReminder(r)
                val n = c.actions.spread(r, workHours * 60)
                info = if (n == 0) "No free slots left before it's due." else "Planned $n work sessions in your calendar."
            }
        }) { Text("Spread work sessions before the due date") }
    }
    info?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
    OutlinedTextField(noteText, { noteText = it }, Modifier.fillMaxWidth(), label = { Text("Note") }, minLines = 3, shape = MaterialTheme.shapes.medium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            scope.launch {
                c.actions.saveReminder(r)
                saveNote(c, note, noteText, r.title, reminderId = r.id)
                onDone()
            }
        }) { Text("Save") }
        FilledTonalButton(onClick = { scope.launch { c.actions.saveReminder(r); c.actions.completeReminder(r.id); onDone() } }) { Text("Done") }
        TextButton(onClick = { scope.launch { c.actions.deleteReminder(r.id); onDone() } }) {
            Icon(Icons.Rounded.Delete, null); Text(" Delete")
        }
    }

    proposed?.let { list ->
        AlertDialog(
            onDismissRequest = { proposed = null },
            title = { Text("Smaller steps") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    list.forEachIndexed { i, st -> Text("${i + 1}. ${st.title} · ${st.minutes} min${st.energy?.let { " ${it.emoji}" } ?: ""}") }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        c.actions.saveReminder(r)
                        val ids = c.actions.addSteps(r, list)
                        ids.firstOrNull()?.let { c.actions.scheduleFirstStep(it) }
                        steps = c.reminders.children(r.id)
                        info = "Added ${ids.size} steps; the first one is scheduled."
                        proposed = null
                    }
                }) { Text("Add, schedule step 1") }
            },
            dismissButton = {
                TextButton(onClick = {
                    scope.launch {
                        c.actions.saveReminder(r)
                        c.actions.addSteps(r, list)
                        steps = c.reminders.children(r.id)
                        proposed = null
                    }
                }) { Text("Just add") }
            },
        )
    }
    if (pickDate) {
        val dp = rememberDatePickerState(initialSelectedDateMillis = (due?.toLocalDate() ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    dp.selectedDateMillis?.let { ms ->
                        val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        val t = if (r.allDay || due == null) LocalTime.of(9, 0) else due.toLocalTime()
                        r = r.copy(dueAt = d.atTime(t).atZone(zone).toInstant().toEpochMilli(), allDay = due == null || r.allDay)
                    }
                    pickDate = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { r = r.copy(dueAt = null); pickDate = false }) { Text("No date") } },
        ) { DatePicker(dp) }
    }
    if (pickTime && due != null) {
        val tp = rememberTimePickerState(initialHour = due.hour, initialMinute = due.minute)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            confirmButton = {
                TextButton(onClick = {
                    r = r.copy(dueAt = due.toLocalDate().atTime(tp.hour, tp.minute).atZone(zone).toInstant().toEpochMilli(), allDay = false)
                    pickTime = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { pickTime = false }) { Text("Cancel") } },
            text = { TimePicker(tp) },
        )
    }
}

@Composable
private fun EventDetail(item: AgendaItem.Event, onDone: () -> Unit) {
    val c = LocalContext.current.container
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val e = item.event
    var energy by remember { mutableStateOf(e.energy) }
    var note by remember { mutableStateOf<NoteEntity?>(null) }
    var noteText by remember { mutableStateOf("") }
    LaunchedEffect(e.eventId) {
        note = c.db.notes().forEvent(e.eventId)
        noteText = note?.body.orEmpty()
    }

    Row(verticalAlignment = androidx.compose.ui.Alignment.Top) {
        Text(e.title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        item.meet?.let { link ->
            androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
            io.github.cst1.remindr.ui.common.JoinButton(link, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary)
        }
    }
    Text(
        listOfNotNull(
            if (e.allDay) describe(item.start, null, true) else describe(item.start, item.end, false),
            e.location,
            e.calendarName,
        ).joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    e.description?.let { d ->
        val clean = io.github.cst1.remindr.domain.MeetLink.stripInvite(io.github.cst1.remindr.domain.GroupMarker.write(io.github.cst1.remindr.domain.FlexMarker.write(io.github.cst1.remindr.domain.EnergyMarker.write(d, null), null), null))
        if (!clean.isNullOrBlank()) Text(clean, style = MaterialTheme.typography.bodyMedium)
    }
    if (e.invited) {
        val replies = listOf(
            CalendarContract.Attendees.ATTENDEE_STATUS_ACCEPTED,
            CalendarContract.Attendees.ATTENDEE_STATUS_TENTATIVE,
            CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED,
        )
        var status by remember { mutableStateOf(e.selfStatus) }
        var failed by remember { mutableStateOf(false) }
        Text("Your reply", style = MaterialTheme.typography.labelLarge)
        io.github.cst1.remindr.ui.common.ChoiceRow(listOf("Going", "Maybe", "Not going"), replies.indexOf(status), { i ->
            scope.launch {
                val ok = c.calendar.respond(e, replies[i])
                failed = !ok
                if (ok) {
                    status = replies[i]
                    c.nextUp.refresh()
                }
            }
        })
        when {
            failed -> Text("Couldn't save your reply. This calendar may not let remindr change it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            e.recurring -> Text("Your reply applies to every occurrence.", style = MaterialTheme.typography.bodySmall)
        }
    }
    Text("Energy", style = MaterialTheme.typography.labelLarge)
    EnergyPicker(energy, { new ->
        energy = new
        if (e.writable) scope.launch { c.calendar.setEnergy(e.eventId, new) }
    }, Modifier.fillMaxWidth())
    if (!e.writable) Text("This calendar is read-only, so the energy tag stays on this phone.", style = MaterialTheme.typography.bodySmall)
    if (!e.allDay) {
        var marker by remember { mutableStateOf(io.github.cst1.remindr.domain.FlexMarker.read(e.description)) }
        val desc = io.github.cst1.remindr.domain.FlexMarker.write(e.description, marker)
        val rule = io.github.cst1.remindr.domain.FlexRules.classify(
            e.title, desc, item.start, item.end, item.start.toLocalDate(), LocalDateTime.now(),
            recurring = e.recurring, withPeople = e.guests || e.invited, call = item.meet != null, readOnly = !e.writable, canSplit = e.synced,
        )
        Text("When you drag things around", style = MaterialTheme.typography.labelLarge)
        if (!rule.locked && rule.flex != io.github.cst1.remindr.domain.Flex.ATTACHED) {
            val kinds = listOf(null, io.github.cst1.remindr.domain.Flex.FIXED, io.github.cst1.remindr.domain.Flex.FLEXIBLE, io.github.cst1.remindr.domain.Flex.FREE, io.github.cst1.remindr.domain.Flex.BACKGROUND)
            io.github.cst1.remindr.ui.common.ChoiceRow(listOf("Auto", "Fixed", "Flex", "Free", "Behind"), kinds.indexOf(marker), { i ->
                marker = kinds[i]
                scope.launch { c.calendar.setFlex(e.eventId, kinds[i]) }
            }, compact = true)
        }
        Text(
            (if (rule.locked) "Always fixed: " + rule.why.replaceFirstChar { it.uppercase() } else io.github.cst1.remindr.domain.FlexRules.describe(rule)) + "." +
                if (e.recurring && !rule.locked && marker != null) " Applies to every occurrence." else "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val group = io.github.cst1.remindr.domain.GroupMarker.read(e.description)
        if (group?.secondary != true && e.writable && !e.recurring && !rule.locked && item.end.isAfter(LocalDateTime.now())) {
            var busy by remember { mutableStateOf(false) }
            if (group == null) {
                OutlinedButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        val minutes = c.db.eventMeta().get(e.eventId)?.travelMinutes?.takeIf { it > 0 } ?: c.settings.current().commute.defaultMinutes
                        val id = io.github.cst1.remindr.domain.GroupMarker.newId()
                        val tag = io.github.cst1.remindr.domain.GroupTag(id, secondary = true)
                        val notes = io.github.cst1.remindr.domain.GroupMarker.write(io.github.cst1.remindr.domain.EnergyMarker.write(null, io.github.cst1.remindr.domain.Energy.LOW), tag)
                        c.calendar.setGroup(e.eventId, io.github.cst1.remindr.domain.GroupTag(id, secondary = false))
                        c.calendar.insert(io.github.cst1.remindr.data.calendar.NewEvent(e.calendarId, "Travel to ${e.title}", item.start.minusMinutes(minutes.toLong()), item.start, false, description = notes, alertMinutes = 0))
                        c.calendar.insert(io.github.cst1.remindr.data.calendar.NewEvent(e.calendarId, "Travel back from ${e.title}", item.end, item.end.plusMinutes(minutes.toLong()), false, description = notes, alertMinutes = null))
                        c.nextUp.refresh()
                        c.refreshWidgets()
                        onDone()
                    }
                }) { Text("Add travel before and after") }
                Text("They follow this event when you move or resize it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                OutlinedButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        val zone = java.time.ZoneId.systemDefault()
                        c.calendar.instances(item.start.minusHours(12).atZone(zone).toInstant(), item.end.plusHours(12).atZone(zone).toInstant())
                            .filter { io.github.cst1.remindr.domain.GroupMarker.read(it.description) == io.github.cst1.remindr.domain.GroupTag(group.id, secondary = true) }
                            .forEach { c.calendar.delete(it.eventId) }
                        c.calendar.setGroup(e.eventId, null)
                        c.nextUp.refresh()
                        c.refreshWidgets()
                        onDone()
                    }
                }) { Text("Remove travel") }
            }
        }
    }
    if (!e.allDay) {
        Text("Duplicate", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Same time" to 0L, "Tomorrow" to 1L, "Next week" to 7L).forEach { (label, days) ->
                androidx.compose.material3.AssistChip(onClick = {
                    scope.launch {
                        val notes = io.github.cst1.remindr.domain.GroupMarker.write(
                            io.github.cst1.remindr.domain.TaskMarker.read(e.description)?.let { io.github.cst1.remindr.domain.TaskMarker.write(e.description, it.copy(auto = false)) } ?: e.description,
                            null,
                        ).ifBlank { null }
                        val calendar = if (e.writable) e.calendarId else c.calendar.resolve(null, emptyList(), c.settings.current().defaultCalendarId)
                        if (calendar != null) {
                            c.calendar.insert(
                                io.github.cst1.remindr.data.calendar.NewEvent(calendar, e.title, item.start.plusDays(days), item.end.plusDays(days), false, location = e.location, description = notes, energy = e.energy),
                            )
                            c.nextUp.refresh()
                            c.refreshWidgets()
                        }
                        onDone()
                    }
                }, label = { Text(label) })
            }
        }
    }
    if (!e.allDay && item.end.isAfter(LocalDateTime.now())) {
        val openFocus = io.github.cst1.remindr.ui.focus.LocalOpenFocus.current
        FilledTonalButton(onClick = {
            scope.launch {
                val from = maxOf(LocalDateTime.now(), item.start)
                val minutes = java.time.Duration.between(from, item.end).toMinutes().toInt().coerceAtLeast(5)
                c.focus.start(e.title, "e${e.eventId}", minutes, energy)
                onDone()
                openFocus()
            }
        }) { Text("Focus mode for this event") }
    }
    OutlinedTextField(noteText, { noteText = it }, Modifier.fillMaxWidth(), label = { Text("Note") }, minLines = 3, shape = MaterialTheme.shapes.medium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            scope.launch {
                saveNote(c, note, noteText, e.title, eventId = e.eventId)
                if (!e.writable) {
                    val meta = c.db.eventMeta().get(e.eventId) ?: io.github.cst1.remindr.data.db.EventMetaEntity(e.eventId)
                    c.db.eventMeta().upsert(meta.copy(energy = energy?.value))
                }
                onDone()
            }
        }) { Text("Save") }
        OutlinedButton(onClick = {
            context.startActivity(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, e.eventId)))
        }) { Icon(Icons.Rounded.OpenInNew, null); Text(" Calendar") }
        if (e.writable) {
            TextButton(onClick = { scope.launch { c.calendar.delete(e.eventId); onDone() } }) { Icon(Icons.Rounded.Delete, null) }
        }
    }
    VSpace(4)
}

private suspend fun saveNote(c: AppContainer, existing: NoteEntity?, body: String, title: String, eventId: Long? = null, reminderId: Long? = null) {
    val now = System.currentTimeMillis()
    when {
        existing != null && body.isBlank() -> c.db.notes().delete(existing.id)
        existing != null -> c.db.notes().update(existing.copy(body = body, updatedAt = now))
        body.isNotBlank() -> c.db.notes().insert(NoteEntity(title = title, body = body, eventId = eventId, reminderId = reminderId, createdAt = now, updatedAt = now))
    }
}

private suspend fun findSlot(c: AppContainer, energy: Energy, minutes: Int): LocalDateTime? {
    val zone = ZoneId.systemDefault()
    val now = Instant.now()
    val (_, curve, _) = c.energyNow()
    val busy = c.calendar.instances(now, now.plusSeconds(3 * 86_400L)).filter { !it.allDay }.map {
        EnergyModel.Busy(it.begin.atZone(zone).toLocalDateTime(), it.end.atZone(zone).toLocalDateTime())
    }
    return EnergyModel.suggestSlot(energy, minutes, curve, busy, LocalDateTime.now().plusMinutes(15))
}
