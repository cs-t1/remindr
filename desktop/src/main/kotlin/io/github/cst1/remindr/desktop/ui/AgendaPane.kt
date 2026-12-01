package io.github.cst1.remindr.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.cst1.remindr.desktop.DEvent
import io.github.cst1.remindr.desktop.Store
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

private const val MIN_HOUR = 28f
private const val MAX_HOUR = 160f

@Composable
fun AgendaPane(store: Store, onOpen: (DEvent) -> Unit) {
    var mode by remember { mutableIntStateOf(1) }
    var anchor by remember { mutableStateOf(LocalDate.now()) }
    val today = LocalDate.now()
    val weekStart = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val weekEnd = weekStart.plusDays(6)
            Text(
                when {
                    mode == 0 -> anchor.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                    weekStart.month == weekEnd.month -> weekStart.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
                    weekStart.year == weekEnd.year -> weekStart.format(DateTimeFormatter.ofPattern("MMM")) + " – " + weekEnd.format(DateTimeFormatter.ofPattern("MMM yyyy"))
                    else -> weekStart.format(DateTimeFormatter.ofPattern("MMM yyyy")) + " – " + weekEnd.format(DateTimeFormatter.ofPattern("MMM yyyy"))
                },
                Modifier.weight(1f),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Medium,
            )
            FilledTonalIconButton(onClick = { anchor = anchor.minusDays(if (mode == 1) 7 else 1) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous")
            }
            OutlinedButton(onClick = { anchor = today }, enabled = anchor != today) { Text("Today") }
            FilledTonalIconButton(onClick = { anchor = anchor.plusDays(if (mode == 1) 7 else 1) }) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next")
            }
            Spacer(Modifier.width(16.dp))
            ChoiceRow(listOf("List", "Week"), mode, { mode = it })
        }
        Spacer(Modifier.height(12.dp))
        if (mode == 0) AgendaList(store, anchor, onOpen) else WeekGrid(store, weekStart, onOpen)
    }
}

@Composable
private fun AgendaList(store: Store, from: LocalDate, onOpen: (DEvent) -> Unit) {
    val now = rememberNow()
    val events = store.visible
    val days = (0L until 30L).map { from.plusDays(it) }
        .map { d -> d to events.filter { it.on(d) } }
        .filter { (d, list) -> list.isNotEmpty() || d == LocalDate.now() }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        days.forEach { (d, list) ->
            item(key = "h$d") {
                Row(Modifier.padding(start = 4.dp, top = 10.dp), verticalAlignment = Alignment.Bottom) {
                    Text(dayLabel(d), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                    if (dayLabel(d) in setOf("Today", "Tomorrow", "Yesterday")) {
                        Spacer(Modifier.width(8.dp))
                        Text(d.format(DateTimeFormatter.ofPattern("EEE d MMM")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (list.isEmpty()) {
                item(key = "e$d") { Text("Nothing planned", Modifier.padding(start = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else {
                item(key = "l$d") { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { DayList(list, d, now, onOpen) } }
            }
        }
        if (days.isEmpty()) item { Text("Nothing in the next 30 days", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun WeekGrid(store: Store, weekStart: LocalDate, onOpen: (DEvent) -> Unit) {
    val now = rememberNow()
    val today = now.toLocalDate()
    val days = (0L until 7L).map { weekStart.plusDays(it) }
    val events = store.visible
    val density = LocalDensity.current.density
    var hourDp by remember { mutableFloatStateOf(52f) }
    var offset by remember { mutableFloatStateOf(-1f) }
    var viewport by remember { mutableFloatStateOf(0f) }
    fun maxOffset() = (hourDp * density * 24 - viewport).coerceAtLeast(0f)
    val scroll = rememberScrollableState { delta ->
        val old = offset
        offset = (offset - delta).coerceIn(0f, maxOffset())
        old - offset
    }
    val gutter = 52.dp
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = gutter)) {
            days.forEach { d ->
                val isToday = d == today
                Row(Modifier.weight(1f).padding(bottom = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    Text(d.format(DateTimeFormatter.ofPattern("EEE")), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.clip(CircleShape).background(if (isToday) MaterialTheme.colorScheme.primary else Color.Transparent).padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            d.dayOfMonth.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
        val allDay = days.map { d -> events.filter { it.allDay && it.on(d) } }
        if (allDay.any { it.isNotEmpty() }) {
            Row(Modifier.fillMaxWidth().padding(start = gutter, bottom = 4.dp)) {
                allDay.forEach { list ->
                    Column(Modifier.weight(1f).padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        list.take(3).forEach { e -> Chip(e) { onOpen(e) } }
                        if (list.size > 3) Text("+${list.size - 3}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        HorizontalDivider()
        Box(
            Modifier.fillMaxSize().clipToBounds()
                .onSizeChanged {
                    viewport = it.height.toFloat()
                    val start = if (offset < 0f) (if (now.hour in 7..21) now.hour - 1 else 7) * hourDp * density else offset
                    offset = start.coerceIn(0f, maxOffset())
                }
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            if (ev.type == PointerEventType.Scroll && (ev.keyboardModifiers.isCtrlPressed || ev.keyboardModifiers.isMetaPressed)) {
                                val change = ev.changes.first()
                                val factor = if (change.scrollDelta.y < 0) 1.1f else 1 / 1.1f
                                val before = hourDp
                                hourDp = (hourDp * factor).coerceIn(MIN_HOUR, MAX_HOUR)
                                val y = change.position.y
                                offset = ((offset + y) * (hourDp / before) - y).coerceIn(0f, maxOffset())
                                ev.changes.forEach { it.consume() }
                            }
                        }
                    }
                }
                .scrollable(scroll, Orientation.Vertical),
        ) {
            val hour = hourDp.dp
            Row(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).offset { IntOffset(0, -offset.roundToInt()) }) {
                Column(Modifier.width(gutter)) {
                    (0 until 24).forEach { h ->
                        Box(Modifier.height(hour).fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
                            if (h > 0) Text("%02d:00".format(h), Modifier.padding(end = 8.dp).offset(y = (-7).dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                days.forEach { d ->
                    DayColumn(d, events.filter { !it.allDay && it.on(d) }, hour, now, onOpen, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Chip(e: DEvent, onClick: () -> Unit) {
    val t = calendarTint(e.color)
    Text(
        e.title,
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(t.container).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 2.dp),
        color = t.content,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private data class Placed(val e: DEvent, val start: Int, val end: Int, var lane: Int = 0, var lanes: Int = 1)

private fun layout(day: LocalDate, events: List<DEvent>): List<Placed> {
    val placed = events.map { e ->
        val s = if (e.start.toLocalDate() < day) 0 else e.start.hour * 60 + e.start.minute
        val en = if (e.end.toLocalDate() > day) 24 * 60 else e.end.hour * 60 + e.end.minute
        Placed(e, s, maxOf(en, s + 15))
    }.sortedWith(compareBy({ it.start }, { -it.end }))
    val groups = mutableListOf<MutableList<Placed>>()
    var groupEnd = -1
    placed.forEach { p ->
        if (p.start >= groupEnd) groups += mutableListOf<Placed>()
        groups.last() += p
        groupEnd = maxOf(groupEnd, p.end)
    }
    groups.forEach { g ->
        val ends = mutableListOf<Int>()
        g.forEach { p ->
            val free = ends.indexOfFirst { it <= p.start }
            p.lane = if (free == -1) {
                ends += p.end
                ends.lastIndex
            } else {
                ends[free] = p.end
                free
            }
        }
        g.forEach { it.lanes = ends.size }
    }
    return placed
}

@Composable
private fun DayColumn(day: LocalDate, events: List<DEvent>, hour: Dp, now: LocalDateTime, onOpen: (DEvent) -> Unit, modifier: Modifier) {
    val line = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val placed = remember(day, events) { layout(day, events) }
    BoxWithConstraints(modifier.height(hour * 24).padding(horizontal = 2.dp)) {
        (1 until 24).forEach { h -> Box(Modifier.offset(y = hour * h).fillMaxWidth().height(1.dp).background(line)) }
        val width = maxWidth
        placed.forEach { p ->
            val top = hour * (p.start / 60f)
            val height = maxOf(hour * ((p.end - p.start) / 60f), 22.dp)
            val short = height < 36.dp
            val w = width / p.lanes
            val t = calendarTint(p.e.color)
            Column(
                Modifier.offset(x = w * p.lane, y = top).width(w).height(height).padding(1.dp)
                    .clip(RoundedCornerShape(if (short) 6.dp else 8.dp)).background(t.container).clickable { onOpen(p.e) }
                    .padding(horizontal = 6.dp, vertical = if (short) 1.dp else 3.dp),
                verticalArrangement = if (short) Arrangement.Center else Arrangement.Top,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(solid(p.e.color)))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        p.e.title + (p.e.energy?.let { " ${it.emoji}" } ?: ""),
                        color = t.content,
                        style = if (short) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = if (height > hour) 3 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (height >= hour * 0.7f) {
                    Text(p.e.timeLabel(day), color = t.content.copy(alpha = 0.75f), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
        if (day == now.toLocalDate()) {
            val y = hour * ((now.hour * 60 + now.minute) / 60f)
            Box(Modifier.offset(y = y - 1.dp).fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.error))
            Box(Modifier.offset(x = (-4).dp, y = y - 4.dp).size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
        }
    }
}
