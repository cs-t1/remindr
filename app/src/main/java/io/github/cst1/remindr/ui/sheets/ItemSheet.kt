package io.github.cst1.remindr.ui.sheets

import android.content.ContentUris
import android.content.Intent
import android.provider.CalendarContract
import androidx.compose.foundation.layout.Arrangement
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
    LaunchedEffect(r.id) {
        note = c.db.notes().forReminder(r.id)
        noteText = note?.body.orEmpty()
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
    FilledTonalButton(onClick = {
        scope.launch {
            val slot = findSlot(c, Energy.ofOrNull(r.energy) ?: Energy.MEDIUM, r.durationMinutes)
            if (slot != null) r = r.copy(dueAt = slot.atZone(zone).toInstant().toEpochMilli(), allDay = false)
        }
    }) {
        Icon(Icons.Rounded.AutoAwesome, null)
        Text("  Find a slot that fits my energy")
    }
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

    Text(e.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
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
        val clean = io.github.cst1.remindr.data.calendar.EnergyMarker.write(d, null)
        if (clean.isNotBlank()) Text(clean, style = MaterialTheme.typography.bodyMedium)
    }
    Text("Energy", style = MaterialTheme.typography.labelLarge)
    EnergyPicker(energy, { new ->
        energy = new
        if (e.writable) scope.launch { c.calendar.setEnergy(e.eventId, new) }
    }, Modifier.fillMaxWidth())
    if (!e.writable) Text("This calendar is read-only, so the energy tag stays on this phone.", style = MaterialTheme.typography.bodySmall)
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
