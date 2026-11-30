package io.github.cst1.remindr.ui.plan

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.cst1.remindr.container
import io.github.cst1.remindr.domain.Proposal
import io.github.cst1.remindr.domain.ProposalKind
import io.github.cst1.remindr.ui.common.describe
import io.github.cst1.remindr.ui.common.timeFormat

private val quickPrompts = listOf(
    "I slept badly",
    "Working from home today",
    "Lighten my afternoon",
    "Fit my to-dos in",
    "Plan tomorrow",
)

@Composable
fun PlanScreen() {
    val c = LocalContext.current.container
    val vm: PlanViewModel = viewModel { PlanViewModel(c) }
    val s by vm.state.collectAsStateWithLifecycle()
    var input by remember { mutableStateOf("") }
    val list = rememberLazyListState()
    LaunchedEffect(s.messages.size) { if (s.messages.isNotEmpty()) list.animateScrollToItem(s.messages.lastIndex) }

    Scaffold(
        topBar = {
            TopAppBar(title = {
                Column {
                    Text("Plan", fontWeight = FontWeight.Medium)
                    Text(s.backendLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            })
        },
        bottomBar = {
            Column(Modifier.imePadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    quickPrompts.forEach { p -> AssistChip(onClick = { vm.send(p) }, label = { Text(p) }, shape = CircleShape, enabled = !s.busy) }
                }
                Spacer(Modifier.size(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text("Tell ${s.backendShort} about today…") },
                        shape = RoundedCornerShape(28.dp),
                        maxLines = 4,
                        colors = TextFieldDefaults.colors(
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                    )
                    Spacer(Modifier.size(8.dp))
                    if (s.busy) {
                        LoadingIndicator(Modifier.size(48.dp))
                    } else {
                        FilledIconButton(
                            onClick = { vm.send(input); input = "" },
                            enabled = input.isNotBlank() && s.ready,
                            modifier = Modifier.size(48.dp),
                        ) { Icon(Icons.AutoMirrored.Rounded.Send, "Send") }
                    }
                }
            }
        },
    ) { padding ->
        if (s.messages.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Plan your day together", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.size(8.dp))
                    Text(
                        if (s.ready) "Say how you feel or what changed. ${s.backendShort} sees today's calendar, to-dos, energy, sleep and commute, and proposes changes you can apply."
                        else "Connect Hermes, Claude, OpenAI or your own server in settings first.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(s.messages, key = { it.id }) { m -> MessageRow(m, onApply = { vm.apply(m.id, it) }) }
        }
    }
}

@Composable
private fun MessageRow(m: ChatMessage, onApply: (Int) -> Unit) {
    if (m.fromUser) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(shape = RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp), color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                Text(m.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp).widthIn(max = 300.dp))
            }
        }
        return
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(shape = RoundedCornerShape(22.dp, 22.dp, 22.dp, 6.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
            Text(m.text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = if (m.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
        m.proposals.forEachIndexed { i, p -> ProposalCard(p, applied = i in m.applied, onApply = { onApply(i) }) }
    }
}

@Composable
private fun ProposalCard(p: Proposal, applied: Boolean, onApply: () -> Unit) {
    val (container, content) = when (p.kind) {
        ProposalKind.SCHEDULE_TODO -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        ProposalKind.MOVE_EVENT -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        ProposalKind.ADD_BLOCK -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        ProposalKind.BEDTIME -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurface
    }
    Surface(shape = MaterialTheme.shapes.medium, color = container, contentColor = content, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val verb = when (p.kind) {
                    ProposalKind.SCHEDULE_TODO -> "Schedule"
                    ProposalKind.MOVE_EVENT -> "Move"
                    ProposalKind.ADD_BLOCK -> "Add"
                    ProposalKind.BEDTIME -> "Bedtime"
                }
                Text("$verb · ${p.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                p.start?.let {
                    Text(
                        if (p.kind == ProposalKind.BEDTIME) it.format(timeFormat) else describe(it, p.end, false),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (p.reason.isNotBlank()) Text(p.reason, style = MaterialTheme.typography.bodySmall)
            }
            if (applied) {
                TextButton(onClick = {}, enabled = false) { Icon(Icons.Rounded.Check, null); Text(" Applied") }
            } else {
                FilledTonalButton(onClick = onApply) { Text("Apply") }
            }
        }
    }
}
