package io.github.cst1.remindr.ui.today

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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Settings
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
fun TodayScreen(onOpenSettings: () -> Unit, onOpenPlan: () -> Unit, focusQuickAdd: Boolean, sharedText: String?) {
    val c = LocalContext.current.container
    val vm: TodayViewModel = viewModel { TodayViewModel(c) }
    val agendaVm: AgendaViewModel = viewModel { AgendaViewModel(c) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var energySheet by remember { mutableStateOf(false) }
    var sleepSheet by remember { mutableStateOf(false) }
    var openItem by remember { mutableStateOf<AgendaItem?>(null) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(sharedText) { sharedText?.let(vm.quickAdd::onText) }

    QuickAddScaffold(vm.quickAdd, snackbar) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val twoPane = maxWidth >= 600.dp
            val bentoColumns = if (maxWidth >= 900.dp) 2 else 1
            if (twoPane) {
                Row(Modifier.fillMaxSize()) {
                    Bento(state, Modifier.weight(1f), columns = bentoColumns, onOpenSettings, onOpenPlan,
                        { energySheet = true }, { sleepSheet = true }, { openItem = it }, vm::toggle, showToday = false)
                    AgendaList(agendaVm, Modifier.weight(1f).padding(end = 16.dp), onOpen = { openItem = it })
                }
            } else {
                Bento(state, Modifier.fillMaxSize(), columns = 1, onOpenSettings, onOpenPlan,
                    { energySheet = true }, { sleepSheet = true }, { openItem = it }, vm::toggle, showToday = true)
            }
        }
    }

    if (energySheet) EnergySheet(onDismiss = { energySheet = false; vm.refresh() })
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
) {
    val full = GridItemSpan(columns * 2)
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns * 2),
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(LocalDense.current.gap),
        verticalArrangement = Arrangement.spacedBy(LocalDense.current.gap),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(LocalDense.current.gutter),
    ) {
        item(span = { full }) { Header(onOpenSettings) }
        item { EnergyTile(s, onEnergy) }
        item { SleepTile(s, onSleep) }
        item(span = { GridItemSpan(columns.coerceAtLeast(1) * if (columns > 1) 1 else 2) }) { NextUpTile(s, onOpen) }
        item(span = { GridItemSpan(columns.coerceAtLeast(1) * if (columns > 1) 1 else 2) }) { AdvisorTile(s, onOpenPlan) }
        if (showToday) {
            item(span = { full }) {
                Tile {
                    Text("Today", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.padding(4.dp))
                    if (s.today.isEmpty()) {
                        Text("Nothing else today. Add something below.", style = MaterialTheme.typography.bodyMedium)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        s.today.forEach { item ->
                            SoftCard(item, onClick = { onOpen(item) }, onToggle = (item as? AgendaItem.Reminder)?.let { r -> { onToggle(r) } })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(onOpenSettings: () -> Unit) {
    val today = LocalDate.now()
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(today.dayOfMonth.toString(), style = if (LocalDense.current.dense) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()), style = MaterialTheme.typography.titleMedium)
            Text(today.month.getDisplayName(TextStyle.FULL, Locale.getDefault()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onOpenSettings) { Icon(Icons.Rounded.Settings, contentDescription = "Settings") }
    }
}

@Composable
private fun EnergyTile(s: TodayState, onClick: () -> Unit) {
    val tint = energyTint(s.energy)
    Tile(container = tint.container, content = tint.content, onClick = onClick) {
        if (LocalDense.current.dense) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bolt, null)
                Spacer(Modifier.width(6.dp))
                Text(s.energy.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            }
            return@Tile
        }
        Icon(Icons.Rounded.Bolt, null)
        Text(s.energy.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
        Text(if (s.checkedInRecently) "checked in" else "energy now · tap to log", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SleepTile(s: TodayState, onClick: () -> Unit) {
    Tile(container = MaterialTheme.colorScheme.primaryContainer, content = MaterialTheme.colorScheme.onPrimaryContainer, onClick = onClick) {
        val sleep = s.lastSleep
        if (LocalDense.current.dense) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bedtime, null)
                Spacer(Modifier.width(6.dp))
                Text(sleep?.let { "%.1f h".format(it.hours) } ?: "Log sleep", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            }
            return@Tile
        }
        Icon(Icons.Rounded.Bedtime, null)
        if (sleep == null) {
            Text("Sleep", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
            Text("tap to log last night", style = MaterialTheme.typography.bodySmall)
        } else {
            val h = sleep.hours
            Text("${h.toInt()} h ${((h - h.toInt()) * 60).toInt()}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium)
            Text("bed ${sleep.start.format(timeFormat)}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun NextUpTile(s: TodayState, onOpen: (AgendaItem) -> Unit) {
    val next = s.nextUp
    Tile(
        container = MaterialTheme.colorScheme.inverseSurface,
        content = MaterialTheme.colorScheme.inverseOnSurface,
        onClick = next?.let { { onOpen(it) } },
    ) {
        if (next == null) {
            Text("Next up", style = MaterialTheme.typography.labelLarge)
            Text("Free for the rest of today", style = MaterialTheme.typography.titleLarge)
            return@Tile
        }
        val now = LocalDateTime.now()
        val started = !next.start.isAfter(now)
        val label = if (started) "Now · until ${next.end.format(timeFormat)}" else {
            val mins = Duration.between(now, next.start).toMinutes()
            if (mins < 60) "Next up · in $mins min" else "Next up · ${next.start.format(timeFormat)}"
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
        Text(next.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium, maxLines = 2)
        Text(
            listOfNotNull("${next.start.format(timeFormat)} – ${next.end.format(timeFormat)}", next.event.location).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
        )
        if (started) {
            val total = Duration.between(next.start, next.end).toMinutes().coerceAtLeast(1)
            val done = Duration.between(next.start, now).toMinutes()
            Spacer(Modifier.padding(4.dp))
            LinearWavyProgressIndicator(
                progress = { (done.toFloat() / total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.inversePrimary,
            )
        }
    }
}

@Composable
private fun AdvisorTile(s: TodayState, onClick: () -> Unit) {
    Tile(container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer, onClick = onClick) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Icon(Icons.Rounded.AutoAwesome, null)
            Spacer(Modifier.width(8.dp))
            Text("Plan advisor", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.padding(2.dp))
        Text(
            s.advisorHint,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Suppress("unused")
private fun ScheduleStats.unused() = Unit
