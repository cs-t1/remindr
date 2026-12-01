package io.github.cst1.remindr.ui.insights

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.advisor.Advisor
import io.github.cst1.remindr.container
import io.github.cst1.remindr.data.calendar.CalendarInfo
import io.github.cst1.remindr.data.settings.AiProvider
import io.github.cst1.remindr.domain.CategoryStat
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.ScheduleStats
import io.github.cst1.remindr.ui.common.ChoiceRow
import io.github.cst1.remindr.ui.common.LocalDense
import io.github.cst1.remindr.ui.common.Tile
import io.github.cst1.remindr.ui.theme.calendarTint
import io.github.cst1.remindr.ui.theme.energyTint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

enum class Metric(val label: String) { HOURS("Hours"), COUNT("Count"), WEEKLY("Per week") }

enum class HeatColor(val label: String) { PRIMARY("Violet"), TEAL("Teal"), SUNSET("Sunset"), OCEAN("Ocean") }

val RANGES = listOf(2L, 4L, 8L, 12L)

data class InsightsState(
    val stats: ScheduleStats? = null,
    val shares: List<Advisor.CalendarShare> = emptyList(),
    val calendars: List<CalendarInfo> = emptyList(),
    val selected: Set<Long> = emptySet(),
    val weeks: Long = 8,
    val metric: Metric = Metric.HOURS,
    val heat: HeatColor = HeatColor.PRIMARY,
    val loading: Boolean = true,
    val aiBusy: Boolean = false,
    val narrative: String? = null,
    val answer: String? = null,
    val aiAvailable: Boolean = false,
    val reality: io.github.cst1.remindr.domain.RealityStats? = null,
    val categorized: Boolean = false,
)

class InsightsViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(InsightsState())
    val state: StateFlow<InsightsState> = _state

    init {
        viewModelScope.launch {
            val settings = c.settings.current()
            _state.update {
                it.copy(
                    aiAvailable = settings.aiProvider != AiProvider.OFF,
                    calendars = c.calendar.calendars().filter { cal -> cal.id !in settings.hiddenCalendars },
                    reality = c.advisor.reality(),
                )
            }
            reload()
        }
    }

    private var loading: kotlinx.coroutines.Job? = null

    private fun refresh() {
        loading?.cancel()
        loading = viewModelScope.launch { reload() }
    }

    private suspend fun reload() {
        val s = _state.value
        val only = s.selected.ifEmpty { null }
        val stats = c.advisor.stats(s.weeks, categorize = s.categorized, only = only)
        val shares = c.advisor.calendarShares(s.weeks, only)
        _state.update { it.copy(stats = stats, shares = shares, loading = false) }
    }

    fun setWeeks(w: Long) {
        _state.update { it.copy(weeks = w) }
        refresh()
    }

    fun toggleCalendar(id: Long) {
        _state.update { s -> s.copy(selected = if (id in s.selected) s.selected - id else s.selected + id) }
        refresh()
    }

    fun clearCalendars() {
        _state.update { it.copy(selected = emptySet()) }
        refresh()
    }

    fun setMetric(m: Metric) = _state.update { it.copy(metric = m) }
    fun setHeat(h: HeatColor) = _state.update { it.copy(heat = h) }

    fun analyse() {
        viewModelScope.launch {
            _state.update { it.copy(aiBusy = true, categorized = true) }
            reload()
            val stats = _state.value.stats ?: return@launch
            val story = c.smart.narrate(c.settings.current(), stats.summaryForModel())
            _state.update { it.copy(narrative = story ?: "Couldn't reach your AI model.", aiBusy = false) }
        }
    }

    fun ask(question: String) {
        val stats = _state.value.stats ?: return
        viewModelScope.launch {
            _state.update { it.copy(aiBusy = true, answer = null) }
            val a = c.smart.askSchedule(c.settings.current(), stats.summaryForModel(), question)
            _state.update { it.copy(answer = a ?: "Couldn't reach your AI model.", aiBusy = false) }
        }
    }
}

private val CATEGORY_COLORS = listOf(
    0xFF7C5CFC, 0xFF1EA896, 0xFFF2994A, 0xFFE0567A, 0xFF3B82F6, 0xFF8BC34A, 0xFFFFC94D, 0xFF9C6ADE, 0xFF26A9E0, 0xFFB0805A,
).map { it.toInt() }

private fun categoryColor(name: String, index: Int): Int =
    if (name == "Other") 0xFF9E9EA8.toInt() else CATEGORY_COLORS[index % CATEGORY_COLORS.size]

@Composable
private fun heatColors(h: HeatColor): Pair<Color, Color> {
    val dark = isSystemInDarkTheme()
    val empty = MaterialTheme.colorScheme.surfaceContainerHigh
    val strong = when (h) {
        HeatColor.PRIMARY -> MaterialTheme.colorScheme.primary
        HeatColor.TEAL -> if (dark) Color(0xFF5FD4B8) else Color(0xFF0F8A72)
        HeatColor.SUNSET -> if (dark) Color(0xFFFF9C6B) else Color(0xFFE2572B)
        HeatColor.OCEAN -> if (dark) Color(0xFF7DB7FF) else Color(0xFF1F5FD1)
    }
    return empty to strong
}

@Composable
fun InsightsScreen() {
    val c = LocalContext.current.container
    val vm: InsightsViewModel = viewModel { InsightsViewModel(c) }
    val s by vm.state.collectAsStateWithLifecycle()
    val d = LocalDense.current
    var question by remember { mutableStateOf("") }

    if (s.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
        return
    }
    val st = s.stats ?: return
    val tints = listOf(
        MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer,
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer,
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer,
        energyTint(Energy.HIGH).let { it.container to it.content },
    )
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(d.gutter),
        horizontalArrangement = Arrangement.spacedBy(d.gap),
        verticalArrangement = Arrangement.spacedBy(d.gap),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Insights", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                ChoiceRow(RANGES.map { "$it wk" }, RANGES.indexOf(s.weeks), { vm.setWeeks(RANGES[it]) })
                if (s.calendars.size > 1) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = s.selected.isEmpty(), onClick = vm::clearCalendars, label = { Text("All") }, shape = CircleShape)
                        s.calendars.forEach { cal ->
                            FilterChip(
                                selected = cal.id in s.selected,
                                onClick = { vm.toggleCalendar(cal.id) },
                                label = { Text(cal.name) },
                                leadingIcon = { Dot(Color(cal.color or 0xFF000000.toInt())) },
                                shape = CircleShape,
                            )
                        }
                    }
                }
            }
        }

        item { Stat("Scheduled / week", "%.1f h".format(st.hoursPerWeek), tints[0]) }
        item { Stat("Busiest day", st.busiestDay?.getDisplayName(TextStyle.FULL, Locale.getDefault()) ?: "–", tints[1]) }
        item { Stat("Most-booked hour", st.peakHour?.let { "$it:00" } ?: "–", tints[2]) }
        item { Stat("Typical day", listOfNotNull(st.typicalStart, st.typicalEnd).joinToString(" – ") { ScheduleStats.clock(it) }.ifEmpty { "–" }, tints[3]) }

        if (s.shares.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { CalendarSharesTile(s.shares, s.metric, s.weeks) }

        item(span = { GridItemSpan(maxLineSpan) }) {
            Tile {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("When you're booked", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                Heatmap(st, s.heat)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HeatColor.entries.forEach { h ->
                        val (_, strong) = heatColors(h)
                        FilterChip(
                            selected = s.heat == h,
                            onClick = { vm.setHeat(h) },
                            label = { Text(h.label) },
                            leadingIcon = { Dot(strong) },
                            shape = CircleShape,
                        )
                    }
                }
            }
        }

        if (st.loadByEnergy.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { EnergyMixTile(st.loadByEnergy) }

        item(span = { GridItemSpan(maxLineSpan) }) {
            Tile {
                Text("What you spend time on", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                ChoiceRow(Metric.entries.map { it.label }, s.metric.ordinal, { vm.setMetric(Metric.entries[it]) })
                Spacer(Modifier.height(8.dp))
                if (st.categories.all { it.category == "Other" } && s.aiAvailable) {
                    Text("Tap Analyse to sort your events into categories.", style = MaterialTheme.typography.bodySmall)
                }
                CategoryBars(st.categories.take(10), s.metric)
            }
        }

        s.reality?.takeIf { it.sessions > 0 || it.onTimeRate != null }?.let { r ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                Tile(container = MaterialTheme.colorScheme.primaryContainer, content = MaterialTheme.colorScheme.onPrimaryContainer) {
                    Text("Plan vs reality", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    if (r.sessions >= 3) {
                        Text(
                            when {
                                r.overrun > 1.15 -> "Focus sessions run %.1f× what you plan, so slots are padded to match".format(r.overrun)
                                r.overrun < 0.85 -> "You finish in about %.0f%% of the planned time".format(r.overrun * 100)
                                else -> "Your estimates are on point"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        r.byEnergy.forEach { (e, f) -> Text("${e.emoji} ${e.label}-energy tasks: %.1f×".format(f), style = MaterialTheme.typography.bodySmall) }
                    }
                    if (r.sessions > 0) Text("${r.sessions} focus sessions · %.0f%% finished".format(r.completionRate * 100), style = MaterialTheme.typography.bodySmall)
                    r.onTimeRate?.let { Text("%.0f%% of reminders done within an hour of their time".format(it * 100), style = MaterialTheme.typography.bodySmall) }
                }
            }
        }

        item(span = { GridItemSpan(maxLineSpan) }) {
            Tile(container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoAwesome, null)
                    Text("  What stands out", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (s.aiBusy) LoadingIndicator(Modifier.size(32.dp))
                    else FilledTonalButton(onClick = vm::analyse, enabled = s.aiAvailable) { Text("Analyse") }
                }
                s.narrative?.let { Spacer(Modifier.height(8.dp)); Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (!s.aiAvailable) Text("Connect Hermes in settings for categories and a written analysis.", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        question, { question = it }, Modifier.weight(1f),
                        placeholder = { Text("How often do I go to the gym?") },
                        singleLine = true, shape = RoundedCornerShape(24.dp),
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        ),
                    )
                    Spacer(Modifier.width(8.dp))
                    FilledIconButton(onClick = { vm.ask(question) }, enabled = question.isNotBlank() && s.aiAvailable && !s.aiBusy) {
                        Icon(Icons.AutoMirrored.Rounded.Send, "Ask")
                    }
                }
                s.answer?.let { Spacer(Modifier.height(8.dp)); Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

@Composable
private fun Dot(color: Color, size: Int = 10) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(color))
}

@Composable
private fun Stat(label: String, value: String, tint: Pair<Color, Color>) {
    Tile(container = tint.first, content = tint.second) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun CalendarSharesTile(shares: List<Advisor.CalendarShare>, metric: Metric, weeks: Long) {
    val value = { sh: Advisor.CalendarShare ->
        when (metric) {
            Metric.HOURS -> sh.hours
            Metric.COUNT -> sh.count.toDouble()
            Metric.WEEKLY -> sh.count.toDouble() / weeks
        }
    }
    val total = shares.sumOf(value).coerceAtLeast(0.01)
    Tile {
        Text("By calendar", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(9.dp))) {
            shares.forEach { sh ->
                Box(Modifier.weight((value(sh) / total).toFloat().coerceAtLeast(0.001f)).fillMaxHeight().background(Color(sh.color or 0xFF000000.toInt())))
            }
        }
        Spacer(Modifier.height(10.dp))
        shares.forEach { sh ->
            val tint = calendarTint(sh.color)
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp)).background(tint.container).padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Dot(Color(sh.color or 0xFF000000.toInt()))
                Text("  ${sh.name}", Modifier.weight(1f), color = tint.content, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                Text(
                    when (metric) {
                        Metric.HOURS -> "%.1f h".format(sh.hours)
                        Metric.COUNT -> "${sh.count}"
                        Metric.WEEKLY -> "%.1f/wk".format(sh.count.toDouble() / weeks)
                    } + "  ·  %.0f%%".format(value(sh) / total * 100),
                    color = tint.content,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

private fun energyBarColor(e: Energy): Color = when (e) {
    Energy.LOW -> Color(0xFF8E8EA8)
    Energy.MEDIUM -> Color(0xFF3BA3E6)
    Energy.HIGH -> Color(0xFFF5B400)
}

@Composable
private fun EnergyMixTile(load: Map<Energy, Double>) {
    val total = load.values.sum().coerceAtLeast(0.01)
    Tile {
        Text("Energy mix of tagged time", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().height(22.dp).clip(RoundedCornerShape(11.dp))) {
            Energy.entries.forEach { e ->
                val v = load[e] ?: 0.0
                if (v > 0) Box(Modifier.weight((v / total).toFloat()).fillMaxHeight().background(energyBarColor(e)))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Energy.entries.forEach { e ->
                val v = load[e] ?: 0.0
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Dot(energyBarColor(e))
                    Text(" ${e.emoji} %.0f%%".format(v / total * 100), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun CategoryBars(categories: List<CategoryStat>, metric: Metric) {
    val value = { cat: CategoryStat ->
        when (metric) {
            Metric.HOURS -> cat.hours
            Metric.COUNT -> cat.count.toDouble()
            Metric.WEEKLY -> cat.perWeek
        }
    }
    val max = categories.maxOfOrNull(value)?.coerceAtLeast(0.01) ?: 1.0
    categories.forEachIndexed { i, cat ->
        val color = Color(categoryColor(cat.category, i))
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Dot(color)
            Text("  ${cat.category}", Modifier.width(110.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Box(Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                Box(Modifier.fillMaxWidth((value(cat) / max).toFloat().coerceIn(0.02f, 1f)).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(color))
            }
            Text(
                when (metric) {
                    Metric.HOURS -> " %.1f h".format(cat.hours)
                    Metric.COUNT -> " ${cat.count}"
                    Metric.WEEKLY -> " %.1f/wk".format(cat.perWeek)
                },
                Modifier.width(64.dp),
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun Heatmap(st: ScheduleStats, heat: HeatColor) {
    val (empty, strong) = heatColors(heat)
    val hours = 6..22
    val weeks = st.weeks.coerceAtLeast(1.0)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        DayOfWeek.entries.forEachIndexed { d, day ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(day.getDisplayName(TextStyle.NARROW, Locale.getDefault()), Modifier.width(14.dp), style = MaterialTheme.typography.labelSmall)
                hours.forEach { h ->
                    val v = kotlin.math.sqrt((st.heatmap[d][h] / weeks).coerceIn(0.0, 1.0)).toFloat()
                    Box(
                        Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(4.dp))
                            .background(if (v <= 0.05f) empty else lerp(empty, strong, 0.15f + 0.85f * v)),
                    )
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 17.dp, top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("6h", "10h", "14h", "18h", "22h").forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
