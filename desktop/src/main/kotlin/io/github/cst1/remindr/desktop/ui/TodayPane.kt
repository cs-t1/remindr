package io.github.cst1.remindr.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.cst1.remindr.desktop.DEvent
import io.github.cst1.remindr.desktop.Store
import io.github.cst1.remindr.domain.Block
import io.github.cst1.remindr.domain.DayChecks
import io.github.cst1.remindr.domain.EnergyCurve
import io.github.cst1.remindr.domain.parse.EntryKind
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Composable
fun rememberNow(): LocalDateTime {
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = LocalDateTime.now()
        }
    }
    return now
}

@Composable
fun TodayPane(store: Store, quickAddFocus: FocusRequester, onOpen: (DEvent) -> Unit) {
    val now = rememberNow()
    val today = now.toLocalDate()
    val events = store.visible
    val todays = events.filter { it.on(today) }
    val tomorrow = events.filter { it.on(today.plusDays(1)) }
    val timed = todays.filter { !it.allDay }
    val blocks = timed.map { Block(it.title, it.start, it.end, it.energy) }
    val current = timed.firstOrNull { it.start <= now && it.end > now }
    val gap = DayChecks.freeGap(blocks, now)
    val warnings = DayChecks.overload(today, blocks, EnergyCurve.DEFAULT, null)
    val energy = EnergyCurve.DEFAULT.levelAt(now.hour)

    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(today.dayOfMonth.toString(), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(today.format(DateTimeFormatter.ofPattern("EEEE")), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
                Text(today.format(DateTimeFormatter.ofPattern("MMMM yyyy")), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val tint = energyTint(energy)
            Pill("${energy.emoji} ${energy.label} energy, usually", tint.container, tint.content)
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(1.35f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NowTile(current, gap, now, todays.isEmpty(), onOpen)
                if (warnings.isNotEmpty()) {
                    Tile(color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
                        Text("Heads-up", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        warnings.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                    }
                }
                SectionLabel("Today")
                if (todays.isEmpty()) {
                    Text("Nothing planned. Enjoy it ✨", Modifier.padding(start = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DayList(todays, today, now, onOpen)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Tomorrow")
                if (tomorrow.isEmpty()) {
                    Text("Nothing yet", Modifier.padding(start = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                tomorrow.forEach { EventCard(it, today.plusDays(1), now, { onOpen(it) }) }
                val week = (2L..6L).map { today.plusDays(it) }.map { d -> d to events.filter { it.on(d) } }.filter { it.second.isNotEmpty() }
                if (week.isNotEmpty()) {
                    SectionLabel("Later this week")
                    week.forEach { (d, list) ->
                        Tile(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Text(d.format(DateTimeFormatter.ofPattern("EEEE d")), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                            list.take(4).forEach { e ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Dot(solid(e.color), 8)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        (if (e.allDay) "" else e.start.format(timeFormat) + "  ") + e.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                    )
                                }
                            }
                            if (list.size > 4) Text("+${list.size - 4} more", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        QuickAddBar(store, quickAddFocus)
    }
}

@Composable
fun DayList(events: List<DEvent>, day: java.time.LocalDate, now: LocalDateTime, onOpen: (DEvent) -> Unit) {
    var lastEnd: LocalDateTime? = null
    events.forEach { e ->
        if (!e.allDay && e.start.toLocalDate() == day) {
            val le = lastEnd
            if (le != null) {
                val gap = Duration.between(le, e.start).toMinutes()
                if (gap >= 20) GapRow(gap)
            }
            if (le == null || e.end > le) lastEnd = e.end
        }
        EventCard(e, day, now, { onOpen(e) })
    }
}

@Composable
private fun NowTile(current: DEvent?, gap: io.github.cst1.remindr.domain.FreeGap?, now: LocalDateTime, empty: Boolean, onOpen: (DEvent) -> Unit) {
    Tile(color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface) {
        when {
            current != null -> {
                val left = Duration.between(now, current.end).toMinutes().coerceAtLeast(0)
                Text("Now · ${hm(left)} left", style = MaterialTheme.typography.labelLarge)
                Text(current.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                current.location?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                val total = Duration.between(current.start, current.end).toMinutes().coerceAtLeast(1)
                val done = Duration.between(current.start, now).toMinutes().toFloat() / total
                Progress(done)
            }
            gap != null -> {
                Text("Free for ${hm(gap.minutesLeft(now))}", style = MaterialTheme.typography.labelLarge)
                Text("Next: ${gap.next.title}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                Text("at ${gap.next.start.format(timeFormat)}", style = MaterialTheme.typography.bodyMedium)
                Progress(gap.elapsed(now))
            }
            empty -> {
                Text("A clear day", style = MaterialTheme.typography.labelLarge)
                Text("Nothing on the calendar", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
            }
            else -> {
                Text("That's it for today", style = MaterialTheme.typography.labelLarge)
                Text("Wind down 🌙", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun Progress(f: Float) {
    LinearProgressIndicator(
        progress = { f.coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth().height(6.dp),
        color = MaterialTheme.colorScheme.inversePrimary,
        trackColor = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.2f),
        strokeCap = StrokeCap.Round,
        drawStopIndicator = {},
    )
}

@Composable
fun QuickAddBar(store: Store, focus: FocusRequester) {
    var text by remember { mutableStateOf("") }
    val parsed = remember(text, store.calendars) { text.takeIf { it.isNotBlank() }?.let { store.parse(it) } }
    fun submit() {
        if (text.isBlank()) return
        store.add(text) { text = "" }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        parsed?.let { p ->
            val cal = store.calendarFor(p)
            val bits = buildList {
                add(if (p.kind == EntryKind.EVENT || p.start != null) "Event" else "Needs a time")
                p.start?.let { s ->
                    add(
                        if (p.allDay) s.format(DateTimeFormatter.ofPattern("EEE d MMM")) + ", all day"
                        else s.format(DateTimeFormatter.ofPattern("EEE d MMM")) + " " + s.format(timeFormat) +
                            ((p.end ?: s.plusMinutes((p.durationMinutes ?: 60).toLong())).let { " – " + it.format(timeFormat) }),
                    )
                }
                p.location?.let { add("📍 $it") }
                p.energy?.let { add("${it.emoji} ${it.label}") }
                if (p.repeat.rrule() != null) add("↻ ${p.repeat.label}")
                cal?.let { add("→ ${it.name}") }
            }
            Text("“${p.title}”  ·  " + bits.joinToString("  ·  "), Modifier.padding(start = 16.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f).focusRequester(focus).onPreviewKeyEvent {
                    if (it.key == Key.Enter && it.type == KeyEventType.KeyDown) {
                        submit()
                        true
                    } else {
                        false
                    }
                },
                placeholder = { Text("Lunch with Sam fri 1pm !low @Café Flore") },
                singleLine = true,
                shape = CircleShape,
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            )
            Spacer(Modifier.width(10.dp))
            FilledIconButton(onClick = ::submit, enabled = text.isNotBlank(), modifier = Modifier.padding(top = 4.dp)) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Add")
            }
        }
    }
}

@Composable
fun EventDialog(e: DEvent, store: Store, onDismiss: () -> Unit) {
    var confirm by remember(e) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(e.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val when_ = if (e.allDay) {
                    e.start.format(DateTimeFormatter.ofPattern("EEEE d MMMM")) + ", all day"
                } else {
                    e.start.format(DateTimeFormatter.ofPattern("EEEE d MMMM")) + ", " + e.timeLabel()
                }
                Text(when_, style = MaterialTheme.typography.bodyLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(solid(e.color))
                    Spacer(Modifier.width(8.dp))
                    Text(e.calendar.name + if (e.recurring) " · repeats" else "", style = MaterialTheme.typography.bodyMedium)
                }
                e.location?.let { Text("📍 $it", style = MaterialTheme.typography.bodyMedium) }
                e.energy?.let { Text("${it.emoji} ${it.label} energy", style = MaterialTheme.typography.bodyMedium) }
                e.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = {
            if (e.calendar.writable) {
                TextButton(onClick = {
                    if (confirm) {
                        store.delete(e)
                        onDismiss()
                    } else {
                        confirm = true
                    }
                }) {
                    val label = when {
                        confirm && e.recurring -> "Really delete this one?"
                        confirm -> "Really delete?"
                        e.recurring -> "Delete this one"
                        else -> "Delete"
                    }
                    Text(label, color = MaterialTheme.colorScheme.error)
                }
            }
        },
    )
}
