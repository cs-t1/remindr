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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.draw.alpha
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
import io.github.cst1.remindr.domain.PlanHorizon
import io.github.cst1.remindr.domain.PlanRequest
import io.github.cst1.remindr.domain.Proposal
import io.github.cst1.remindr.domain.ProposalKind
import io.github.cst1.remindr.ui.common.PillTint
import io.github.cst1.remindr.ui.common.describe
import io.github.cst1.remindr.ui.common.emojiFor
import io.github.cst1.remindr.ui.common.timeFormat

@Composable
fun PlanScreen(onOpenSettings: () -> Unit = {}, quick: Pair<String, Long>? = null) {
    val c = LocalContext.current.container
    val vm: PlanViewModel = viewModel { PlanViewModel(c) }
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(quick) { quick?.let { (name, token) -> vm.runQuick(name, token) } }
    var horizon by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(PlanHorizon.TODAY) }
    var asking by remember { mutableStateOf(false) }
    var input by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Plan", fontWeight = FontWeight.Medium)
                        Text(s.backendLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!s.ready) {
                item(key = "connect") {
                    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Connect Hermes to plan", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                            Text("Each button sends Hermes your calendar, to-dos, energy and sleep, and comes back with changes you can apply.", style = MaterialTheme.typography.bodyMedium)
                            FilledTonalButton(onClick = onOpenSettings) { Text("Open settings") }
                        }
                    }
                }
            }
            if (s.busy) {
                item(key = "working") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LoadingIndicator(Modifier.size(28.dp))
                            Text("  ${s.backendShort} · ${s.status ?: "thinking"}", style = MaterialTheme.typography.bodyMedium)
                        }
                        s.control?.let { ctl -> ControlCard(ctl, vm::answer) }
                    }
                }
            }
            items(s.results, key = { it.id }) { r -> ResultCard(r, onApply = { vm.apply(r.id, it) }, onApplyAll = { vm.applyAll(r.id) }, onDismiss = { vm.dismiss(r.id) }) }
            item(key = "quick") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Quick schedules", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                    val horizons = listOf(PlanHorizon.TODAY, PlanHorizon.WEEK, PlanHorizon.MONTH)
                    io.github.cst1.remindr.ui.common.ChoiceRow(horizons.map { it.label }, horizons.indexOf(horizon).coerceAtLeast(0), { horizon = horizons[it] })
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        s.quickSchedules.forEachIndexed { i, q ->
                            Pill(q.name, q.summary, enabled = s.ready && !s.busy, emoji = emojiFor(q.name), tint = PillTint.entries[i % PillTint.entries.size]) {
                                vm.run(PlanRequest.Schedule(q, horizon))
                            }
                        }
                        Pill("Edit", null, enabled = true, emoji = "✏️", onClick = onOpenSettings)
                    }
                }
            }
            item(key = "shape") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Shape the day", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val on = s.ready && !s.busy
                        Pill("Organize today", null, on, "☀️", PillTint.BUTTER) { vm.run(PlanRequest.Organize(PlanHorizon.TODAY)) }
                        Pill("Organize tomorrow", null, on, "🌅", PillTint.PEACH) { vm.run(PlanRequest.Organize(PlanHorizon.TOMORROW)) }
                        Pill("Organize the week", null, on, "🗓️", PillTint.SKY) { vm.run(PlanRequest.Organize(PlanHorizon.WEEK)) }
                        Pill("Offload today", null, on, "🪶", PillTint.MINT) { vm.run(PlanRequest.Offload) }
                        Pill("Load today more", null, on, "⚡", PillTint.ROSE) { vm.run(PlanRequest.LoadMore) }
                        if (s.hermes) {
                            Pill("Travel times", null, on, "🚆") { vm.refreshTravel() }
                            Pill("Sync Hermes tasks", null, on, "🔄") { vm.syncTasks() }
                        }
                        Pill("Something else…", null, s.ready, "💬") { asking = !asking }
                    }
                    if (asking) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextField(
                                value = input,
                                onValueChange = { input = it },
                                modifier = Modifier.weight(1f),
                                placeholder = { Text("Add dentist Tuesday 3pm, slept badly…") },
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
                            FilledIconButton(
                                onClick = {
                                    vm.run(PlanRequest.Custom(input.trim()))
                                    input = ""
                                    asking = false
                                },
                                enabled = input.isNotBlank() && !s.busy,
                                modifier = Modifier.size(48.dp),
                            ) { Icon(Icons.AutoMirrored.Rounded.Send, "Send") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Pill(title: String, detail: String?, enabled: Boolean, emoji: String? = null, tint: PillTint? = null, onClick: () -> Unit) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    val bg = tint?.let { Color(if (dark) it.dark else it.light) } ?: Color.Transparent
    val fg = tint?.let { Color(if (dark) it.onDark else it.onLight) } ?: MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(22.dp),
        color = bg,
        contentColor = fg,
        border = if (tint == null) androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
        modifier = Modifier.alpha(if (enabled) 1f else 0.5f),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 16.dp, top = if (detail == null) 10.dp else 8.dp, bottom = if (detail == null) 10.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
            emoji?.let { Text(it, style = MaterialTheme.typography.titleMedium); Spacer(Modifier.size(8.dp)) }
            Column {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                detail?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.75f)) }
            }
        }
    }
}

@Composable
private fun ResultCard(r: PlanResult, onApply: (Int) -> Unit, onApplyAll: () -> Unit, onDismiss: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                if (r.proposals.indices.count { it !in r.applied } > 1) TextButton(onClick = onApplyAll) { Text("Apply all") }
                androidx.compose.material3.IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Dismiss") }
            }
            Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (r.text.isNotBlank()) Text(r.text, style = MaterialTheme.typography.bodyMedium, color = if (r.error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                if (r.proposals.isEmpty() && !r.error && r.context != null) Text("No changes suggested.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                r.proposals.forEachIndexed { i, p -> ProposalCard(p, applied = i in r.applied, onApply = { onApply(i) }) }
            }
        }
    }
}

@Composable
private fun ControlCard(ctl: io.github.cst1.remindr.ai.RunControl, answer: (String?, String?) -> Unit) {
    var reply by remember { mutableStateOf("") }
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (ctl.kind == "clarify") "Hermes asks" else "Hermes wants to", style = MaterialTheme.typography.labelLarge)
            Text(ctl.text, style = MaterialTheme.typography.bodyMedium)
            if (ctl.kind == "clarify") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextField(reply, { reply = it }, Modifier.weight(1f), placeholder = { Text("Your answer") }, shape = RoundedCornerShape(20.dp),
                        colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                    TextButton(onClick = { answer(null, reply) }, enabled = reply.isNotBlank()) { Text("Send") }
                }
            } else {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { answer("once", null) }) { Text("Allow once") }
                    TextButton(onClick = { answer("session", null) }) { Text("This session") }
                    TextButton(onClick = { answer("deny", null) }) { Text("Deny") }
                }
            }
        }
    }
}

@Composable
private fun ProposalCard(p: Proposal, applied: Boolean, onApply: () -> Unit) {
    val (container, content) = when (p.kind) {
        ProposalKind.SCHEDULE_TODO -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        ProposalKind.MOVE_EVENT -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        ProposalKind.ADD_BLOCK -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        ProposalKind.BEDTIME, ProposalKind.WAKE -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurface
    }
    Surface(shape = MaterialTheme.shapes.medium, color = container, contentColor = content, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val verb = when (p.kind) {
                    ProposalKind.SCHEDULE_TODO -> "Schedule"
                    ProposalKind.MOVE_EVENT -> "Move"
                    ProposalKind.ADD_BLOCK -> "Add"
                    ProposalKind.BEDTIME -> "Bedtime"
                    ProposalKind.WAKE -> "Wake-up alarm"
                }
                Text("$verb · ${p.title}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
                p.start?.let {
                    Text(
                        if (p.kind == ProposalKind.BEDTIME || p.kind == ProposalKind.WAKE) describe(it, null, false) else describe(it, p.end, false),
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
