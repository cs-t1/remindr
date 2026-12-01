package io.github.cst1.remindr.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.cst1.remindr.ai.RunControl
import io.github.cst1.remindr.desktop.ChatMsg
import io.github.cst1.remindr.desktop.Store
import io.github.cst1.remindr.domain.Proposal
import io.github.cst1.remindr.domain.ProposalKind
import java.time.format.DateTimeFormatter

private val starters = listOf(
    "Plan my day",
    "I'm running low, lighten today",
    "Find two hours for deep work this week",
    "What should I prepare for tomorrow?",
)

@Composable
fun PlanPane(store: Store) {
    var text by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(store.chat.size, store.thinking) {
        val n = store.chat.size + if (store.thinking) 1 else 0
        if (n > 0) list.animateScrollToItem(n - 1)
    }
    fun send(t: String = text) {
        if (t.isBlank() || store.thinking) return
        store.send(t.trim())
        text = ""
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Plan with Hermes", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                Text(
                    if (store.config.hermesReady) "Same conversation as your phone: ${store.config.hermesConversation}" else "Connect Hermes in Settings to start",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (store.chat.isEmpty() && !store.thinking) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("✨", style = MaterialTheme.typography.displaySmall)
                    Text("Tell Hermes how you feel or what changed. It sees your next two days and proposes moves you can apply.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                        starters.forEach { s -> AssistChip(onClick = { send(s) }, label = { Text(s) }) }
                    }
                }
            }
            LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxSize()) {
                itemsIndexed(store.chat) { i, m -> Message(m, i, store) }
                if (store.thinking) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, top = 4.dp)) {
                            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.size(10.dp))
                            Text(store.runStatus?.let { "Hermes is $it" } ?: "Hermes is thinking…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        store.control?.let { ControlCard(it, store) }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f).onPreviewKeyEvent {
                    if (it.key == Key.Enter && it.type == KeyEventType.KeyDown && !it.isShiftPressed) {
                        send()
                        true
                    } else {
                        false
                    }
                },
                placeholder = { Text("Slept badly, push the hard stuff to the afternoon…") },
                maxLines = 4,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    unfocusedBorderColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            )
            Spacer(Modifier.size(10.dp))
            FilledIconButton(onClick = { send() }, enabled = text.isNotBlank() && !store.thinking) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
            }
        }
    }
}

@Composable
private fun Message(m: ChatMsg, index: Int, store: Store) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.fromUser) Arrangement.End else Arrangement.Start) {
        Column(Modifier.widthIn(max = 640.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (m.fromUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLowest,
                contentColor = if (m.fromUser) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
            ) {
                SelectionContainer {
                    Text(m.text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyLarge)
                }
            }
            m.proposals.forEachIndexed { i, p -> ProposalCard(p, applied = i in m.applied) { store.apply(index, i) } }
        }
    }
}

private val dayTime = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")

@Composable
private fun ProposalCard(p: Proposal, applied: Boolean, onApply: () -> Unit) {
    val (label, tint) = when (p.kind) {
        ProposalKind.MOVE_EVENT -> "Move" to MaterialTheme.colorScheme.tertiaryContainer
        ProposalKind.WAKE -> "Wake-up" to MaterialTheme.colorScheme.secondaryContainer
        ProposalKind.BEDTIME -> "Bedtime" to MaterialTheme.colorScheme.secondaryContainer
        else -> (p.blockType?.replaceFirstChar { it.uppercase() } ?: "Add") to MaterialTheme.colorScheme.primaryContainer
    }
    Tile(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(label, tint, MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.size(10.dp))
            Text(p.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            if (applied) {
                Text("Done ✓", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            } else {
                FilledTonalButton(onClick = onApply) { Text("Apply") }
            }
        }
        val time = listOfNotNull(p.start?.format(dayTime), p.end?.format(DateTimeFormatter.ofPattern("HH:mm"))).joinToString(" – ")
        val where = p.calendar?.let { " · $it" } ?: ""
        if (time.isNotEmpty()) Text(time + where, style = MaterialTheme.typography.bodyMedium)
        if (p.reason.isNotBlank()) Text(p.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ControlCard(c: RunControl, store: Store) {
    var answer by remember(c.requestId) { mutableStateOf("") }
    Tile(Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
        Text(if (c.kind == "clarify") "Hermes has a question" else "Hermes wants to run something", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        SelectionContainer { Text(c.text, style = MaterialTheme.typography.bodyMedium) }
        if (c.kind == "clarify") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(answer, { answer = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Your answer") }, shape = CircleShape)
                Spacer(Modifier.size(8.dp))
                Button(onClick = { store.answer(answer) }, enabled = answer.isNotBlank()) { Text("Answer") }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { store.answer("once") }) { Text("Allow once") }
                OutlinedButton(onClick = { store.answer("session") }) { Text("This session") }
                OutlinedButton(onClick = { store.answer("always") }) { Text("Always") }
                TextButton(onClick = { store.answer("deny") }) { Text("Deny") }
            }
        }
    }
}
