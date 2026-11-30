package io.github.cst1.remindr.ui.insights

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.container
import io.github.cst1.remindr.data.settings.AiProvider
import io.github.cst1.remindr.domain.ScheduleStats
import io.github.cst1.remindr.ui.common.LocalDense
import io.github.cst1.remindr.ui.common.Tile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

data class InsightsState(
    val stats: ScheduleStats? = null,
    val loading: Boolean = true,
    val aiBusy: Boolean = false,
    val narrative: String? = null,
    val answer: String? = null,
    val aiAvailable: Boolean = false,
    val reality: io.github.cst1.remindr.domain.RealityStats? = null,
)

class InsightsViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(InsightsState())
    val state: StateFlow<InsightsState> = _state

    init {
        viewModelScope.launch {
            val ai = c.settings.current().aiProvider != AiProvider.OFF
            _state.update { it.copy(aiAvailable = ai) }
            _state.update { it.copy(stats = c.advisor.stats(categorize = false), reality = c.advisor.reality(), loading = false) }
        }
    }

    fun analyse() {
        viewModelScope.launch {
            _state.update { it.copy(aiBusy = true) }
            val stats = c.advisor.stats(categorize = true)
            val story = c.smart.narrate(c.settings.current(), stats.summaryForModel())
            _state.update { it.copy(stats = stats, narrative = story ?: "Couldn't reach your AI model.", aiBusy = false) }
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

@Composable
fun InsightsScreen() {
    val c = LocalContext.current.container
    val vm: InsightsViewModel = viewModel { InsightsViewModel(c) }
    val s by vm.state.collectAsStateWithLifecycle()
    val d = LocalDense.current
    var question by remember { mutableStateOf("") }

    if (s.loading) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
        return
    }
    val st = s.stats ?: return
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(d.gutter),
        horizontalArrangement = Arrangement.spacedBy(d.gap),
        verticalArrangement = Arrangement.spacedBy(d.gap),
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text("Insights", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                Text("Last ${st.weeks.toInt()} weeks", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { Stat("Scheduled / week", "%.1f h".format(st.hoursPerWeek)) }
        item { Stat("Busiest day", st.busiestDay?.getDisplayName(TextStyle.FULL, Locale.getDefault()) ?: "–") }
        item { Stat("Most-booked hour", st.peakHour?.let { "$it:00" } ?: "–") }
        item { Stat("Typical day", listOfNotNull(st.typicalStart, st.typicalEnd).joinToString(" – ") { ScheduleStats.clock(it) }.ifEmpty { "–" }) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Tile {
                Text("When you're booked", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(8.dp))
                Heatmap(st)
            }
        }
        s.reality?.takeIf { it.sessions > 0 || it.onTimeRate != null }?.let { r ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                Tile {
                    Text("Plan vs reality", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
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
            Tile {
                Text("What you spend time on", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(8.dp))
                val max = st.categories.maxOfOrNull { it.hours } ?: 1.0
                if (st.categories.all { it.category == "Other" } && s.aiAvailable) {
                    Text("Tap Analyse to sort your events into categories.", style = MaterialTheme.typography.bodySmall)
                }
                st.categories.take(8).forEach { cat ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(cat.category, Modifier.width(96.dp), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        LinearProgressIndicator(progress = { (cat.hours / max).toFloat() }, modifier = Modifier.weight(1f).height(8.dp), drawStopIndicator = {})
                        Text(" %.1f×/wk".format(cat.perWeek), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Tile(container = MaterialTheme.colorScheme.secondaryContainer, content = MaterialTheme.colorScheme.onSecondaryContainer) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.AutoAwesome, null)
                    Text("  What stands out", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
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
private fun Stat(label: String, value: String) {
    Tile(container = MaterialTheme.colorScheme.surfaceContainerLowest) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun Heatmap(st: ScheduleStats) {
    val base = MaterialTheme.colorScheme.primary
    val empty = MaterialTheme.colorScheme.surfaceContainerHigh
    val hours = 6..22
    val max = st.heatmap.maxOf { row -> hours.maxOf { row[it] } }.coerceAtLeast(0.01)
    Row {
        Column(Modifier.padding(end = 6.dp), verticalArrangement = Arrangement.SpaceEvenly) {
            DayOfWeek.entries.forEach {
                Text(it.getDisplayName(TextStyle.NARROW, Locale.getDefault()), style = MaterialTheme.typography.labelSmall, modifier = Modifier.height(18.dp))
            }
        }
        Canvas(Modifier.weight(1f).aspectRatio(hours.count() / 7f * 18f / 18f * 0.95f)) {
            val cw = size.width / hours.count()
            val ch = size.height / 7
            for (d in 0 until 7) for ((i, h) in hours.withIndex()) {
                val v = (st.heatmap[d][h] / max).toFloat()
                drawRoundRect(
                    color = if (v <= 0.01f) empty else base.copy(alpha = 0.15f + 0.85f * v),
                    topLeft = Offset(i * cw + 1.5f, d * ch + 1.5f),
                    size = Size(cw - 3f, ch - 3f),
                    cornerRadius = CornerRadius(5f, 5f),
                )
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("6h", "10h", "14h", "18h", "22h").forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
