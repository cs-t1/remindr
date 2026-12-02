package io.github.cst1.remindr.ui.today

import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import io.github.cst1.remindr.ui.common.Blob
import io.github.cst1.remindr.ui.common.Decor
import io.github.cst1.remindr.ui.common.ShapeBadge
import io.github.cst1.remindr.ui.common.SmallDecor
import io.github.cst1.remindr.ui.common.shape
import io.github.cst1.remindr.ui.common.vivid
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.StickyNote2
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.cst1.remindr.container
import io.github.cst1.remindr.domain.ScheduleStats
import io.github.cst1.remindr.ui.AgendaItem
import io.github.cst1.remindr.ui.QuickAddScaffold
import io.github.cst1.remindr.ui.agenda.AgendaList
import io.github.cst1.remindr.ui.agenda.AgendaViewModel
import io.github.cst1.remindr.ui.common.LocalDense
import io.github.cst1.remindr.ui.common.PillTint
import io.github.cst1.remindr.ui.common.container
import io.github.cst1.remindr.ui.common.content
import io.github.cst1.remindr.ui.common.QuickAddBar
import io.github.cst1.remindr.ui.common.SoftCard
import io.github.cst1.remindr.ui.common.Tile
import io.github.cst1.remindr.ui.common.timeFormat
import io.github.cst1.remindr.ui.energy.EnergySheet
import io.github.cst1.remindr.ui.energy.SleepSheet
import io.github.cst1.remindr.ui.sheets.ItemSheet
import io.github.cst1.remindr.ui.theme.energyTint
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun TodayScreen(onOpenSettings: () -> Unit, onOpenPlan: () -> Unit, request: Pair<String, Long>?, sharedText: String?, onOpenNotes: () -> Unit = {}) {
    val c = LocalContext.current.container
    val vm: TodayViewModel = viewModel { TodayViewModel(c) }
    val agendaVm: AgendaViewModel = viewModel { AgendaViewModel(c) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var energySheet by remember { mutableStateOf(false) }
    var sleepSheet by remember { mutableStateOf(false) }
    var openItem by remember { mutableStateOf<AgendaItem?>(null) }
    var amnesty by remember { mutableStateOf(false) }
    var habits by remember { mutableStateOf(false) }
    var pickAlarm by remember { mutableStateOf(false) }
    val planning by vm.planningAlarm.collectAsStateWithLifecycle()
    val askingBrief by vm.askingBrief.collectAsStateWithLifecycle()
    val routineRun by vm.routineRun.collectAsStateWithLifecycle()
    val openRoutine = io.github.cst1.remindr.ui.routine.LocalOpenRoutine.current

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    val adding = androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(sharedText) {
        sharedText?.let {
            vm.quickAdd.onText(it)
            adding.value = true
        }
    }
    LaunchedEffect(request) {
        when (request?.first) {
            io.github.cst1.remindr.MainActivity.REQUEST_ENERGY -> energySheet = true
            io.github.cst1.remindr.MainActivity.REQUEST_AMNESTY -> amnesty = true
            io.github.cst1.remindr.MainActivity.REQUEST_ALARM -> pickAlarm = true
        }
    }

    QuickAddScaffold(vm.quickAdd, snackbar, request, expanded = adding) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val twoPane = maxWidth >= 600.dp
            val bentoColumns = if (maxWidth >= 900.dp) 2 else 1
            if (twoPane) {
                Row(Modifier.fillMaxSize()) {
                    Bento(state, Modifier.weight(1f), columns = bentoColumns, onOpenSettings, onOpenPlan,
                        { energySheet = true }, { sleepSheet = true }, { openItem = it }, vm::toggle, showToday = false, onAmnesty = { amnesty = true }, onTake = vm::take, onHabits = { habits = true }, onAlarm = { pickAlarm = true }, onAutoAlarm = vm::autoAlarm, planningAlarm = planning, onAskBrief = vm::askBrief, askingBrief = askingBrief, routineRun = routineRun, onRoutine = { r -> vm.startRoutine(r); openRoutine() }, onOpenRoutine = openRoutine, onAdd = { adding.value = !adding.value }, onNotes = onOpenNotes)
                    AgendaList(agendaVm, Modifier.weight(1f).padding(end = 16.dp), onOpen = { openItem = it })
                }
            } else {
                Bento(state, Modifier.fillMaxSize(), columns = 1, onOpenSettings, onOpenPlan,
                    { energySheet = true }, { sleepSheet = true }, { openItem = it }, vm::toggle, showToday = true, onAmnesty = { amnesty = true }, onTake = vm::take, onHabits = { habits = true }, onAlarm = { pickAlarm = true }, onAutoAlarm = vm::autoAlarm, planningAlarm = planning, onAskBrief = vm::askBrief, askingBrief = askingBrief, routineRun = routineRun, onRoutine = { r -> vm.startRoutine(r); openRoutine() }, onOpenRoutine = openRoutine, onAdd = { adding.value = !adding.value }, onNotes = onOpenNotes)
            }
        }
    }

    if (energySheet) EnergySheet(onDismiss = { energySheet = false; vm.refresh() })
    if (amnesty) io.github.cst1.remindr.ui.sheets.AmnestySheet(onDismiss = { amnesty = false; vm.refresh() })
    if (habits) io.github.cst1.remindr.ui.habits.HabitsSheet(onDismiss = { habits = false; vm.refresh() })
    if (pickAlarm) AlarmPicker(state.alarm, onDismiss = { pickAlarm = false }, onPick = { vm.setAlarm(it); pickAlarm = false })
    if (sleepSheet) SleepSheet(onDismiss = { sleepSheet = false; vm.refresh() })
    openItem?.let { ItemSheet(it, onDismiss = { openItem = null; vm.refresh(); agendaVm.refresh() }) }
}

@Composable
private fun Bento(
    s: TodayState,
    modifier: Modifier,
    columns: Int,
    onOpenSettings: () -> Unit,
    onOpenPlan: () -> Unit,
    onEnergy: () -> Unit,
    onSleep: () -> Unit,
    onOpen: (AgendaItem) -> Unit,
    onToggle: (AgendaItem.Reminder) -> Unit,
    showToday: Boolean,
    onAmnesty: () -> Unit = {},
    onTake: (io.github.cst1.remindr.domain.Intake) -> Unit = {},
    onHabits: () -> Unit = {},
    onAlarm: () -> Unit = {},
    onAutoAlarm: () -> Unit = {},
    planningAlarm: Boolean = false,
    onAskBrief: () -> Unit = {},
    askingBrief: Boolean = false,
    routineRun: io.github.cst1.remindr.domain.RoutineRun? = null,
    onRoutine: (io.github.cst1.remindr.domain.Routine) -> Unit = {},
    onOpenRoutine: () -> Unit = {},
    onAdd: () -> Unit = {},
    onNotes: () -> Unit = {},
) {
    val full = GridItemSpan(columns * 2)
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns * 2),
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(LocalDense.current.gap),
        verticalArrangement = Arrangement.spacedBy(LocalDense.current.gap),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(LocalDense.current.gutter),
    ) {
        item(span = { full }) { Header(onOpenSettings, onAdd, onNotes) }
        s.focus?.let { f -> item(span = { full }) { FocusTile(f) } }
        item(span = { full }) { NextUpTile(s, onOpen) }
        s.brief?.let { b -> item(span = { full }) { BriefTile(b, s.hermes, askingBrief, onAskBrief) } }
        if (s.routines.isNotEmpty() || routineRun != null) item(span = { full }) { RoutinesTile(s, routineRun, onRoutine, onOpenRoutine) }
        item { EnergyTile(s, onEnergy) }
        item { SleepTile(s, onSleep) }
        val now = LocalDateTime.now()
        val after = s.nextUp?.takeIf { !it.start.isAfter(now) }?.let {
            s.today.filterIsInstance<AgendaItem.Event>().firstOrNull { e -> !e.allDay && !e.event.declined && e.start.isAfter(now) }
        }
        if (after != null) item(span = { full }) { AfterTile(after, onOpen) }
        item(span = { full }) { io.github.cst1.remindr.ui.common.IntakeButtons(s.intakes, onTake) }
        if (s.warnings.isNotEmpty()) item(span = { full }) { HeadsUpTile(s.warnings) }
        if (showToday) {
            val later = s.today.filter { it.key != after?.key }
            item(span = { full }) { io.github.cst1.remindr.ui.common.SectionLabel(if (later.isEmpty()) "Nothing else today" else "Later today", Modifier.padding(start = 4.dp)) }
            items(later, key = { it.key }, span = { full }) { item ->
                SoftCard(item, onClick = { onOpen(item) }, onToggle = (item as? AgendaItem.Reminder)?.let { r -> { onToggle(r) } })
            }
        }
        if (s.alarmsOn) item(span = { full }) { AlarmTile(s.alarm, onAlarm, onAutoAlarm, planningAlarm) }
        if (s.stale > 0) item(span = { full }) {
            Tile(container = MaterialTheme.colorScheme.surfaceContainerHigh, onClick = onAmnesty) {
                Text("${s.stale} stale to-do${if (s.stale == 1) "" else "s"}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Overdue for days. Sweep them: drop, move, or park for someday.", style = MaterialTheme.typography.bodySmall)
            }
        }
        item(span = { GridItemSpan(columns.coerceAtLeast(1) * if (columns > 1) 1 else 2) }) { AdvisorTile(s, onOpenPlan) }
        item(span = { full }) {
            Tile(container = PillTint.PEACH.container(), content = PillTint.PEACH.content(), onClick = onHabits, decor = { SmallDecor(PillTint.PEACH.content(), Blob.CLOVER) }) {
                Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ShapeBadge(Icons.Rounded.Repeat, PillTint.PEACH, Blob.CLOVER)
                    Spacer(Modifier.width(12.dp))
                    Text("Habits this week", style = MaterialTheme.typography.titleMedium)
                }
                if (s.habits.isEmpty()) {
                    Text("Say how often, not when: \"Gym 3× a week\".", style = MaterialTheme.typography.bodyMedium)
                } else {
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                        s.habits.forEach { h ->
                            val met = h.done >= h.habit.perWeek
                            androidx.compose.material3.Surface(
                                shape = androidx.compose.foundation.shape.CircleShape,
                                color = if (met) PillTint.PEACH.content() else MaterialTheme.colorScheme.surfaceContainerLowest,
                                contentColor = if (met) PillTint.PEACH.container() else PillTint.PEACH.content(),
                            ) {
                                Text("${h.habit.title} ${h.done}/${h.habit.perWeek}", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(onOpenSettings: () -> Unit, onAdd: () -> Unit, onNotes: () -> Unit) {
    val today = LocalDate.now()
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        if (LocalDense.current.dense) {
            Text(today.dayOfMonth.toString(), style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
        } else {
            Box(Modifier.size(64.dp).clip(Blob.SCALLOP.shape()).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                Text(today.dayOfMonth.toString(), style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onPrimary)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()), style = MaterialTheme.typography.titleLarge)
            Text(today.month.getDisplayName(TextStyle.FULL, Locale.getDefault()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!LocalDense.current.dense) {
            androidx.compose.material3.FilledTonalIconButton(onClick = onAdd) { Icon(Icons.Rounded.Add, contentDescription = "New") }
        }
        IconButton(onClick = onNotes) { Icon(Icons.Rounded.StickyNote2, contentDescription = "Notes") }
        IconButton(onClick = onOpenSettings) { Icon(Icons.Rounded.Settings, contentDescription = "Settings") }
    }
}

@Composable
private fun EnergyTile(s: TodayState, onClick: () -> Unit) {
    val tint = energyTint(s.energy)
    Tile(container = tint.container, content = tint.content, onClick = onClick, decor = { SmallDecor(tint.content, Blob.BURST) }) {
        if (LocalDense.current.dense) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bolt, null)
                Spacer(Modifier.width(6.dp))
                Text(s.energy.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            return@Tile
        }
        Icon(Icons.Rounded.Bolt, null)
        Text(s.energy.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(if (s.checkedInRecently) "checked in" else "energy now · tap to log", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SleepTile(s: TodayState, onClick: () -> Unit) {
    Tile(container = PillTint.MINT.container(), content = PillTint.MINT.content(), onClick = onClick, decor = { SmallDecor(PillTint.MINT.content(), Blob.CLOVER) }) {
        val sleep = s.lastSleep
        if (LocalDense.current.dense) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bedtime, null)
                Spacer(Modifier.width(6.dp))
                Text(sleep?.let { "%.1f h".format(it.hours) } ?: "Log sleep", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            return@Tile
        }
        Icon(Icons.Rounded.Bedtime, null)
        if (sleep == null) {
            Text("Sleep", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("tap to log last night", style = MaterialTheme.typography.bodySmall)
        } else {
            val h = sleep.hours
            Text("${h.toInt()} h ${((h - h.toInt()) * 60).toInt()}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("bed ${sleep.start.format(timeFormat)}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun NextUpTile(s: TodayState, onOpen: (AgendaItem) -> Unit) {
    val next = s.nextUp
    val look = vivid(next?.event?.color)
    val ink = Color.White
    Tile(content = ink, brush = look.brush, decor = { Decor(ink) }, onClick = next?.let { { onOpen(it) } }) {
        if (next == null) {
            Text("Free for the rest of today", style = MaterialTheme.typography.headlineMedium)
            Text("Nothing else on your calendar.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
            return@Tile
        }
        val now = LocalDateTime.now()
        val started = !next.start.isAfter(now)
        val minutes = if (started) Duration.between(now, next.end).toMinutes() else Duration.between(now, next.start).toMinutes()
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Surface(shape = CircleShape, color = ink.copy(alpha = 0.2f), contentColor = ink) {
                    Text(
                        if (started) "Now · until ${next.end.format(timeFormat)}" else "Next up · ${next.start.format(timeFormat)}",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
                Text(
                    next.title,
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            next.meet?.let { link ->
                Spacer(Modifier.width(8.dp))
                io.github.cst1.remindr.ui.common.JoinButton(link, ink, look.deep)
            }
        }
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Bottom) {
            Text(hm(minutes.coerceAtLeast(0)), style = MaterialTheme.typography.displayMedium)
            Spacer(Modifier.width(10.dp))
            Text(
                listOfNotNull(if (started) "left" else "to go", next.event.location).joinToString(" · "),
                modifier = Modifier.padding(bottom = 9.dp),
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        val progress = when {
            started -> {
                val total = Duration.between(next.start, next.end).toMinutes().coerceAtLeast(1)
                (Duration.between(next.start, now).toMinutes().toFloat() / total).coerceIn(0f, 1f)
            }
            else -> s.freeGap?.elapsed(now)
        }
        if (progress != null) {
            LinearWavyProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                color = ink,
                trackColor = ink.copy(alpha = 0.28f),
            )
        }
    }
}

@Composable
private fun AfterTile(next: AgendaItem.Event, onOpen: (AgendaItem) -> Unit) {
    val tint = io.github.cst1.remindr.ui.theme.calendarTint(next.event.color)
    Tile(container = tint.container, content = tint.content, onClick = { onOpen(next) }) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Then · ${next.start.format(timeFormat)}", style = MaterialTheme.typography.labelLarge)
                Text(next.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
            next.meet?.let { link -> io.github.cst1.remindr.ui.common.JoinButton(link, tint.content, tint.container) }
        }
    }
}

@Composable
private fun BriefTile(brief: TodayBrief, hermes: Boolean, asking: Boolean, onAsk: () -> Unit) {
    var folded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val tint = PillTint.BUTTER
    Tile(container = tint.container(), content = tint.content(), onClick = { folded = !folded }, decor = { SmallDecor(tint.content(), Blob.SUNNY) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(Icons.Rounded.WbSunny, tint, Blob.SUNNY, size = 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (folded) "Morning brief · tap to open" else "Morning brief", style = MaterialTheme.typography.labelLarge)
                Text(brief.head, style = MaterialTheme.typography.titleLarge)
            }
        }
        AnimatedVisibility(!folded) {
            Column(Modifier.padding(top = 8.dp)) {
                brief.lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 5.dp)) }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
                    Text(
                        brief.fromHermesAt?.let { "From Hermes · ${it.format(timeFormat)}" } ?: "From this phone",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (hermes && asking) {
                        LoadingIndicator(Modifier.size(32.dp), color = tint.content())
                        Spacer(Modifier.width(8.dp))
                        Text("Asking Hermes…", style = MaterialTheme.typography.labelLarge)
                    } else if (hermes) {
                        Button(onClick = onAsk, colors = ButtonDefaults.buttonColors(containerColor = tint.content(), contentColor = tint.container())) {
                            Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (brief.fromHermesAt == null) "Ask Hermes" else "Regenerate")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoutinesTile(
    s: TodayState,
    run: io.github.cst1.remindr.domain.RoutineRun?,
    onStart: (io.github.cst1.remindr.domain.Routine) -> Unit,
    onOpen: () -> Unit,
) {
    val tint = PillTint.MINT
    Tile(container = tint.container(), content = tint.content(), onClick = if (run != null) onOpen else null, decor = { SmallDecor(tint.content(), Blob.FLOWER) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(Icons.Rounded.Checklist, tint, Blob.FLOWER)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                if (run != null) {
                    val i = run.current ?: 0
                    val left = ((run.stepEnd() ?: 0L) - System.currentTimeMillis()) / 60_000
                    Text("${run.routine.name} · step ${i + 1} of ${run.routine.steps.size}", style = MaterialTheme.typography.labelLarge)
                    Text(run.routine.steps[i].title, style = MaterialTheme.typography.titleLarge)
                    Text(if (left >= 0) "${left + 1} min left · tap to open" else "time's up · tap to open", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Routines", style = MaterialTheme.typography.titleMedium)
                    Text("Step by step, with a timer for each", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (run == null) {
            androidx.compose.foundation.layout.FlowRow(
                Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                s.routines.forEach { r ->
                    val done = s.routinesDone[r.name]
                    Button(
                        onClick = { onStart(r) },
                        colors = if (done == null) ButtonDefaults.buttonColors(containerColor = tint.content(), contentColor = tint.container())
                        else ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, contentColor = tint.content()),
                    ) {
                        Icon(if (done == null) Icons.Rounded.PlayArrow else Icons.Rounded.Check, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (done == null) "${r.name} · ${r.minutes} min"
                            else "${r.name} · done ${java.time.Instant.ofEpochMilli(done).atZone(java.time.ZoneId.systemDefault()).toLocalTime().format(timeFormat)}",
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlarmTile(alarm: io.github.cst1.remindr.alarm.WakeAlarms.NextAlarm?, onChange: () -> Unit, onAuto: () -> Unit, planning: Boolean) {
    val tint = PillTint.SKY
    Tile(container = tint.container(), content = tint.content(), decor = { SmallDecor(tint.content(), Blob.COOKIE) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(Icons.Rounded.Alarm, tint, Blob.COOKIE, size = 52.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                if (alarm == null) {
                    Text("No alarm set", style = MaterialTheme.typography.titleLarge)
                    Text("Wake-up events in your calendars ring here", style = MaterialTheme.typography.bodySmall)
                } else {
                    val at = alarm.at.atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
                    val day = when (at.toLocalDate()) {
                        LocalDate.now() -> "Today"
                        LocalDate.now().plusDays(1) -> "Tomorrow"
                        else -> at.toLocalDate().dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
                    }
                    Text(at.format(timeFormat), style = MaterialTheme.typography.headlineLarge)
                    Text("$day · in ${hm(java.time.Duration.between(LocalDateTime.now(), at).toMinutes())}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        alarm?.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp)) }
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (planning) {
                LoadingIndicator(Modifier.size(32.dp), color = tint.content())
                Text("Working out tomorrow's alarm…", style = MaterialTheme.typography.labelLarge)
            } else {
                Button(onClick = onAuto, colors = ButtonDefaults.buttonColors(containerColor = tint.content(), contentColor = tint.container())) {
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Set tomorrow's alarm")
                }
                OutlinedButton(
                    onClick = onChange,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = tint.content()),
                    border = androidx.compose.foundation.BorderStroke(1.dp, tint.content().copy(alpha = 0.45f)),
                ) { Text(if (alarm == null) "Pick a time" else "Change") }
            }
        }
    }
}

@Composable
private fun AlarmPicker(alarm: io.github.cst1.remindr.alarm.WakeAlarms.NextAlarm?, onDismiss: () -> Unit, onPick: (LocalDateTime) -> Unit) {
    val current = alarm?.at?.atZone(java.time.ZoneId.systemDefault())?.toLocalDateTime()
    val state = androidx.compose.material3.rememberTimePickerState(initialHour = current?.hour ?: 7, initialMinute = current?.minute ?: 30)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (alarm == null) "Wake me at" else "Move this alarm to") },
        text = { androidx.compose.material3.TimePicker(state) },
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = {
                val base = current?.toLocalDate() ?: LocalDate.now()
                var at = base.atTime(state.hour, state.minute)
                if (!at.isAfter(LocalDateTime.now())) at = at.plusDays(1)
                onPick(at)
            }) { Text("Set") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun FocusTile(f: io.github.cst1.remindr.data.db.FocusSessionEntity) {
    val open = io.github.cst1.remindr.ui.focus.LocalOpenFocus.current
    val left = ((f.startedAt + f.plannedMinutes * 60_000L - System.currentTimeMillis()) / 60_000)
    Tile(container = MaterialTheme.colorScheme.primary, content = MaterialTheme.colorScheme.onPrimary, onClick = open) {
        Text("Focusing", style = MaterialTheme.typography.labelLarge)
        Text(f.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Text(if (left >= 0) "${hm(left)} left" else "${hm(-left)} over", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun HeadsUpTile(warnings: List<String>) {
    val tint = PillTint.ROSE
    Tile(container = tint.container(), content = tint.content(), decor = { SmallDecor(tint.content(), Blob.BURST) }) {
        Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(Icons.Rounded.WarningAmber, tint, Blob.BURST)
            Spacer(Modifier.width(12.dp))
            Text("Heads-up", style = MaterialTheme.typography.titleMedium)
        }
        warnings.take(3).forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) }
    }
}

fun hm(minutes: Long): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0L -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60}"
}

@Composable
private fun AdvisorTile(s: TodayState, onClick: () -> Unit) {
    val tint = PillTint.LAVENDER
    Tile(container = tint.container(), content = tint.content(), onClick = onClick, decor = { SmallDecor(tint.content(), Blob.FLOWER) }) {
        Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(Icons.Rounded.AutoAwesome, tint, Blob.FLOWER)
            Spacer(Modifier.width(12.dp))
            Text("Plan advisor", style = MaterialTheme.typography.titleMedium)
        }
        Text(s.advisorHint, style = MaterialTheme.typography.bodyMedium)
    }
}

@Suppress("unused")
private fun ScheduleStats.unused() = Unit
