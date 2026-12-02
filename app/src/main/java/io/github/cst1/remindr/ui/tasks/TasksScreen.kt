package io.github.cst1.remindr.ui.tasks

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.EventBusy
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Weekend
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.container
import io.github.cst1.remindr.data.tasks.TaskItem
import io.github.cst1.remindr.data.tasks.TaskList
import io.github.cst1.remindr.data.tasks.TaskProvider
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.EnergyModel
import io.github.cst1.remindr.ui.common.CheckCircle
import io.github.cst1.remindr.ui.common.ChoiceRow
import io.github.cst1.remindr.ui.common.LocalDense
import io.github.cst1.remindr.ui.common.PillTint
import io.github.cst1.remindr.ui.common.ScreenHeader
import io.github.cst1.remindr.ui.common.StatTile
import io.github.cst1.remindr.ui.common.container
import io.github.cst1.remindr.ui.common.content
import io.github.cst1.remindr.ui.common.SectionLabel
import io.github.cst1.remindr.ui.common.Tile
import io.github.cst1.remindr.ui.common.openLink
import io.github.cst1.remindr.ui.common.timeFormat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters

data class TasksState(
    val loading: Boolean = true,
    val provider: TaskProvider? = null,
    val granted: Boolean = false,
    val lists: List<TaskList> = emptyList(),
    val tasks: List<TaskItem> = emptyList(),
    val planned: Map<String, LocalDateTime> = emptyMap(),
)

data class TaskMessage(val text: String, val undo: (() -> Unit)? = null)

@OptIn(ExperimentalCoroutinesApi::class)
class TasksViewModel(private val c: AppContainer) : ViewModel() {
    private val pokes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val state: StateFlow<TasksState> = pokes.onStart { emit(Unit) }.flatMapLatest {
        val p = c.tasks.provider()
        if (p == null || !c.tasks.granted(p)) {
            flowOf(TasksState(loading = false, provider = p))
        } else {
            merge(c.tasks.changes(p), c.calendar.changes()).conflate().map {
                val planned = runCatching { c.planning.planned().mapValues { (_, e) -> e.begin.atZone(ZoneId.systemDefault()).toLocalDateTime() } }.getOrDefault(emptyMap())
                TasksState(false, p, true, c.tasks.lists(p), c.tasks.open(p), planned)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TasksState())
    val messages = MutableSharedFlow<TaskMessage>(extraBufferCapacity = 4)

    fun refresh() {
        pokes.tryEmit(Unit)
    }

    init {
        viewModelScope.launch { runCatching { c.planning.autoIfNeeded() } }
    }

    fun plan() {
        viewModelScope.launch {
            val o = c.planning.plan() ?: return@launch
            refresh()
            messages.tryEmit(TaskMessage(o.text, o.undo?.let { u -> { viewModelScope.launch { u(); refresh() } } }))
        }
    }

    fun setLength(t: TaskItem, minutes: Int?) = withProvider { p ->
        if (!c.tasks.setLength(p, t, minutes)) messages.tryEmit(TaskMessage("Couldn't update the task"))
    }

    private fun withProvider(block: suspend (TaskProvider) -> Unit) {
        val p = state.value.provider ?: return
        viewModelScope.launch { block(p) }
    }

    fun complete(t: TaskItem) = withProvider { p ->
        if (c.tasks.complete(p, t, true)) {
            runCatching { c.planning.clear(t) }
            messages.tryEmit(TaskMessage("Done: ${t.title}") { withProvider { c.tasks.complete(it, t, false) } })
        } else {
            messages.tryEmit(TaskMessage("Couldn't update the task"))
        }
    }

    fun schedule(t: TaskItem, due: LocalDateTime?, allDay: Boolean) = withProvider { p ->
        val ok = c.tasks.schedule(p, t, due, allDay)
        messages.tryEmit(TaskMessage(if (ok) describeChange(due, allDay) else "Couldn't reschedule the task"))
    }

    fun add(listId: Long, title: String, due: LocalDate?) = withProvider { p ->
        messages.tryEmit(TaskMessage(if (c.tasks.add(p, listId, title, due)) "Task added" else "Couldn't add the task"))
    }

    suspend fun bestSlot(): LocalDateTime? {
        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val (_, curve, _) = c.energyNow()
        val busy = c.calendar.instances(now, now.plusSeconds(2 * 86_400L)).filter { !it.allDay && !it.declined }.map {
            EnergyModel.Busy(it.begin.atZone(zone).toLocalDateTime(), it.end.atZone(zone).toLocalDateTime())
        }
        return EnergyModel.suggestSlot(Energy.MEDIUM, 30, curve, busy, LocalDateTime.now().plusMinutes(10), days = 2)
    }

    private fun describeChange(due: LocalDateTime?, allDay: Boolean) = when (due) {
        null -> "Date removed"
        else -> "Scheduled for ${dueLabel(due, allDay)}"
    }
}

private val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM")

private fun dueLabel(due: LocalDateTime, allDay: Boolean): String {
    val today = LocalDate.now()
    val day = when (due.toLocalDate()) {
        today -> "today"
        today.plusDays(1) -> "tomorrow"
        else -> due.toLocalDate().format(dayFormat)
    }
    return if (allDay) day else "$day ${due.format(timeFormat)}"
}

private enum class Group(val label: String) { OVERDUE("Overdue"), TODAY("Today"), TOMORROW("Tomorrow"), WEEK("Next 7 days"), LATER("Later"), NONE("No date") }

private fun groupOf(t: TaskItem, today: LocalDate): Group {
    val d = t.due?.toLocalDate() ?: return Group.NONE
    return when {
        d.isBefore(today) -> Group.OVERDUE
        d == today -> Group.TODAY
        d == today.plusDays(1) -> Group.TOMORROW
        d.isBefore(today.plusDays(8)) -> Group.WEEK
        else -> Group.LATER
    }
}

@Composable
fun TasksScreen() {
    val c = LocalContext.current.container
    val vm: TasksViewModel = viewModel { TasksViewModel(c) }
    val s by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var filter by rememberSaveable { mutableStateOf<Long?>(null) }
    var only by rememberSaveable { mutableStateOf<Int?>(null) }
    var open by remember { mutableStateOf<TaskItem?>(null) }
    var adding by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        vm.messages.collect { m ->
            val r = snackbar.showSnackbar(m.text, actionLabel = if (m.undo != null) "Undo" else null, duration = androidx.compose.material3.SnackbarDuration.Long)
            if (r == SnackbarResult.ActionPerformed) m.undo?.invoke()
        }
    }
    val dense = LocalDense.current

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val today = LocalDate.now()
            val counts = s.tasks.groupingBy { groupOf(it, today) }.eachCount()
            val overdue = counts[Group.OVERDUE] ?: 0
            ScreenHeader(
                "Tasks",
                when {
                    !s.granted || s.lists.isEmpty() -> null
                    s.tasks.isEmpty() -> "All clear"
                    overdue > 0 -> "${s.tasks.size} open · $overdue overdue"
                    else -> "${s.tasks.size} open"
                },
            ) {
                if (s.granted && s.lists.isNotEmpty()) {
                    androidx.compose.material3.FilledTonalButton(onClick = vm::plan) { Text("Plan") }
                    Spacer(Modifier.width(6.dp))
                    FilledTonalIconButton(onClick = { adding = true }) { Icon(Icons.Rounded.Add, contentDescription = "New task") }
                }
            }
            when {
                s.loading -> Unit
                s.provider == null -> SetupCard()
                !s.granted -> PermissionCard(s.provider!!, vm::refresh)
                s.lists.isEmpty() -> Hint("No task lists yet", "In DAVx⁵, open your account, go to the CalDAV tab and tick the task lists you want on this phone.")
                else -> TaskList(s, filter, { filter = it }, only?.let { Group.entries[it] }, { g -> only = if (only == g?.ordinal) null else g?.ordinal }, onOpen = { open = it }, onDone = vm::complete)
            }
        }
    }

    open?.let { t ->
        ScheduleSheet(t, vm, onDismiss = { open = null })
    }
    if (adding) {
        AddTaskDialog(s.lists, filter ?: s.lists.first().id, onDismiss = { adding = false }) { list, title, due ->
            vm.add(list, title, due)
            adding = false
        }
    }
}

@Composable
private fun TaskList(
    s: TasksState,
    filter: Long?,
    onFilter: (Long?) -> Unit,
    only: Group?,
    onOnly: (Group?) -> Unit,
    onOpen: (TaskItem) -> Unit,
    onDone: (TaskItem) -> Unit,
) {
    val today = LocalDate.now()
    val inList = s.tasks.filter { filter == null || it.listId == filter }
    val all = inList.groupBy { groupOf(it, today) }
    val shown = inList.filter {
        val g = groupOf(it, today)
        only == null || g == only || (only == Group.WEEK && g == Group.TOMORROW)
    }
    val groups = shown.groupBy { groupOf(it, today) }.toSortedMap()
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "stats") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("${all[Group.OVERDUE]?.size ?: 0}", "Overdue", PillTint.ROSE, only == Group.OVERDUE, { onOnly(Group.OVERDUE) }, Modifier.weight(1f))
                StatTile("${all[Group.TODAY]?.size ?: 0}", "Today", PillTint.BUTTER, only == Group.TODAY, { onOnly(Group.TODAY) }, Modifier.weight(1f))
                StatTile("${(all[Group.TOMORROW]?.size ?: 0) + (all[Group.WEEK]?.size ?: 0)}", "This week", PillTint.SKY, only == Group.WEEK, { onOnly(Group.WEEK) }, Modifier.weight(1f))
            }
        }
        if (s.lists.size > 1) {
            item(key = "filters") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { FilterChip(selected = filter == null, onClick = { onFilter(null) }, label = { Text("All") }) }
                    items(s.lists, key = { it.id }) { l ->
                        FilterChip(
                            selected = filter == l.id,
                            onClick = { onFilter(if (filter == l.id) null else l.id) },
                            label = { Text(l.name) },
                            leadingIcon = { Box(Modifier.size(8.dp).background(Color(l.color or 0xFF000000.toInt()), CircleShape)) },
                        )
                    }
                }
            }
        }
        if (shown.isEmpty()) {
            item(key = "empty") { Hint("All clear", if (only != null) "Nothing ${only.label.lowercase()}." else "Nothing open in ${if (filter == null) "your task lists" else "this list"}.") }
        }
        groups.forEach { (group, tasks) ->
            item(key = "g${group.name}") { SectionLabel("${group.label} · ${tasks.size}") }
            val sorted = tasks.sortedWith(compareBy<TaskItem>({ it.due }, { if (it.priority == 0) 10 else it.priority }, { it.title.lowercase() }))
            items(sorted, key = { it.key }, contentType = { "task" }) { t ->
                TaskRow(t, overdue = group == Group.OVERDUE, showList = filter == null && s.lists.size > 1, planned = t.uid?.let { s.planned[it] }, onOpen = { onOpen(t) }, onDone = { onDone(t) })
            }
        }
    }
}

@Composable
private fun TaskRow(t: TaskItem, overdue: Boolean, showList: Boolean, planned: LocalDateTime?, onOpen: () -> Unit, onDone: () -> Unit) {
    var done by remember(t.key) { mutableStateOf(false) }
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (overdue) PillTint.ROSE.container().copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceContainerLowest,
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CheckCircle(checked = done, onClick = {
                done = true
                onDone()
            })
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull(
                    t.due?.let { dueLabel(it, t.allDay).replaceFirstChar(Char::uppercase) },
                    "Repeats".takeIf { t.recurring },
                    t.listName.takeIf { showList },
                ).joinToString(" · ")
                if (sub.isNotEmpty()) {
                    Text(
                        sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (overdue) PillTint.ROSE.content() else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                planned?.let {
                    Text("Planned ${dueLabel(it, false)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, maxLines = 1)
                }
            }
            t.length?.let {
                Spacer(Modifier.width(8.dp))
                Text(io.github.cst1.remindr.ui.today.hm(it.toLong()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(10.dp).background(Color(t.color or 0xFF000000.toInt()), CircleShape))
        }
    }
}

@Composable
private fun ScheduleSheet(t: TaskItem, vm: TasksViewModel, onDismiss: () -> Unit) {
    var best by remember { mutableStateOf<LocalDateTime?>(null) }
    var pickDate by remember { mutableStateOf(false) }
    var pickedDay by remember { mutableStateOf<LocalDate?>(null) }
    LaunchedEffect(t.key) { best = runCatching { vm.bestSlot() }.getOrNull() }
    val now = LocalDateTime.now()
    val today = now.toLocalDate()
    fun go(due: LocalDateTime?, allDay: Boolean) {
        vm.schedule(t, due, allDay)
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Column(Modifier.padding(horizontal = 24.dp)) {
                Text(t.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    listOfNotNull(t.listName, t.due?.let { "due ${dueLabel(it, t.allDay)}" }).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                t.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp)) }
                Text("How long it takes", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(15, 30, 45, 60, 90, 120).forEach { m ->
                        FilterChip(selected = t.length == m, onClick = { vm.setLength(t, if (t.length == m) null else m); onDismiss() }, label = { Text(io.github.cst1.remindr.ui.today.hm(m.toLong())) })
                    }
                }
                Text("Tasks with a length get a slot before their due date when you tap Plan.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(8.dp))
            }
            Option(Icons.Rounded.Check, "Mark done") {
                vm.complete(t)
                onDismiss()
            }
            Option(Icons.Rounded.Today, "Today") { go(today.atStartOfDay(), true) }
            if (now.toLocalTime().isBefore(LocalTime.of(17, 30))) {
                Option(Icons.Rounded.NightsStay, "This evening", today.atTime(18, 0).format(timeFormat)) { go(today.atTime(18, 0), false) }
            } else {
                val inAnHour = now.plusHours(1).withMinute(0).withSecond(0).withNano(0).plusHours(if (now.minute >= 30) 1 else 0)
                Option(Icons.Rounded.NightsStay, "Later today", inAnHour.format(timeFormat)) { go(inAnHour, false) }
            }
            Option(Icons.Rounded.WbSunny, "Tomorrow") { go(today.plusDays(1).atStartOfDay(), true) }
            if (today.dayOfWeek < DayOfWeek.FRIDAY) {
                val saturday = today.with(TemporalAdjusters.next(DayOfWeek.SATURDAY))
                Option(Icons.Rounded.Weekend, "This weekend", saturday.format(dayFormat)) { go(saturday.atStartOfDay(), true) }
            }
            val monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY))
            Option(Icons.Rounded.DateRange, "Next week", monday.format(dayFormat)) { go(monday.atStartOfDay(), true) }
            best?.let { slot ->
                Option(Icons.Rounded.Bolt, "Best slot for your energy", dueLabel(slot, false).replaceFirstChar(Char::uppercase)) { go(slot, false) }
            }
            Option(Icons.Rounded.CalendarMonth, "Pick a date and time…") { pickDate = true }
            if (t.due != null) Option(Icons.Rounded.EventBusy, "Remove date") { go(null, false) }
        }
    }

    if (pickDate) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = (t.due?.toLocalDate() ?: today).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    pickedDay = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
                    pickDate = false
                }) { Text("Next") }
            },
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
    pickedDay?.let { day ->
        val initial = t.due?.takeIf { !t.allDay }?.toLocalTime() ?: LocalTime.of(9, 0)
        val tp = rememberTimePickerState(initial.hour, initial.minute)
        AlertDialog(
            onDismissRequest = { pickedDay = null },
            title = { Text(day.format(dayFormat)) },
            text = { TimePicker(tp) },
            confirmButton = { TextButton(onClick = { pickedDay = null; go(day.atTime(tp.hour, tp.minute), false) }) { Text("Set time") } },
            dismissButton = { TextButton(onClick = { pickedDay = null; go(day.atStartOfDay(), true) }) { Text("All day") } },
        )
    }
}

@Composable
private fun Option(icon: ImageVector, label: String, detail: String? = null, onClick: () -> Unit) {
    Surface(onClick = onClick, color = Color.Transparent) {
        ListItem(
            headlineContent = { Text(label) },
            leadingContent = { Icon(icon, contentDescription = null) },
            trailingContent = detail?.let { { Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

@Composable
private fun AddTaskDialog(lists: List<TaskList>, initialList: Long, onDismiss: () -> Unit, onAdd: (Long, String, LocalDate?) -> Unit) {
    var title by remember { mutableStateOf("") }
    var list by remember { mutableStateOf(initialList) }
    var when_ by remember { mutableStateOf(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New task") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(title, { title = it }, singleLine = true, placeholder = { Text("Call the bank") }, modifier = Modifier.fillMaxWidth())
                if (lists.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(lists, key = { it.id }) { l -> FilterChip(selected = list == l.id, onClick = { list = l.id }, label = { Text(l.name) }) }
                    }
                }
                ChoiceRow(listOf("No date", "Today", "Tomorrow"), when_, { when_ = it })
            }
        },
        confirmButton = {
            Button(enabled = title.isNotBlank(), onClick = {
                val due = when (when_) {
                    1 -> LocalDate.now()
                    2 -> LocalDate.now().plusDays(1)
                    else -> null
                }
                onAdd(list, title.trim(), due)
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SetupCard() {
    val context = LocalContext.current
    Column(Modifier.padding(16.dp)) {
        Tile(container = PillTint.LAVENDER.container(), content = PillTint.LAVENDER.content()) {
            Text("Bring in your CalDAV tasks", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.size(4.dp))
            Text(
                "remindr shows the task lists DAVx⁵ syncs from Nextcloud. Install OpenTasks, then in DAVx⁵ open your account and tick your task lists on the CalDAV tab.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.size(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=org.dmfs.tasks")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    if (runCatching { context.startActivity(market) }.isFailure) context.openLink("https://f-droid.org/packages/org.dmfs.tasks/")
                }) { Text("Get OpenTasks") }
                context.packageManager.getLaunchIntentForPackage("at.bitfire.davdroid")?.let { davx ->
                    OutlinedButton(onClick = { runCatching { context.startActivity(davx) } }) { Text("Open DAVx⁵") }
                }
            }
        }
    }
}

@Composable
private fun PermissionCard(p: TaskProvider, onGranted: () -> Unit) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onGranted() }
    Column(Modifier.padding(16.dp)) {
        Tile(container = PillTint.MINT.container(), content = PillTint.MINT.content()) {
            Text("Allow access to your tasks", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.size(4.dp))
            Text("remindr reads your ${p.label} lists and can tick tasks off or give them a date. DAVx⁵ syncs the changes back to Nextcloud.", style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.size(12.dp))
            Button(onClick = { launcher.launch(arrayOf(p.read, p.write)) }) { Text("Allow") }
        }
    }
}

@Composable
private fun Hint(title: String, body: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.size(4.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
