package io.github.cst1.remindr.ui.agenda

import io.github.cst1.remindr.domain.Plan
import io.github.cst1.remindr.domain.Member
import io.github.cst1.remindr.domain.GroupReflow
import io.github.cst1.remindr.domain.GroupMarker
import io.github.cst1.remindr.domain.Flex
import io.github.cst1.remindr.domain.Edit
import io.github.cst1.remindr.domain.ReflowResult
import io.github.cst1.remindr.domain.Refusal
import io.github.cst1.remindr.domain.Limit
import io.github.cst1.remindr.domain.FlexRules
import io.github.cst1.remindr.domain.FlexRule
import io.github.cst1.remindr.domain.Span
import io.github.cst1.remindr.domain.Slot
import io.github.cst1.remindr.domain.Reflow
import androidx.compose.ui.zIndex
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.alpha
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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.lifecycle.repeatOnLifecycle
import java.time.Duration
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import io.github.cst1.remindr.domain.Block
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.GapSuggestion
import io.github.cst1.remindr.domain.GapSuggestions
import io.github.cst1.remindr.ui.common.emojiFor
import io.github.cst1.remindr.ui.common.openLink
import java.time.LocalDate
import java.time.LocalDateTime

private const val FIRST_HOUR = 0
private const val MIN_HOUR_DP = 24f
private const val MAX_HOUR_DP = 160f
private const val LAST_HOUR = 24

@Composable
fun DayGridPager(
    days: List<AgendaDay>,
    pager: PagerState,
    span: Int,
    onOpen: (AgendaItem) -> Unit,
    onMore: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    extras: AgendaExtras? = null,
    onFit: (GapSuggestion) -> Unit = {},
    onLegend: () -> Unit = {},
    edit: GridEdit? = null,
) {
    val grid = rememberGrid(span)
    HorizontalPager(state = pager, modifier = modifier, beyondViewportPageCount = 1) { page ->
        ThreeDay(days.drop(page).take(span), grid, onOpen = onOpen, onMore = onMore, extras = extras.takeIf { span == 1 }, onFit = onFit, onLegend = onLegend, edit = edit, after = days.getOrNull(page + span))
    }
}

@Composable
private fun rememberGrid(span: Int): Grid {
    val base = if (LocalDense.current.dense) 40f else if (span == 1) 84f else 56f
    var hourDp by rememberSaveable { mutableFloatStateOf(base) }
    var offset by rememberSaveable { mutableFloatStateOf(-1f) }
    var viewport by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current.density
    fun maxOffset() = (hourDp * density * (LAST_HOUR - FIRST_HOUR) - viewport).coerceAtLeast(0f)
    val scroll = rememberScrollableState { delta ->
        val old = offset
        offset = (offset - delta).coerceIn(0f, maxOffset())
        old - offset
    }
    return Grid(
        hourHeight = hourDp.dp,
        offset = { offset },
        scroll = scroll,
        onViewport = { h ->
            viewport = h.toFloat()
            val start = if (offset < 0f) (LocalDateTime.now().hour - 1).coerceAtLeast(0) * hourDp * density else offset
            offset = start.coerceIn(0f, maxOffset())
        },
        onZoom = { zoom, anchor ->
            val before = hourDp
            hourDp = (hourDp * zoom).coerceIn(MIN_HOUR_DP, MAX_HOUR_DP)
            offset = ((offset + anchor) * (hourDp / before) - anchor).coerceIn(0f, maxOffset())
        },
    )
}

@Composable
fun DayStrip(
    days: List<AgendaDay>,
    state: LazyListState,
    onOpen: (AgendaItem) -> Unit,
    onMore: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
    edit: GridEdit? = null,
) {
    val grid = rememberGrid(3)
    val today = LocalDate.now()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(60_000)
            }
        }
    }
    val zoom by rememberUpdatedState(grid.onZoom)
    val gutter = 40.dp
    val visible by remember { derivedStateOf { state.layoutInfo.visibleItemsInfo.map { it.index } } }
    val rows = visible.maxOfOrNull { i -> days.getOrNull(i)?.let { d -> allDayOf(d).size.let { n -> if (n > 3) 4 else n } } ?: 0 } ?: 0
    val allDayHeight by androidx.compose.animation.core.animateDpAsState(CHIP_HEIGHT * rows + 2.dp * rows, label = "allDay")
    val headerHeight = 34.dp
    val pointer = Modifier
        .scrollable(grid.scroll, Orientation.Vertical)
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                do {
                    val event = awaitPointerEvent()
                    if (event.changes.count { it.pressed } >= 2) {
                        val z = event.calculateZoom()
                        if (z != 1f) zoom(z, event.calculateCentroid(useCurrent = true).y)
                        event.changes.forEach { it.consume() }
                    }
                } while (event.changes.any { it.pressed })
            }
        }
    var cross by remember { mutableStateOf<Pair<Int, Preview>?>(null) }
    val target: (Int) -> ColumnModel? = { j -> if (j in visible) days.getOrNull(j)?.let { ColumnModel(it, days.getOrNull(j + 1), LocalDateTime.now()) } else null }
    BoxWithConstraints(modifier.padding(horizontal = 8.dp)) {
        val column = (maxWidth - gutter) / 3
        val colPx = with(LocalDensity.current) { column.toPx() }
        val edgePx = with(LocalDensity.current) { 40.dp.toPx() }
        val scrolled = { state.firstVisibleItemIndex * colPx + state.firstVisibleItemScrollOffset }
        var edge by remember { mutableStateOf<Float?>(null) }
        var bounds by remember { mutableStateOf(0f to 0f) }
        val pulling = edge != null
        LaunchedEffect(pulling) {
            while (pulling) {
                val x = edge ?: break
                val dir = when {
                    x < bounds.first + edgePx -> -1
                    x > bounds.second - edgePx -> 1
                    else -> 0
                }
                val next = (state.firstVisibleItemIndex + dir).coerceIn(0, (days.size - 3).coerceAtLeast(0))
                if (dir != 0 && next != state.firstVisibleItemIndex) {
                    state.animateScrollToItem(next)
                    delay(350)
                } else {
                    delay(60)
                }
            }
        }
        Row(Modifier.fillMaxSize().then(pointer)) {
            Column(Modifier.width(gutter).fillMaxHeight()) {
                Spacer(Modifier.height(headerHeight + allDayHeight))
                HorizontalDivider(Modifier.padding(top = 6.dp))
                Box(Modifier.fillMaxSize().clipToBounds().onSizeChanged { grid.onViewport(it.height) }) {
                    Column(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).offset { IntOffset(0, -grid.offset().roundToInt()) }) {
                        (FIRST_HOUR until LAST_HOUR).forEach { h ->
                            Box(Modifier.height(grid.hourHeight).fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
                                if (h > 0) Text("%02d".format(h), Modifier.padding(end = 6.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            LazyRow(
                state = state,
                modifier = Modifier.fillMaxSize().onGloballyPositioned { val x = it.positionInRoot().x; bounds = x to x + it.size.width },
                flingBehavior = androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior(state, androidx.compose.foundation.gestures.snapping.SnapPosition.Start),
            ) {
                itemsIndexed(days, key = { _, d -> d.date.toString() }) { i, day ->
                    val isToday = day.date == today
                    Column(Modifier.width(column).fillMaxHeight()) {
                        Row(Modifier.height(headerHeight).fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                day.date.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(4.dp))
                            Box(
                                Modifier.size(26.dp).clip(CircleShape).background(if (isToday) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    day.date.dayOfMonth.toString(),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isToday) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        Column(Modifier.height(allDayHeight).fillMaxWidth().padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            val items = allDayOf(day)
                            items.take(3).forEach { Chip(it, onOpen) }
                            if (items.size > 3) Text("+${items.size - 3}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.clickable { onMore(day.date) })
                        }
                        HorizontalDivider(Modifier.padding(top = 6.dp))
                        Box(Modifier.fillMaxSize().clipToBounds()) {
                            Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true).offset { IntOffset(0, -grid.offset().roundToInt()) }) {
                                DayColumn(
                                    day, grid.hourHeight, isToday = isToday, now = now, onOpen = onOpen, onMore = onMore, modifier = Modifier.fillMaxWidth(), edit = edit, next = days.getOrNull(i + 1),
                                    index = i, colPx = colPx, target = target.takeIf { edit != null }, onCross = { to, p -> cross = p?.let { to to it } }, incoming = cross?.takeIf { it.first == i }?.second,
                                    scrolled = scrolled, onEdge = { edge = it },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun allDayOf(day: AgendaDay) = day.items.filter { it.allDay || (it is AgendaItem.Reminder && it.start == null) }

private class Grid(
    val hourHeight: Dp,
    val offset: () -> Float,
    val scroll: ScrollableState,
    val onViewport: (Int) -> Unit,
    val onZoom: (zoom: Float, anchorY: Float) -> Unit,
)

@Composable
private fun ThreeDay(
    window: List<AgendaDay>,
    grid: Grid,
    onOpen: (AgendaItem) -> Unit,
    onMore: (LocalDate) -> Unit,
    extras: AgendaExtras?,
    onFit: (GapSuggestion) -> Unit,
    onLegend: () -> Unit,
    edit: GridEdit? = null,
    after: AgendaDay? = null,
) {
    val today = LocalDate.now()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(60_000)
            }
        }
    }
    val zoom by rememberUpdatedState(grid.onZoom)
    val hourHeight = grid.hourHeight
    val gutter = 40.dp
    Column(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        val allDay = window.map { d -> d.items.filter { it.allDay || (it is AgendaItem.Reminder && it.start == null) } }
        if (allDay.any { it.isNotEmpty() }) {
            Row(Modifier.fillMaxWidth().padding(start = gutter + if (extras != null) 8.dp else 0.dp)) {
                allDay.forEach { items ->
                    Column(Modifier.weight(1f).padding(horizontal = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items.take(3).forEach { Chip(it, onOpen) }
                        if (items.size > 3) Text("+${items.size - 3}", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        HorizontalDivider(Modifier.padding(top = 6.dp))
        Box(
            Modifier.fillMaxSize().clipToBounds()
                .onSizeChanged { grid.onViewport(it.height) }
                .scrollable(grid.scroll, Orientation.Vertical)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } >= 2) {
                                val z = event.calculateZoom()
                                if (z != 1f) zoom(z, event.calculateCentroid(useCurrent = true).y)
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
        ) {
            Row(
                Modifier.fillMaxWidth()
                    .wrapContentHeight(Alignment.Top, unbounded = true)
                    .offset { IntOffset(0, -grid.offset().roundToInt()) },
            ) {
                if (extras != null) {
                    val dark = androidx.compose.foundation.isSystemInDarkTheme()
                    Column(Modifier.width(6.dp).clip(RoundedCornerShape(3.dp)).clickable { onLegend() }) {
                        (FIRST_HOUR until LAST_HOUR).forEach { h ->
                            Box(Modifier.height(hourHeight).fillMaxWidth().background(bandColor(extras.curve.levelAt(h), dark)))
                        }
                    }
                    Spacer(Modifier.width(2.dp))
                }
                Column(Modifier.width(gutter)) {
                    (FIRST_HOUR until LAST_HOUR).forEach { h ->
                        Box(Modifier.height(hourHeight), contentAlignment = Alignment.TopEnd) {
                            if (h > 0) Text("%02d".format(h), Modifier.padding(end = 6.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                window.forEachIndexed { i, day ->
                    val suggestions = if (extras == null || day.date.isAfter(today.plusDays(1))) emptyList() else remember(day, extras, now / 300_000) {
                        val busy = day.items.mapNotNull { item ->
                            val start = item.start ?: return@mapNotNull null
                            when (item) {
                                is AgendaItem.Event -> if (item.allDay || item.event.declined) null else Block(item.title, start, item.end)
                                is AgendaItem.Reminder -> if (item.allDay) null else Block(item.title, start, start.plusMinutes(item.reminder.durationMinutes.toLong().coerceAtLeast(20)))
                            }
                        }
                        GapSuggestions.forDay(day.date, LocalDateTime.now(), busy, extras.schedules, extras.curve)
                    }
                    DayColumn(
                        day, hourHeight, isToday = day.date == today, now = now, onOpen = onOpen, onMore = onMore, modifier = Modifier.weight(1f),
                        rich = extras != null, suggestions = suggestions, onFit = onFit, edit = edit, next = window.getOrNull(i + 1) ?: after,
                    )
                }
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

private data class Placed(val item: AgendaItem, val startMin: Int, val endMin: Int, var lane: Int = 0, var lanes: Int = 1, val trueStart: Int = startMin, val trueEnd: Int = endMin) {
    val short: Boolean get() = endMin - startMin < SHORT_MINUTES
    val background: Boolean = (item as? AgendaItem.Event)?.let { FlexRules.isBackground(it.event.description) } == true
}

private const val SHORT_MINUTES = 15
private val CHIP_HEIGHT = 18.dp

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
        val dayStart = day.date.atStartOfDay()
        Placed(item, s, e.coerceAtLeast(s + 5), trueStart = Duration.between(dayStart, start).toMinutes().toInt(), trueEnd = Duration.between(dayStart, endTime).toMinutes().toInt().coerceAtLeast(s + 5))
    }.sortedWith(compareBy({ it.startMin }, { -it.endMin }))
    val groups = mutableListOf<MutableList<Placed>>()
    var groupEnd = -1
    placed.filter { !it.short && !it.background }.forEach { p ->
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
private fun ShortChip(item: AgendaItem, y: Dp, onOpen: (AgendaItem) -> Unit) {
    val (bg, fg) = when (item) {
        is AgendaItem.Event -> calendarTint(item.event.color).let { t -> t.container to t.content }
        is AgendaItem.Reminder -> energyTint(item.energy).let { t -> t.container to t.content }
    }
    Text(
        (if (item is AgendaItem.Reminder) "○ " else "• ") + item.title,
        modifier = Modifier.offset(y = y).fillMaxWidth(0.9f).height(CHIP_HEIGHT)
            .clip(RoundedCornerShape(6.dp)).background(bg.copy(alpha = 0.9f)).clickable { onOpen(item) }
            .padding(horizontal = 4.dp, vertical = 1.dp),
        color = fg,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun bandColor(level: Energy, dark: Boolean): Color = when (level) {
    Energy.HIGH -> if (dark) Color(0xFFC79A2E) else Color(0xFFF2B93B)
    Energy.MEDIUM -> if (dark) Color(0xFF3F7F9C) else Color(0xFF8CCBE6)
    Energy.LOW -> if (dark) Color(0xFF3A3A44) else Color(0xFFDCDCE6)
}

private class ColumnModel(val day: AgendaDay, next: AgendaDay?, clockNow: LocalDateTime, val placed: List<Placed> = layout(day)) {
    val events = placed.map { it.item as? AgendaItem.Event }
    val rules = placed.mapIndexed { i, p ->
        events[i]?.let { e ->
            FlexRules.classify(
                e.title, e.event.description, e.start, e.end, day.date, clockNow,
                recurring = e.event.recurring, withPeople = e.event.guests || e.event.invited, call = e.meet != null, readOnly = !e.event.writable,
                canSplit = e.event.synced, overnight = true,
            )
        }
    }
    val tags = events.map { e -> e?.let { GroupMarker.read(it.event.description) } }
    fun canCarry(i: Int): Boolean {
        val p = placed[i]
        val e = events[i] ?: return false
        return p.background && !e.allDay && p.trueStart >= 0 && p.trueEnd - p.trueStart < 24 * 60
    }
    val behindMains = placed.indices.filter { canCarry(it) && tags[it]?.secondary != true }
    fun mainOf(i: Int): Int? {
        if (i in behindMains) return i
        val tag = tags[i] ?: return null
        if (!tag.secondary) return null
        return behindMains.firstOrNull { m -> tags[m]?.id == tag.id }
    }
    val members = placed.mapIndexedNotNull { i, p ->
        val e = events[i] ?: return@mapIndexedNotNull null
        if (p.short || p.background || e.allDay || e.event.declined) return@mapIndexedNotNull null
        val rule = rules[i]!!
        val leg = mainOf(i) != null
        Member(i.toLong(), Span(p.trueStart, p.trueEnd), if (leg) Flex.FIXED else rule.flex, if (leg) io.github.cst1.remindr.domain.Limits() else rule.limits, if (leg) null else tags[i]?.id)
    }
    val horizon = (members.maxOfOrNull { it.span.end } ?: Reflow.DAY).coerceIn(Reflow.DAY, Reflow.DAY + 12 * 60)
    val walls = if (horizon <= Reflow.DAY || next == null) emptyList() else next.items.mapIndexedNotNull { j, item ->
        val e = item as? AgendaItem.Event ?: return@mapIndexedNotNull null
        if (e.allDay || e.event.declined || !e.start.toLocalDate().isAfter(day.date)) return@mapIndexedNotNull null
        val s = Duration.between(day.date.atStartOfDay(), e.start).toMinutes().toInt()
        if (s >= horizon) return@mapIndexedNotNull null
        Member(WALL + j, Span(s, Duration.between(day.date.atStartOfDay(), e.end).toMinutes().toInt()), Flex.FIXED) to e.title
    }
    val all = members + walls.map { it.first }
    fun titleOf(id: Long): String = if (id >= WALL) walls.firstOrNull { it.first.id == id }?.second.orEmpty() else placed[id.toInt()].item.title
    fun whyOf(id: Long): String? = when {
        id >= WALL -> "it's the next morning"
        mainOf(id.toInt()).let { it != null && it != id.toInt() } -> "it's travel for ${placed[mainOf(id.toInt())!!].item.title}, drag that instead"
        else -> rules[id.toInt()]?.why
    }
    val slots = all.map { Slot(it.id, it.span, it.flex, it.limits) }
}

private const val CARRY = 50_000L

private fun planInto(target: ColumnModel, carried: List<Member>, held: Long, step: Int, titles: Map<Long, String>, whys: Map<Long, String?>): Preview {
    val pool = target.all + carried
    val dayEnd = maxOf(target.horizon, carried.maxOf { it.span.end } + step).coerceIn(Reflow.DAY, Reflow.DAY + 12 * 60)
    val r = GroupReflow.reach(pool, held, Edit.MOVE, step, dayEnd = dayEnd)
    fun title(id: Long) = titles[id] ?: target.titleOf(id)
    fun why(id: Long) = if (id in whys) whys[id] else target.whyOf(id)
    val note = when {
        !r.plan.ok -> refusal(r.plan, held, pool.map { Slot(it.id, it.span, it.flex, it.limits) }, ::title, ::why)
        r.passed != null -> "jumps past ${title(r.passed!!)}"
        else -> limitNote(r.plan.limit)
    }
    return Preview(r.plan.placed, r.plan.ok, r.plan.blocker, note, r.plan.lead, carried.map { it.id }.toSet(), titles)
}

@Composable
private fun DayColumn(
    day: AgendaDay,
    hourHeight: Dp,
    isToday: Boolean,
    now: Long,
    onOpen: (AgendaItem) -> Unit,
    onMore: (LocalDate) -> Unit,
    modifier: Modifier,
    rich: Boolean = false,
    suggestions: List<GapSuggestion> = emptyList(),
    onFit: (GapSuggestion) -> Unit = {},
    edit: GridEdit? = null,
    next: AgendaDay? = null,
    index: Int = 0,
    colPx: Float = 0f,
    target: ((Int) -> ColumnModel?)? = null,
    onCross: (Int, Preview?) -> Unit = { _, _ -> },
    incoming: Preview? = null,
    scrolled: () -> Float = { 0f },
    onEdge: (Float?) -> Unit = {},
) {
    val outline = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
    val laidOut = remember(day) { layout(day) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val hourPx = with(density) { hourHeight.toPx() }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val m = ColumnModel(day, next, LocalDateTime.now(), laidOut)
    val placed = m.placed
    val tags = m.tags
    val members = m.members
    val horizon = m.horizon
    val all = m.all
    val slots = m.slots
    fun canCarry(i: Int) = m.canCarry(i)
    fun mainOf(i: Int) = m.mainOf(i)
    fun titleOf(id: Long) = m.titleOf(id)
    fun whyOf(id: Long) = m.whyOf(id)
    var selected by remember(day) { mutableStateOf<Long?>(null) }
    var drag by remember(day) { mutableStateOf<Drag?>(null) }
    val live = remember(day) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var overlap by remember(day) { mutableStateOf(false) }
    var held by remember(day) { mutableStateOf<Map<Long, Span>?>(null) }
    fun editOf(mode: DragMode) = when (mode) {
        DragMode.MOVE -> Edit.MOVE
        DragMode.TOP -> Edit.START
        DragMode.BOTTOM -> Edit.END
    }
    fun crossPlan(d: Drag): Preview? {
        val t = target?.invoke(index + d.days) ?: return null
        val carried = GroupReflow.groupOf(all, d.id).filter { it.id < WALL }.map { Member(CARRY + it.id, it.span, it.flex, it.limits, it.group) }
        return planInto(t, carried, CARRY + d.id, d.step, carried.associate { it.id to titleOf(it.id - CARRY) }, carried.associate { it.id to whyOf(it.id - CARRY) })
    }
    fun planFor(d: Drag): Preview {
        if (d.days != 0) {
            val c = crossPlan(d)
            return Preview(emptyMap(), c?.ok ?: false, null, c?.note, d.id, GroupReflow.groupOf(all, d.id).map { it.id }.toSet())
        }
        val main = mainOf(d.id.toInt())
        if (main != null) {
            val p = placed[main]
            val group = tags[main]?.id
            val own = setOf(main.toLong()) + (if (group == null) emptySet() else members.filter { tags[it.id.toInt()]?.id == group && it.id != main.toLong() }.map { it.id })
            if (d.id != main.toLong() && d.mode != DragMode.MOVE) {
                return Preview(emptyMap(), false, d.id, "${placed[d.id.toInt()].item.title} follows ${p.item.title}: resize that instead", main.toLong(), own)
            }
            val legs = members.filter { it.id in own && it.id != main.toLong() }
            val c = GroupReflow.carry(Member(main.toLong(), Span(p.trueStart, p.trueEnd), Flex.BACKGROUND), legs, all.filter { it.id !in own }, editOf(d.mode), d.step, dayEnd = horizon, overlap = overlap)
            val placedSpans = c.placed + (main.toLong() to c.main)
            if (!c.ok) {
                val b = c.blocker!!
                val note = if (b == main.toLong()) "That would leave the day" else "No room: ${titleOf(b)} ${if (slots.firstOrNull { it.id == b }?.movable == false) "stays put: ${whyOf(b)}" else "can't move out of the way"}"
                return Preview(placedSpans, false, b, note, main.toLong(), own)
            }
            return Preview(placedSpans, true, null, if (overlap) "overlapping" else null, main.toLong(), own)
        }
        val ownMembers = GroupReflow.groupOf(all, d.id)
        val own = ownMembers.map { it.id }.toSet()
        val reach = Span(ownMembers.minOf { it.span.start }, ownMembers.maxOf { it.span.end })
        val pool = if (overlap) ownMembers else all.filter { it.id in own || it.flex != Flex.FIXED || !it.span.overlaps(reach) }
        val r = GroupReflow.reach(pool, d.id, editOf(d.mode), d.step, dayEnd = horizon)
        val note = when {
            !r.plan.ok -> refusal(r.plan, d.id, slots, ::titleOf, ::whyOf)
            overlap -> "overlapping"
            r.passed != null -> "jumps past ${titleOf(r.passed!!)}"
            else -> limitNote(r.plan.limit)
        }
        return Preview(r.plan.placed, r.plan.ok, r.plan.blocker, note, r.plan.lead, own)
    }
    val preview = drag?.let { d -> remember(d, overlap, day) { planFor(d) } }
    LaunchedEffect(preview?.placed?.get(preview.lead)) { if (preview != null) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
    val positions: Map<Long, Span> = preview?.placed ?: incoming?.placed ?: held.orEmpty()
    val liveX = remember(day) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val crossing = drag?.let { it.days != 0 } == true
    val cross = drag?.takeIf { it.days != 0 }?.let { d -> remember(d, day) { crossPlan(d) }?.let { (index + d.days) to it } }
    var sent by remember { mutableStateOf(false) }
    LaunchedEffect(cross) {
        if (cross != null) {
            onCross(cross.first, cross.second)
            sent = true
        } else if (sent) {
            onCross(-1, null)
            sent = false
        }
    }
    fun startDrag(id: Long, mode: DragMode) {
        live.floatValue = 0f
        liveX.floatValue = 0f
        overlap = false
        drag = Drag(id, mode, 0)
    }
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    var startX by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var startScroll by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    fun dragBy(dy: Float) {
        live.floatValue += dy
        val step = Reflow.snap(live.floatValue / hourPx * 60.0)
        val d = drag ?: return
        var days = 0
        if (d.mode == DragMode.MOVE && target != null && colPx > 0f && mainOf(d.id.toInt()) == null) {
            days = ((liveX.floatValue - startX + scrolled() - startScroll) / colPx).roundToInt()
            while (days != 0 && target.invoke(index + days) == null) days -= if (days > 0) 1 else -1
        }
        if (d.step != step || d.days != days) drag = d.copy(step = step, days = days)
    }
    val pinnable = androidx.compose.ui.layout.LocalPinnableContainer.current
    val dragging = drag?.mode == DragMode.MOVE
    androidx.compose.runtime.DisposableEffect(dragging) {
        val handle = if (dragging) pinnable?.pin() else null
        onDispose { handle?.release() }
    }
    LaunchedEffect(dragging) {
        if (dragging) androidx.compose.runtime.snapshotFlow { scrolled() }.collect { dragBy(0f) }
    }
    fun commit() {
        val d = drag ?: return
        val plan = planFor(d)
        val c = if (d.days != 0) crossPlan(d) else null
        val t = if (d.days != 0) target?.invoke(index + d.days) else null
        drag = null
        live.floatValue = 0f
        liveX.floatValue = 0f
        if (d.days != 0) {
            if (c == null || t == null) return
            if (!c.ok) {
                c.note?.let { edit?.onRefuse?.invoke(it) }
                return
            }
            val date = t.day.date.atStartOfDay()
            val moves = c.placed.entries
                .filter { (id, span) -> (id in CARRY until WALL) || (id < CARRY && t.placed[id.toInt()].let { Span(it.trueStart, it.trueEnd) } != span) }
                .sortedBy { if (it.key == CARRY + d.id) 0 else 1 }
                .map { (id, span) ->
                    val item = if (id >= CARRY) placed[(id - CARRY).toInt()].item else t.placed[id.toInt()].item
                    Moved(item as AgendaItem.Event, date.plusMinutes(span.start.toLong()), date.plusMinutes(span.end.toLong()))
                }
            edit?.onReflow?.invoke(moves)
            return
        }
        if (!plan.ok) {
            plan.note?.let { edit?.onRefuse?.invoke(it) }
            return
        }
        val changed = plan.placed.entries.filter { (id, span) -> id < WALL && placed[id.toInt()].let { Span(it.trueStart, it.trueEnd) } != span }
            .sortedBy { if (it.key == plan.lead) 0 else 1 }
        if (changed.isEmpty()) return
        held = plan.placed
        edit?.onReflow?.invoke(
            changed.map { (id, span) ->
                Moved(placed[id.toInt()].item as AgendaItem.Event, day.date.atStartOfDay().plusMinutes(span.start.toLong()), day.date.atStartOfDay().plusMinutes(span.end.toLong()))
            },
        )
    }
    var dropping by remember { mutableStateOf(false) }
    val hourPxNow by rememberUpdatedState(hourPx)
    val onTask by rememberUpdatedState(edit?.onTask)
    val target = remember(day) {
        object : androidx.compose.ui.draganddrop.DragAndDropTarget {
            override fun onEntered(event: androidx.compose.ui.draganddrop.DragAndDropEvent) { dropping = true }
            override fun onExited(event: androidx.compose.ui.draganddrop.DragAndDropEvent) { dropping = false }
            override fun onEnded(event: androidx.compose.ui.draganddrop.DragAndDropEvent) { dropping = false }
            override fun onDrop(event: androidx.compose.ui.draganddrop.DragAndDropEvent): Boolean {
                dropping = false
                val raw = event.toAndroidDragEvent()
                val key = raw.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() ?: return false
                val minutes = Reflow.snap((raw.y - origin.y) / hourPxNow * 60.0 - 15).coerceIn(0, 24 * 60 - 15)
                onTask?.invoke(key, day.date.atStartOfDay().plusMinutes(minutes.toLong())) ?: return false
                return true
            }
        }
    }
    BoxWithConstraints(
        modifier.height(hourHeight * (LAST_HOUR - FIRST_HOUR)).padding(horizontal = 1.dp)
            .onGloballyPositioned { origin = it.positionInRoot() }
            .then(if (edit?.onTask != null) Modifier.dragAndDropTarget(shouldStartDragAndDrop = { e -> e.mimeTypes().contains(android.content.ClipDescription.MIMETYPE_TEXT_PLAIN) }, target = target) else Modifier)
            .background(if (dropping) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent)
            .pointerInput(day) { detectTapGestures { selected = null } },
    ) {
        (1 until LAST_HOUR - FIRST_HOUR).forEach { h ->
            Box(Modifier.offset(y = hourHeight * h).fillMaxWidth().height(1.dp).background(outline))
        }
        val colWidth = maxWidth
        val moving = drag?.mode == DragMode.MOVE
        val ghostOf = if (moving && preview != null && !crossing) preview else incoming
        if (ghostOf != null) {
            val ghost = if (ghostOf.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
            ghostOf.own.forEach { id ->
                val span = ghostOf.placed[id] ?: return@forEach
                val top = hourHeight * (span.start.coerceAtLeast(0) / 60f)
                val height = hourHeight * ((span.end.coerceAtMost(24 * 60) - span.start.coerceAtLeast(0)).coerceAtLeast(10) / 60f)
                Box(
                    Modifier.offset(y = top).fillMaxWidth().height(height).padding(horizontal = 2.dp, vertical = 1.dp)
                        .zIndex(1f)
                        .clip(RoundedCornerShape(if (rich) 14.dp else 8.dp))
                        .background(ghost.copy(alpha = 0.10f))
                        .drawBehind {
                            drawRoundRect(
                                color = ghost,
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius((if (rich) 14.dp else 8.dp).toPx()),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = 1.5.dp.toPx(),
                                    pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                                ),
                            )
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    ghostOf.labels[id]?.let { title ->
                        Text(
                            "$title · ${day.date.atStartOfDay().plusMinutes(span.start.toLong()).format(timeFormat)}" + (if (id == ghostOf.lead) ghostOf.note?.let { " · $it" }.orEmpty() else ""),
                            color = ghost, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        placed.forEachIndexed { index, p ->
            if (p.short) return@forEachIndexed
            key(index) {
            val id = index.toLong()
            val slot = slots.firstOrNull { it.id == id }
            val active = preview != null && id in preview.own
            val follows = active && moving && !crossing
            val span = if (follows) Span(p.trueStart, p.trueEnd) else positions[id] ?: Span(p.trueStart, p.trueEnd)
            val invalid = active && preview?.ok == false
            val startMin by androidx.compose.animation.core.animateFloatAsState(span.start.coerceAtLeast(0).toFloat(), label = "start")
            val lengthMin by androidx.compose.animation.core.animateFloatAsState((span.end.coerceAtMost(24 * 60) - span.start.coerceAtLeast(0)).coerceAtLeast(5).toFloat(), label = "length")
            val top = hourHeight * ((if (follows) span.start.coerceAtLeast(0).toFloat() else startMin) / 60f)
            val height = hourHeight * ((if (follows) (span.end.coerceAtMost(24 * 60) - span.start.coerceAtLeast(0)).coerceAtLeast(5).toFloat() else lengthMin) / 60f)
            val focus = active || selected == id
            val lanes = if (focus || p.background) 1 else p.lanes
            val lane = if (focus || p.background) 0 else p.lane
            val width = colWidth / lanes
            val (bg0, fg0) = when (val it = p.item) {
                is AgendaItem.Event -> calendarTint(it.event.color).let { t -> t.container to t.content }
                is AgendaItem.Reminder -> energyTint(it.energy).let { t -> t.container to t.content }
            }
            val bg = if (invalid) MaterialTheme.colorScheme.errorContainer else if (p.background) bg0.copy(alpha = if (active) 0.55f else 0.45f) else bg0
            val fg = if (invalid) MaterialTheme.colorScheme.onErrorContainer else fg0
            val lifted = if (follows) Modifier.zIndex(3f).shadow(10.dp, RoundedCornerShape(14.dp)) else if (focus) Modifier.zIndex(2f).shadow(8.dp, RoundedCornerShape(14.dp)) else if (p.background) Modifier.zIndex(-1f) else Modifier
            val follow = if (follows) Modifier.offset { IntOffset(0, live.floatValue.roundToInt()) } else if (active && crossing) Modifier.alpha(0.35f) else Modifier
            val carry = canCarry(index) && tags[index]?.secondary != true
            val movable = carry || slot?.movable == true
            val editable = edit != null && (slot != null || carry)
            val gestures = when {
                !editable -> Modifier
                !movable -> Modifier.pointerInput(day, id) {
                    detectTapGestures(
                        onTap = { onOpen(p.item) },
                        onLongPress = { edit!!.onRefuse("${p.item.title} stays put: ${whyOf(id)}.") },
                    )
                }
                else -> Modifier.pointerInput(day, id, "hold") {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { at ->
                            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                            selected = id
                            startDrag(id, DragMode.MOVE)
                            startX = origin.x + at.x
                            liveX.floatValue = startX
                            startScroll = scrolled()
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            liveX.floatValue = origin.x + change.position.x
                            dragBy(amount.y)
                            onEdge(liveX.floatValue)
                        },
                        onDragEnd = { onEdge(null); onCross(-1, null); commit() },
                        onDragCancel = { onEdge(null); onCross(-1, null); drag = null; live.floatValue = 0f; liveX.floatValue = 0f },
                    )
                }
            }
            val tap = when {
                !editable -> Modifier.clickable { onOpen(p.item) }
                movable -> Modifier.clickable { if (selected == id) selected = null else onOpen(p.item) }
                else -> Modifier
            }
            val label = if (focus) {
                val shown = positions[id] ?: span
                "${day.date.atStartOfDay().plusMinutes(shown.start.toLong()).format(timeFormat)} – ${day.date.atStartOfDay().plusMinutes(shown.end.toLong()).format(timeFormat)}" +
                    (if (active && id == preview?.lead) preview.note else null)?.let { " · $it" }.orEmpty()
            } else {
                null
            }
            if (follows && id == preview?.lead) {
                Text(
                    if (overlap) "Overlapping · tap to push" else "Tap to overlap",
                    modifier = Modifier.offset(x = colWidth / 2 - 60.dp, y = top - 34.dp).then(follow).zIndex(4f).width(120.dp)
                        .clip(CircleShape).background(if (overlap) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.inverseSurface)
                        .clickable { overlap = !overlap }.padding(vertical = 5.dp),
                    color = if (overlap) MaterialTheme.colorScheme.onTertiary else MaterialTheme.colorScheme.inverseOnSurface,
                    style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            if (selected == id && drag?.mode != DragMode.MOVE && slot?.flex != Flex.ATTACHED && mainOf(index).let { it == null || it == index } && movable) {
                listOf(DragMode.TOP, DragMode.BOTTOM).forEach { mode ->
                    val y = if (mode == DragMode.TOP) top - 12.dp else top + maxOf(height, 24.dp) - 12.dp
                    Box(
                        Modifier.offset(x = colWidth / 2 - 28.dp, y = y).width(56.dp).height(24.dp).zIndex(3f)
                            .pointerInput(day, id, mode) {
                                detectVerticalDragGestures(
                                    onDragStart = { startDrag(id, mode) },
                                    onVerticalDrag = { change, amount -> change.consume(); dragBy(amount) },
                                    onDragEnd = { commit() },
                                    onDragCancel = { drag = null; live.floatValue = 0f; liveX.floatValue = 0f },
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.width(36.dp).height(8.dp).clip(CircleShape).background(fg0).border(2.dp, bg0, CircleShape))
                    }
                }
            }
            if (rich) {
                val event = p.item as? AgendaItem.Event
                val declined = event?.event?.declined == true
                val shown = maxOf(height, 24.dp)
                val tall = shown >= 44.dp
                Row(
                    Modifier.offset(x = width * lane, y = top).then(follow).width(width).height(shown).padding(horizontal = 2.dp, vertical = 1.dp)
                        .then(lifted)
                        .clip(RoundedCornerShape(14.dp)).background(bg.copy(alpha = if (declined) 0.45f else bg.alpha))
                        .then(tap).then(gestures)
                        .padding(horizontal = 10.dp, vertical = if (tall) 7.dp else 0.dp),
                    verticalAlignment = if (tall) Alignment.Top else Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            (if (p.item is AgendaItem.Reminder) "○ " else "") + p.item.title,
                            color = fg, style = if (tall) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                            maxLines = if (height > hourHeight * 1.5f) 2 else 1, overflow = TextOverflow.Ellipsis,
                            textDecoration = if (declined) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                        )
                        if (tall || label != null) {
                            val time = label ?: (p.item.start?.format(timeFormat).orEmpty() + (event?.let { " – ${it.end.format(timeFormat)}" } ?: ""))
                            Text(
                                listOfNotNull(time, event?.event?.location).joinToString(" · "),
                                color = fg.copy(alpha = 0.8f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    val meet = event?.meet
                    if (meet != null && !declined && lanes == 1 && label == null && event.end.isAfter(LocalDateTime.now())) {
                        val context = androidx.compose.ui.platform.LocalContext.current
                        Text(
                            "Join",
                            modifier = Modifier.padding(start = 6.dp).clip(CircleShape).background(fg).clickable { context.openLink(meet) }.padding(horizontal = 12.dp, vertical = if (tall) 3.dp else 1.dp),
                            color = bg, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            } else {
            Column(
                Modifier.offset(x = width * lane, y = top).then(follow).width(width).height(height).padding(1.dp)
                    .then(lifted)
                    .clip(RoundedCornerShape(8.dp)).background(bg)
                    .then(tap).then(gestures)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            ) {
                Text(
                    (if (p.item is AgendaItem.Reminder) "○ " else "") + p.item.title,
                    color = fg, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = if (height > hourHeight) 3 else 1, overflow = TextOverflow.Ellipsis,
                )
                if (label != null) {
                    Text(label, color = fg, style = MaterialTheme.typography.labelSmall, maxLines = 2)
                } else if (height >= hourHeight * 0.75f) {
                    p.item.start?.let { Text(it.format(timeFormat), color = fg, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
                }
            }
            }
            }
        }
        val clusters = mutableListOf<MutableList<Placed>>()
        var clusterTop = 0.dp
        placed.filter { it.short }.sortedBy { it.startMin }.forEach { p ->
            val y = hourHeight * (p.startMin / 60f)
            if (clusters.isNotEmpty() && y < clusterTop + CHIP_HEIGHT * 2) {
                clusters.last() += p
            } else {
                clusters += mutableListOf(p)
                clusterTop = y
            }
        }
        clusters.forEach { c ->
            val top = hourHeight * (c.first().startMin / 60f)
            if (c.size <= 2) {
                var bottom = (-1000).dp
                c.forEach { p ->
                    val y = maxOf(hourHeight * (p.startMin / 60f), bottom + 1.dp)
                    bottom = y + CHIP_HEIGHT
                    ShortChip(p.item, y, onOpen)
                }
            } else {
                ShortChip(c.first().item, top, onOpen)
                Text(
                    "+${c.size - 1} more",
                    modifier = Modifier.offset(y = top + CHIP_HEIGHT + 1.dp).height(CHIP_HEIGHT)
                        .clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.secondaryContainer)
                        .clickable { onMore(day.date) }.padding(horizontal = 6.dp, vertical = 1.dp),
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
        val dash = MaterialTheme.colorScheme.outline
        suggestions.forEach { g ->
            val top = hourHeight * ((g.start.hour * 60 + g.start.minute) / 60f)
            val height = (hourHeight * (g.minutes / 60f)).coerceAtLeast(26.dp)
            Row(
                Modifier.offset(y = top).fillMaxWidth().height(height).padding(horizontal = 2.dp, vertical = 1.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .drawBehind {
                        drawRoundRect(
                            color = dash,
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(14.dp.toPx()),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                width = 1.dp.toPx(),
                                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
                            ),
                        )
                    }
                    .clickable { onFit(g) }
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "+ ${emojiFor(g.schedule.name)} ${g.schedule.name} fits here · ${io.github.cst1.remindr.ui.today.hm(g.minutes.toLong())}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isToday) {
            val t = java.time.Instant.ofEpochMilli(now).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
            val y = hourHeight * ((t.hour * 60 + t.minute) / 60f)
            Box(Modifier.offset(y = y - 1.dp).fillMaxWidth().height(2.dp).background(MaterialTheme.colorScheme.error))
            Box(Modifier.offset(x = (-4).dp, y = y - 4.dp).width(8.dp).height(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.error))
        }
    }
}

class GridEdit(val onReflow: (List<Moved>) -> Unit, val onRefuse: (String) -> Unit, val onTask: ((String, LocalDateTime) -> Unit)? = null)

data class Moved(val event: AgendaItem.Event, val start: LocalDateTime, val end: LocalDateTime)

private enum class DragMode { MOVE, TOP, BOTTOM }

private data class Drag(val id: Long, val mode: DragMode, val step: Int, val days: Int = 0)

private data class Preview(
    val placed: Map<Long, Span>,
    val ok: Boolean,
    val blocker: Long?,
    val note: String?,
    val lead: Long,
    val own: Set<Long>,
    val labels: Map<Long, String> = emptyMap(),
)

private const val WALL = 100_000L

private fun limitNote(limit: Limit?): String? = when (limit) {
    Limit.WINDOW_START -> "earliest it can be"
    Limit.WINDOW_END -> "latest it can be"
    Limit.DRIFT -> "as far as it can move"
    Limit.MIN_LENGTH -> "shortest it can be"
    Limit.DAY -> "edge of the day"
    null -> null
}

private fun refusal(r: Plan, held: Long, slots: List<Slot>, title: (Long) -> String, why: (Long) -> String?): String {
    val blocker = r.blocker!!
    val name = title(blocker)
    val limits = slots.firstOrNull { it.id == blocker }?.limits
    val clock = { m: Int -> "%02d:%02d".format(m / 60 % 24, m % 60) }
    return when (r.refusal) {
        Refusal.WALL -> "$name stays put: ${why(blocker)}"
        Refusal.OUT_OF_DAY -> if (blocker == held || blocker == r.lead) "That would leave the day" else "No room: $name would be pushed out of the day"
        Refusal.WINDOW -> "No room: $name has to stay between ${limits?.window?.let { clock(it.start) }} and ${limits?.window?.let { clock(it.end) }}"
        Refusal.DRIFT -> "No room: $name can only move ${limits?.maxShift?.let { if (it % 60 == 0) "${it / 60} h" else "$it min" }}"
        Refusal.ATTACHED -> "$name follows ${title(r.lead)}: resize that instead"
        null -> "That doesn't fit"
    }
}
