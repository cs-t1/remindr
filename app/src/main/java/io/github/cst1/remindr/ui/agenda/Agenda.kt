package io.github.cst1.remindr.ui.agenda

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.rounded.Add
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.container
import io.github.cst1.remindr.ui.AgendaDay
import io.github.cst1.remindr.ui.AgendaItem
import io.github.cst1.remindr.ui.QuickAdd
import io.github.cst1.remindr.ui.QuickAddScaffold
import io.github.cst1.remindr.ui.common.LocalDense
import io.github.cst1.remindr.ui.common.QuickAddBar
import io.github.cst1.remindr.ui.common.SoftCard
import io.github.cst1.remindr.ui.loadAgenda
import io.github.cst1.remindr.ui.sheets.ItemSheet
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

class AgendaViewModel(private val c: AppContainer) : ViewModel() {
    private val pokes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val days: StateFlow<List<AgendaDay>> = merge(c.calendar.changes(), c.reminders.open().map { }, c.settings.settings.map { }, pokes)
        .conflate()
        .map { c.loadAgenda(LocalDate.now(), DAYS) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val quickAdd = QuickAdd(c, viewModelScope) { messages.tryEmit(it); refresh() }

    fun refresh() {
        pokes.tryEmit(Unit)
    }

    fun toggle(item: AgendaItem.Reminder) {
        viewModelScope.launch { c.actions.completeReminder(item.reminder.id) }
    }

    companion object {
        const val DAYS = 60
    }
}

@Composable
fun AgendaScreen(sharedText: String?) {
    val c = LocalContext.current.container
    val vm: AgendaViewModel = viewModel { AgendaViewModel(c) }
    val snackbar = remember { SnackbarHostState() }
    var openItem by remember { mutableStateOf<AgendaItem?>(null) }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(sharedText) { sharedText?.let(vm.quickAdd::onText) }

    val adding = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    QuickAddScaffold(vm.quickAdd, snackbar, null, expanded = adding) { padding ->
        AgendaList(vm, Modifier.fillMaxSize().padding(padding), onOpen = { openItem = it }, header = true, onAdd = { adding.value = !adding.value })
    }
    openItem?.let { ItemSheet(it, onDismiss = { openItem = null; vm.refresh() }) }
}

@Composable
fun AgendaList(vm: AgendaViewModel, modifier: Modifier = Modifier, onOpen: (AgendaItem) -> Unit, header: Boolean = false, onAdd: (() -> Unit)? = null) {
    val days by vm.days.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(LocalDate.now()) }
    var mode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    val pager = androidx.compose.foundation.pager.rememberPagerState { (days.size - 2).coerceAtLeast(1) }
    LaunchedEffect(pager.currentPage, mode) {
        if (mode == 1) days.getOrNull(pager.currentPage)?.let { selected = it.date }
    }
    val indexOfDay = remember(days) {
        val map = HashMap<LocalDate, Int>()
        var i = 0
        days.forEach { d ->
            if (d.items.isNotEmpty() || d.date == LocalDate.now()) {
                map[d.date] = i
                i += 1 + d.items.size
            }
        }
        map
    }

    fun jumpTo(date: LocalDate) {
        selected = date
        if (mode == 1) {
            val idx = days.indexOfFirst { it.date == date }.coerceIn(0, (days.size - 3).coerceAtLeast(0))
            scope.launch { pager.animateScrollToPage(idx) }
        } else {
            val target = indexOfDay.entries.filter { !it.key.isBefore(date) }.minByOrNull { it.key }?.value
            target?.let { scope.launch { list.animateScrollToItem(it) } }
        }
    }

    var pendingJump by remember { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(mode, pendingJump) {
        if (mode == 0) pendingJump?.let {
            pendingJump = null
            jumpTo(it)
        }
    }

    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = if (header) 12.dp else 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (header && !LocalDense.current.dense) {
                Text(
                    selected.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Medium,
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            io.github.cst1.remindr.ui.common.ChoiceRow(
                listOf("List", "3 days"), mode,
                { m ->
                    mode = m
                    if (m == 1) {
                        val idx = days.indexOfFirst { it.date == selected }.coerceIn(0, (days.size - 3).coerceAtLeast(0))
                        scope.launch { pager.scrollToPage(idx) }
                    }
                },
                Modifier.width(200.dp),
            )
            if (onAdd != null && !LocalDense.current.dense) {
                Spacer(Modifier.width(8.dp))
                androidx.compose.material3.FilledTonalIconButton(onClick = onAdd) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Add, contentDescription = "New event")
                }
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(days.take(21), key = { _, d -> d.date.toString() }) { _, d ->
                DayPill(d, selected = if (mode == 1) d.date >= selected && d.date < selected.plusDays(3) else d.date == selected) { jumpTo(d.date) }
            }
        }
        if (mode == 1) {
            ThreeDayPager(days, pager, onOpen, onMore = { d ->
                mode = 0
                pendingJump = d
            }, modifier = Modifier.fillMaxSize().padding(top = 8.dp))
            return@Column
        }
        var drag by remember { mutableStateOf(0f) }
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().pointerInput(days) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = 0f },
                    onHorizontalDrag = { _, dx -> drag += dx },
                    onDragEnd = {
                        if (kotlin.math.abs(drag) > 120f) jumpTo(selected.plusDays(if (drag < 0) 1 else -1).coerceAtLeast(LocalDate.now()))
                    },
                )
            },
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            days.filter { it.items.isNotEmpty() || it.date == LocalDate.now() }.forEach { day ->
                item(key = "h${day.date}") { DayHeader(day.date) }
                if (day.items.isEmpty()) {
                    item(key = "empty${day.date}") {
                        Text("Nothing planned", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
                    }
                }
                var lastEnd: java.time.LocalDateTime? = null
                day.items.forEach { item ->
                    val ev = item as? AgendaItem.Event
                    if (ev != null && !ev.allDay) {
                        val le = lastEnd
                        if (le != null && ev.start.toLocalDate() == day.date) {
                            val gap = java.time.Duration.between(le, ev.start).toMinutes()
                            if (gap >= 20) item(key = "gap${day.date}-${item.key}") { GapRow(gap) }
                        }
                        if (le == null || ev.end.isAfter(le)) lastEnd = ev.end
                    }
                    item(key = "${day.date}-${item.key}", contentType = item::class) {
                        SoftCard(item, onClick = { onOpen(item) }, onToggle = (item as? AgendaItem.Reminder)?.let { r -> { vm.toggle(r) } })
                    }
                }
            }
        }
    }
}

@Composable
private fun GapRow(minutes: Long) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(Modifier.weight(1f).height(1.dp), color = MaterialTheme.colorScheme.outlineVariant) {}
        Text(
            "  ${io.github.cst1.remindr.ui.today.hm(minutes)} free  ",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Surface(Modifier.weight(1f).height(1.dp), color = MaterialTheme.colorScheme.outlineVariant) {}
    }
}

@Composable
private fun DayPill(day: AgendaDay, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.inverseSurface else MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = if (selected) MaterialTheme.colorScheme.inverseOnSurface else MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), style = MaterialTheme.typography.labelSmall)
            Text(day.date.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                day.items.filterIsInstance<AgendaItem.Event>().take(3).forEach {
                    Surface(Modifier.size(5.dp), shape = CircleShape, color = androidx.compose.ui.graphics.Color(it.event.color or 0xFF000000.toInt())) {}
                }
                if (day.items.isEmpty()) Spacer(Modifier.size(5.dp))
            }
        }
    }
}

@Composable
private fun DayHeader(date: LocalDate) {
    val today = LocalDate.now()
    val label = when (date) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> date.format(DateTimeFormatter.ofPattern("EEEE d MMMM"))
    }
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 10.dp), verticalAlignment = Alignment.Bottom) {
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
        if (date == today || date == today.plusDays(1)) {
            Spacer(Modifier.width(8.dp))
            Text(date.format(DateTimeFormatter.ofPattern("EEE d MMM")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
