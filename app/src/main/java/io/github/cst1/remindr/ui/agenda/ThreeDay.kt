package io.github.cst1.remindr.ui.agenda

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.cst1.remindr.ui.AgendaDay
import io.github.cst1.remindr.ui.AgendaItem
import io.github.cst1.remindr.ui.common.LocalDense
import io.github.cst1.remindr.ui.common.timeFormat
import io.github.cst1.remindr.ui.theme.calendarTint
import io.github.cst1.remindr.ui.theme.energyTint
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

private const val FIRST_HOUR = 0
private const val LAST_HOUR = 24

@Composable
fun ThreeDayPager(days: List<AgendaDay>, pager: PagerState, onOpen: (AgendaItem) -> Unit, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    val hourHeight = if (LocalDense.current.dense) 40.dp else 56.dp
    val px = with(LocalDensity.current) { hourHeight.toPx() }
    LaunchedEffect(Unit) { scroll.scrollTo(((LocalDateTime.now().hour - 1).coerceAtLeast(0) * px).toInt()) }
    HorizontalPager(state = pager, modifier = modifier, beyondViewportPageCount = 1) { page ->
        val window = days.drop(page).take(3)
        ThreeDay(window, scrollState = scroll, hourHeight = hourHeight, onOpen = onOpen)
    }
}

@Composable
private fun ThreeDay(window: List<AgendaDay>, scrollState: androidx.compose.foundation.ScrollState, hourHeight: Dp, onOpen: (AgendaItem) -> Unit) {
    val today = LocalDate.now()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = System.currentTimeMillis() } }
    val gutter = 40.dp
    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = gutter)) {
            window.forEach { day ->
                val isToday = day.date == today
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Box(
                        Modifier.clip(CircleShape).background(if (isToday) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent)
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                    ) {
                        Text(
                            day.date.dayOfMonth.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
        val allDay = window.map { d -> d.items.filter { it.allDay || (it is AgendaItem.Reminder && it.start == null) } }
        if (allDay.any { it.isNotEmpty() }) {
            Row(Modifier.fillMaxWidth().padding(start = gutter, top = 4.dp)) {
                allDay.forEach { items ->
                    Column(Modifier.weight(1f).padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items.take(3).forEach { Chip(it, onOpen) }
                        if (items.size > 3) Text("+${items.size - 3}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(top = 6.dp))
        Row(Modifier.fillMaxSize().verticalScroll(scrollState)) {
            Column(Modifier.width(gutter)) {
                (FIRST_HOUR until LAST_HOUR).forEach { h ->
                    Box(Modifier.height(hourHeight), contentAlignment = Alignment.TopEnd) {
                        if (h > 0) Text("%02d".format(h), Modifier.padding(end = 6.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            window.forEach { day ->
                DayColumn(day, hourHeight, isToday = day.date == today, now = now, onOpen = onOpen, modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Chip(item: AgendaItem, onOpen: (AgendaItem) -> Unit) {
    val (bg, fg) = when (item) {
        is AgendaItem.Event -> calendarTint(item.event.color).let { it.container to it.content }
        is AgendaItem.Reminder -> energyTint(item.energy).let { it.container to it.content }
    }
    Text(
        (if (item is AgendaItem.Reminder) "○ " else "") + item.title,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(bg).clickable { onOpen(item) }.padding(horizontal = 6.dp, vertical = 2.dp),
        color = fg,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

private data class Placed(val item: AgendaItem, val startMin: Int, val endMin: Int, var lane: Int = 0, var lanes: Int = 1) {
    val short: Boolean get() = endMin - startMin < SHORT_MINUTES
}

private const val SHORT_MINUTES = 15

private fun layout(day: AgendaDay): List<Placed> {
    val placed = day.items.mapNotNull { item ->
        val start = item.start ?: return@mapNotNull null
        if (item.allDay) return@mapNotNull null
        val s = if (start.toLocalDate().isBefore(day.date)) 0 else start.hour * 60 + start.minute
        val endTime = when (item) {
            is AgendaItem.Event -> item.end
            is AgendaItem.Reminder -> start.plusMinutes(item.reminder.durationMinutes.toLong().coerceAtLeast(20))
        }
        val e = if (endTime.toLocalDate().isAfter(day.date)) 24 * 60 else endTime.hour * 60 + endTime.minute
        Placed(item, s, e.coerceAtLeast(s + 5))
    }.sortedWith(compareBy({ it.startMin }, { -it.endMin }))
    val groups = mutableListOf<MutableList<Placed>>()
    var groupEnd = -1
    placed.filter { !it.short }.forEach { p ->
        if (p.startMin >= groupEnd) groups += mutableListOf<Placed>()
        groups.last() += p
        groupEnd = maxOf(groupEnd, p.endMin)
    }
    groups.forEach { g ->
        val laneEnds = mutableListOf<Int>()
        g.forEach { p ->
            val lane = laneEnds.indexOfFirst { it <= p.startMin }.let { if (it == -1) { laneEnds += p.endMin; laneEnds.lastIndex } else { laneEnds[it] = p.endMin; it } }
            p.lane = lane
        }
        g.forEach { it.lanes = laneEnds.size }
    }
    return placed
}

@Composable
private fun DayColumn(day: AgendaDay, hourHeight: Dp, isToday: Boolean, now: Long, onOpen: (AgendaItem) -> Unit, modifier: Modifier) {
    val outline = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val placed = remember(day) { layout(day) }
    BoxWithConstraints(modifier.height(hourHeight * (LAST_HOUR - FIRST_HOUR)).padding(horizontal = 1.dp)) {
        (1 until LAST_HOUR - FIRST_HOUR).forEach { h ->
            Box(Modifier.offset(y = hourHeight * h).fillMaxWidth().height(1.dp).background(outline))
        }
        val colWidth = maxWidth
        placed.filter { !it.short }.forEach { p ->
            val top = hourHeight * (p.startMin / 60f)
            val height = hourHeight * ((p.endMin - p.startMin) / 60f)
            val width = colWidth / p.lanes
            val (bg, fg) = when (val it = p.item) {
                is AgendaItem.Event -> calendarTint(it.event.color).let { t -> t.container to t.content }
                is AgendaItem.Reminder -> energyTint(it.energy).let { t -> t.container to t.content }
            }
            Column(
                Modifier.offset(x = width * p.lane, y = top).width(width).height(height).padding(1.dp)
                    .clip(RoundedCornerShape(8.dp)).background(bg).clickable { onOpen(p.item) }.padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text(
                    (if (p.item is AgendaItem.Reminder) "○ " else "") + p.item.title,
                    color = fg, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium,
                    maxLines = if (height > hourHeight) 3 else 1, overflow = TextOverflow.Ellipsis,
                )
                if (height >= hourHeight * 0.75f) {
                    p.item.start?.let { Text(it.format(timeFormat), color = fg, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                }
            }
        }
        placed.filter { it.short }.forEach { p ->
            val (bg, fg) = when (val it = p.item) {
                is AgendaItem.Event -> calendarTint(it.event.color).let { t -> t.container to t.content }
                is AgendaItem.Reminder -> energyTint(it.energy).let { t -> t.container to t.content }
            }
            Text(
                (if (p.item is AgendaItem.Reminder) "○ " else "• ") + p.item.title,
                modifier = Modifier.offset(y = hourHeight * (p.startMin / 60f)).fillMaxWidth(0.9f)
                    .clip(RoundedCornerShape(6.dp)).background(bg.copy(alpha = 0.9f)).clickable { onOpen(p.item) }
                    .padding(horizontal = 4.dp, vertical = 1.dp),
                color = fg,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isToday) {
            val t = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
            val y = hourHeight * ((t.hour * 60 + t.minute) / 60f)
            Box(Modifier.offset(y = y - 1.dp).fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.error))
            Box(Modifier.offset(x = (-4).dp, y = y - 4.dp).width(8.dp).height(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
        }
    }
}
