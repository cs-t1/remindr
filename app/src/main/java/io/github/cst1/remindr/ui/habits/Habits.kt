package io.github.cst1.remindr.ui.habits

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.container
import io.github.cst1.remindr.data.calendar.NewEvent
import io.github.cst1.remindr.data.db.HabitEntity
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.EnergyModel
import io.github.cst1.remindr.domain.Spreader
import io.github.cst1.remindr.ui.common.ChoiceRow
import io.github.cst1.remindr.ui.common.EnergyPicker
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

data class HabitProgress(val habit: HabitEntity, val done: Int, val planned: Int) {
    val remaining: Int get() = (habit.perWeek - done - planned).coerceAtLeast(0)
}

suspend fun AppContainer.habitProgress(): List<HabitProgress> {
    val zone = ZoneId.systemDefault()
    val monday = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val events = calendar.instances(monday.atStartOfDay(zone).toInstant(), monday.plusWeeks(1).atStartOfDay(zone).toInstant())
    val now = Instant.now()
    return db.habits().active().map { h ->
        val mine = events.filter { it.title.trim().equals(h.title.trim(), ignoreCase = true) }
        HabitProgress(h, done = mine.count { !it.end.isAfter(now) }, planned = mine.count { it.end.isAfter(now) })
    }
}

suspend fun AppContainer.planHabitsThisWeek(): Int {
    val zone = ZoneId.systemDefault()
    val now = LocalDateTime.now()
    val sunday = LocalDate.now().with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).atTime(21, 0)
    val (_, curve, _) = energyNow()
    val events = calendar.instances(Instant.now(), sunday.atZone(zone).toInstant()).filter { !it.allDay }
    val busy = events.map { EnergyModel.Busy(it.begin.atZone(zone).toLocalDateTime(), it.end.atZone(zone).toLocalDateTime()) }.toMutableList()
    var added = 0
    habitProgress().filter { it.remaining > 0 }.forEach { p ->
        val slots = Spreader.plan(
            totalMinutes = p.remaining * p.habit.minutes,
            need = Energy.ofOrNull(p.habit.energy) ?: Energy.MEDIUM,
            curve = curve,
            busy = busy,
            from = now.plusMinutes(30),
            until = sunday,
            sessionMinutes = p.habit.minutes,
            maxPerDay = 1,
        )
        val calId = calendar.resolve(null, listOf(p.habit.title), settings.current().defaultCalendarId) ?: return added
        slots.forEach { start ->
            calendar.insert(
                NewEvent(
                    calendarId = calId, title = p.habit.title, start = start, end = start.plusMinutes(p.habit.minutes.toLong()),
                    allDay = false, description = "Habit, ${p.habit.perWeek}× a week", energy = Energy.ofOrNull(p.habit.energy), alertMinutes = 10,
                ),
            )
            busy += EnergyModel.Busy(start, start.plusMinutes(p.habit.minutes.toLong()))
            added++
        }
    }
    nextUp.refresh()
    refreshWidgets()
    return added
}

@Composable
fun HabitsSheet(onDismiss: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<List<HabitProgress>>(emptyList()) }
    var info by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var perWeek by remember { mutableStateOf(3) }
    var minutes by remember { mutableStateOf(45) }
    var energy by remember { mutableStateOf<Energy?>(Energy.MEDIUM) }
    suspend fun reload() { progress = c.habitProgress() }
    LaunchedEffect(Unit) { reload() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Habits this week", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "Say how often, not when. remindr finds the slots each week, one a day at most, where your energy fits.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            progress.forEach { p ->
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.habit.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("${p.done}/${p.habit.perWeek}" + if (p.planned > 0) " · ${p.planned} planned" else "", style = MaterialTheme.typography.labelLarge)
                        }
                        LinearProgressIndicator(
                            progress = { (p.done.toFloat() / p.habit.perWeek).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        )
                        TextButton(onClick = { scope.launch { c.db.habits().update(p.habit.copy(active = false)); reload() } }) { Text("Stop tracking") }
                    }
                }
            }
            if (progress.any { it.remaining > 0 }) {
                Button(onClick = {
                    scope.launch {
                        val n = c.planHabitsThisWeek()
                        info = if (n == 0) "No free slots left this week." else "Planned $n sessions in your calendar."
                        reload()
                    }
                }) { Text("Plan this week") }
            }
            info?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }

            Text("New habit", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("What") }, placeholder = { Text("Gym") }, singleLine = true, shape = MaterialTheme.shapes.medium)
            Text("Times a week", style = MaterialTheme.typography.labelLarge)
            val counts = listOf(1, 2, 3, 4, 5, 7)
            ChoiceRow(counts.map { "$it" }, counts.indexOf(perWeek), { perWeek = counts[it] })
            Text("Minutes", style = MaterialTheme.typography.labelLarge)
            val lengths = listOf(15, 30, 45, 60, 90)
            ChoiceRow(lengths.map { "$it" }, lengths.indexOf(minutes), { minutes = lengths[it] })
            Text("Energy", style = MaterialTheme.typography.labelLarge)
            EnergyPicker(energy, { energy = it }, Modifier.fillMaxWidth(), allowNone = false)
            FilledTonalButton(enabled = title.isNotBlank(), onClick = {
                scope.launch {
                    c.db.habits().insert(HabitEntity(title = title.trim(), perWeek = perWeek, minutes = minutes, energy = energy?.value, createdAt = System.currentTimeMillis()))
                    title = ""
                    reload()
                }
            }) { Text("Add habit") }
        }
    }
}
