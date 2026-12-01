package io.github.cst1.remindr.ui.sheets

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.cst1.remindr.container
import io.github.cst1.remindr.data.db.ReminderEntity
import io.github.cst1.remindr.ui.common.dateFormat
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

const val STALE_DAYS = 3L

@Composable
fun AmnestySheet(onDismiss: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<ReminderEntity>>(emptyList()) }
    var suggestions by remember { mutableStateOf<Map<Long, Pair<String, String>>>(emptyMap()) }
    var asking by remember { mutableStateOf(false) }
    suspend fun reload() {
        items = c.reminders.staleBefore(Instant.now().minus(Duration.ofDays(STALE_DAYS)).toEpochMilli())
    }
    LaunchedEffect(Unit) { reload() }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Sweep stale to-dos", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                "Overdue by more than $STALE_DAYS days. Dropping one is a decision, not a failure.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (items.isEmpty()) Text("All clear ✨", style = MaterialTheme.typography.bodyLarge)
            if (items.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(enabled = !asking, onClick = {
                        scope.launch {
                            asking = true
                            suggestions = c.smart.triage(c.settings.current(), items.map { it.id to it.title })
                            asking = false
                        }
                    }) { Text(if (asking) "Asking Hermes…" else "Ask Hermes") }
                    if (suggestions.isNotEmpty()) {
                        TextButton(onClick = {
                            scope.launch {
                                suggestions.forEach { (id, s) -> if (s.first != "keep" && s.first != "chunk") c.actions.triageAction(id, s.first) }
                                suggestions = emptyMap()
                                reload()
                            }
                        }) { Text("Apply suggestions") }
                    }
                }
            }
            items.forEach { r ->
                val zone = ZoneId.systemDefault()
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(r.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Due ${Instant.ofEpochMilli(r.dueAt!!).atZone(zone).format(dateFormat)}" +
                                (suggestions[r.id]?.let { " · Hermes: ${it.first.replace('_', ' ')}, ${it.second}" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("drop" to "Drop", "tomorrow" to "Tomorrow", "next_week" to "Next week", "someday" to "Someday").forEach { (action, label) ->
                                AssistChip(
                                    onClick = { scope.launch { c.actions.triageAction(r.id, action); reload() } },
                                    label = { Text(label) },
                                    shape = CircleShape,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
