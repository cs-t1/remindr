package io.github.cst1.remindr.ui.agenda

import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Close
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.draganddrop.dragAndDropSource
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.domain.DayLoad
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.Load
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.cst1.remindr.domain.EnergyCurve
import io.github.cst1.remindr.domain.GapSuggestion
import io.github.cst1.remindr.domain.QuickSchedule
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

data class AgendaExtras(
    val curve: EnergyCurve = EnergyCurve.DEFAULT,
    val energy: Energy? = null,
    val schedules: List<QuickSchedule> = emptyList(),
)

const val MODE_DAY = 0
const val MODE_THREE = 1
const val MODE_LIST = 2

class AgendaViewModel(private val c: AppContainer) : ViewModel() {
    private val pokes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val horizon = MutableStateFlow(DAYS)
    val days: StateFlow<List<AgendaDay>> = merge(c.calendar.changes(), c.reminders.open().map { }, c.settings.settings.map { }, pokes, horizon.map { })
        .conflate()
        .map { c.loadAgenda(LocalDate.now(), horizon.value) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val extras: StateFlow<AgendaExtras> = merge(c.settings.settings.map { }, c.db.checkIns().since(0).map { })
        .conflate()
        .map {
            val (energy, curve, _) = c.energyNow()
            AgendaExtras(curve, energy, c.settings.current().quickSchedules)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AgendaExtras())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val undoable = MutableSharedFlow<Pair<String, suspend () -> Unit>>(extraBufferCapacity = 2)
    val quickAdd = QuickAdd(c, viewModelScope) { messages.tryEmit(it); refresh() }

    fun refresh() {
        pokes.tryEmit(Unit)
    }

    val reloading = MutableStateFlow(false)

    val tasks: StateFlow<List<io.github.cst1.remindr.data.tasks.TaskItem>> = merge(pokes, c.calendar.changes())
        .conflate()
        .map {
            val p = c.tasks.provider()?.takeIf { c.tasks.granted(it) }
            val planned = runCatching { c.planning.planned().keys }.getOrDefault(emptySet())
            p?.let { c.tasks.open(it) }.orEmpty().filter { it.uid != null && it.uid !in planned }.distinctBy { it.uid }
                .sortedWith(compareBy({ it.due ?: java.time.LocalDateTime.MAX }, { it.title.lowercase() }))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch { runCatching { c.planning.autoIfNeeded() } }
    }

    fun timebox(key: String, start: java.time.LocalDateTime) {
        val t = tasks.value.firstOrNull { it.key == key } ?: return
        viewModelScope.launch {
            val o = c.planning.timebox(t, start) ?: return@launch
            c.nextUp.refresh()
            c.refreshWidgets()
            refresh()
            val undo = o.undo
            if (undo == null) messages.tryEmit(o.text) else undoable.tryEmit(o.text to { undo(); refresh() })
        }
    }

    fun reload() {
        if (reloading.value) return
        reloading.value = true
        viewModelScope.launch {
            c.calendar.requestSync()
            refresh()
            kotlinx.coroutines.delay(1_500)
            refresh()
            reloading.value = false
        }
    }

    fun extend() {
        if (horizon.value < MAX_DAYS) horizon.value += DAYS
    }

    fun fit(s: GapSuggestion) {
        viewModelScope.launch {
            val calendar = c.calendar.resolve(s.schedule.calendar, emptyList(), c.settings.current().defaultCalendarId)
            if (calendar == null) {
                messages.tryEmit("No calendar you can write to")
                return@launch
            }
            val id = c.calendar.insert(
                io.github.cst1.remindr.data.calendar.NewEvent(calendar, s.schedule.name, s.start, s.end, allDay = false, energy = s.schedule.energy, alertMinutes = 5),
            )
            c.nextUp.refresh()
            c.refreshWidgets()
            refresh()
            undoable.tryEmit("${s.schedule.name} added at ${s.start.format(io.github.cst1.remindr.ui.common.timeFormat)}" to {
                c.calendar.delete(id)
                c.nextUp.refresh()
                c.refreshWidgets()
                refresh()
            })
        }
    }

    fun reflow(moves: List<Moved>) {
        if (moves.isEmpty()) return
        viewModelScope.launch {
            val before = moves.mapNotNull { m ->
                val id = if (m.event.event.recurring) {
                    c.calendar.moveOccurrence(m.event.event.eventId, m.event.event.begin, m.start, m.end) ?: return@mapNotNull null
                } else {
                    c.calendar.move(m.event.event.eventId, m.start, m.end)
                    m.event.event.eventId
                }
                Triple(id, m.event.start, m.event.end)
            }
            if (before.size < moves.size) messages.tryEmit("Some repeating events couldn't be moved")
            c.nextUp.refresh()
            c.refreshWidgets()
            refresh()
            val main = moves.first()
            val fmt = io.github.cst1.remindr.ui.common.timeFormat
            val resized = java.time.Duration.between(main.start, main.end) != java.time.Duration.between(main.event.start, main.event.end)
            val text = (if (resized) "${main.event.title} now ${main.start.format(fmt)}–${main.end.format(fmt)}" else "${main.event.title} moved to ${if (main.start.toLocalDate() != main.event.start.toLocalDate()) main.start.format(java.time.format.DateTimeFormatter.ofPattern("EEE d ")) else ""}${main.start.format(fmt)}") +
                if (moves.size > 1) " · ${moves.size - 1} more shifted" else ""
            undoable.tryEmit(text to {
                before.forEach { (id, start, end) -> c.calendar.move(id, start, end) }
                c.nextUp.refresh()
                c.refreshWidgets()
                refresh()
            })
        }
    }

    fun toggle(item: AgendaItem.Reminder) {
        viewModelScope.launch { c.actions.completeReminder(item.reminder.id) }
    }

    companion object {
        const val DAYS = 60
        const val MAX_DAYS = 730
    }
}

@Composable
fun AgendaScreen(sharedText: String?) {
    val c = LocalContext.current.container
    val vm: AgendaViewModel = viewModel { AgendaViewModel(c) }
    val snackbar = remember { SnackbarHostState() }
    var openItem by remember { mutableStateOf<AgendaItem?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(Unit) {
        vm.undoable.collect { (text, undo) ->
            val r = snackbar.showSnackbar(text, actionLabel = "Undo", duration = androidx.compose.material3.SnackbarDuration.Long)
            if (r == androidx.compose.material3.SnackbarResult.ActionPerformed) scope.launch { undo() }
        }
    }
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
    val extras by vm.extras.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf(LocalDate.now()) }
    var mode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(if (header) MODE_DAY else MODE_LIST) }
    val strip = rememberLazyListState()
    val edit = remember(vm) { GridEdit(onReflow = vm::reflow, onRefuse = { vm.messages.tryEmit(it) }, onTask = vm::timebox) }
    val openTasks by vm.tasks.collectAsStateWithLifecycle()
    val dayPager = androidx.compose.foundation.pager.rememberPagerState { days.size.coerceAtLeast(1) }
    val stripFirst by remember { androidx.compose.runtime.derivedStateOf { strip.firstVisibleItemIndex } }
    LaunchedEffect(stripFirst, mode) {
        if (mode == MODE_THREE) {
            days.getOrNull(stripFirst)?.let { selected = it.date }
            if (stripFirst > days.size - 10) vm.extend()
        }
    }
    LaunchedEffect(dayPager.currentPage, mode) {
        if (mode == MODE_DAY) days.getOrNull(dayPager.currentPage)?.let { selected = it.date }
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
        val index = days.indexOfFirst { it.date == date }.coerceAtLeast(0)
        when (mode) {
            MODE_DAY -> scope.launch { dayPager.animateScrollToPage(index) }
            MODE_THREE -> scope.launch { strip.animateScrollToItem(index) }
            else -> {
                val target = indexOfDay.entries.filter { !it.key.isBefore(date) }.minByOrNull { it.key }?.value
                target?.let { scope.launch { list.animateScrollToItem(it) } }
            }
        }
    }

    var pendingJump by remember { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(mode, pendingJump) {
        if (mode == MODE_LIST) pendingJump?.let {
            pendingJump = null
            jumpTo(it)
        }
    }

    val reloading by vm.reloading.collectAsStateWithLifecycle()
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    fun pick(m: Int) {
        mode = m
        val index = days.indexOfFirst { it.date == selected }.coerceAtLeast(0)
        when (m) {
            MODE_DAY -> scope.launch { dayPager.scrollToPage(index) }
            MODE_THREE -> scope.launch { strip.scrollToItem(index) }
            else -> pendingJump = selected
        }
    }
    val full = header && !LocalDense.current.dense
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = if (header) 6.dp else 2.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (full) {
                Column(Modifier.weight(1f)) {
                    Text(
                        selected.format(DateTimeFormatter.ofPattern(if (mode == MODE_DAY) "EEE d MMM" else "MMM yyyy")),
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    if (mode == MODE_DAY) days.firstOrNull { it.date == selected }?.let { d ->
                        val busy = d.items.filterIsInstance<AgendaItem.Event>().filter { !it.allDay && !it.event.declined }
                            .sumOf { java.time.Duration.between(it.start, it.end).toMinutes() }
                        Text(
                            if (busy == 0L) "Free day" else "${d.load.label} · ${io.github.cst1.remindr.ui.today.hm(busy)} booked",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                io.github.cst1.remindr.ui.common.ChoiceRow(listOf("Day", "3d", "List"), mode, ::pick, Modifier.padding(start = 8.dp).width(132.dp), compact = true)
                androidx.compose.material3.IconButton(onClick = { query = if (query == null) "" else null }) {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Search, contentDescription = "Search")
                }
                androidx.compose.material3.IconButton(onClick = vm::reload) {
                    val turn = androidx.compose.animation.core.rememberInfiniteTransition(label = "reload")
                    val angle by turn.animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(800, easing = androidx.compose.animation.core.LinearEasing)), label = "angle")
                    androidx.compose.material3.Icon(
                        androidx.compose.material.icons.Icons.Rounded.Refresh, contentDescription = "Reload calendars",
                        modifier = Modifier.graphicsLayer { rotationZ = if (reloading) angle else 0f },
                    )
                }
                if (onAdd != null) {
                    androidx.compose.material3.FilledTonalIconButton(onClick = onAdd) {
                        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Add, contentDescription = "New event")
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
                io.github.cst1.remindr.ui.common.ChoiceRow(listOf("Day", "3 days", "List"), mode, ::pick, Modifier.width(196.dp), compact = true)
            }
        }
        query?.let { q ->
            androidx.compose.material3.OutlinedTextField(
                value = q,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 6.dp),
                placeholder = { Text("Search events") },
                singleLine = true,
                leadingIcon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Search, contentDescription = null) },
                trailingIcon = {
                    androidx.compose.material3.IconButton(onClick = { query = null }) {
                        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Rounded.Close, contentDescription = "Close search")
                    }
                },
                shape = CircleShape,
            )
            if (q.isNotBlank()) {
                val hits = days.flatMap { d -> d.items.filterIsInstance<AgendaItem.Event>().filter { it.start.toLocalDate() == d.date || d == days.first() } }
                    .distinctBy { it.key }
                    .filter { e -> listOfNotNull(e.title, e.event.location, e.event.description).any { it.contains(q.trim(), ignoreCase = true) } }
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "count") {
                        Text(
                            if (hits.isEmpty()) "Nothing matches “${q.trim()}”" else "${hits.size} match${if (hits.size == 1) "" else "es"}",
                            style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                        )
                    }
                    var lastDate: LocalDate? = null
                    hits.forEach { e ->
                        val date = e.start.toLocalDate()
                        if (date != lastDate) {
                            lastDate = date
                            item(key = "sh$date") { DayHeader(date) }
                        }
                        item(key = "s${e.key}") { SoftCard(e, onClick = { onOpen(e) }) }
                    }
                }
                return@Column
            }
        }
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            itemsIndexed(days.take(21), key = { _, d -> d.date.toString() }) { _, d ->
                DayPill(d, selected = if (mode == MODE_THREE) d.date >= selected && d.date < selected.plusDays(3) else d.date == selected) { jumpTo(d.date) }
            }
        }
        if (full && mode != MODE_LIST && openTasks.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 6.dp),
            ) {
                item(key = "hint") {
                    Text("Hold a task, drag it onto the day", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 1.dp, end = 2.dp).width(100.dp), maxLines = 3)
                }
                itemsIndexed(openTasks, key = { _, t -> t.key }) { _, t ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.dragAndDropSource { _ ->
                            androidx.compose.ui.draganddrop.DragAndDropTransferData(android.content.ClipData.newPlainText("task", t.key))
                        },
                    ) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("○ ${t.title}", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
                            Text("  ${io.github.cst1.remindr.ui.today.hm((t.length ?: 30).toLong())}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        if (mode == MODE_THREE) {
            DayStrip(days, strip, edit = edit, onOpen = onOpen, onMore = { d ->
                mode = MODE_LIST
                pendingJump = d
            }, modifier = Modifier.fillMaxSize().padding(top = 4.dp))
            return@Column
        }
        if (mode == MODE_DAY) {
            DayGridPager(days, dayPager, span = 1, edit = edit, onOpen = onOpen, onMore = { d ->
                mode = MODE_LIST
                pendingJump = d
            }, modifier = Modifier.fillMaxSize().padding(top = 4.dp), extras = extras, onFit = vm::fit, onLegend = {
                vm.messages.tryEmit("Side bar: your usual energy by hour. Amber high, blue medium, grey low.")
            })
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
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLowest,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
    ) {
        Column(Modifier.padding(horizontal = 11.dp, vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault()), style = MaterialTheme.typography.labelSmall)
            Text(day.date.dayOfMonth.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            val load = day.load
            val dark = androidx.compose.foundation.isSystemInDarkTheme()
            val on = when (load) {
                Load.HEAVY -> if (dark) androidx.compose.ui.graphics.Color(0xFFFF8FA8) else androidx.compose.ui.graphics.Color(0xFFD84A6B)
                Load.MODERATE -> if (dark) androidx.compose.ui.graphics.Color(0xFFFFD166) else androidx.compose.ui.graphics.Color(0xFFE0A100)
                else -> if (dark) androidx.compose.ui.graphics.Color(0xFF7FE0B0) else androidx.compose.ui.graphics.Color(0xFF2FA36B)
            }
            val off = (if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface).copy(alpha = 0.22f)
            Row(
                Modifier.padding(top = 1.dp).semantics { contentDescription = "${load.label} day" },
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                (1..3).forEach { i ->
                    Surface(Modifier.width(5.dp).height((3 + i * 2).dp), shape = RoundedCornerShape(2.dp), color = if (i <= load.ordinal) on else off) {}
                }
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
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (date == today || date == today.plusDays(1)) {
            Spacer(Modifier.width(8.dp))
            Text(date.format(DateTimeFormatter.ofPattern("EEE d MMM")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
