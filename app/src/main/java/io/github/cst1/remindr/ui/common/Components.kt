package io.github.cst1.remindr.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.ui.draw.alpha
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.Repeat
import io.github.cst1.remindr.domain.parse.EntryKind
import io.github.cst1.remindr.domain.parse.ParsedEntry
import io.github.cst1.remindr.ui.AgendaItem
import io.github.cst1.remindr.ui.theme.calendarTint
import io.github.cst1.remindr.ui.theme.energyTint
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

val timeFormat: DateTimeFormatter = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
val dateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")

@Composable
fun Tile(
    modifier: Modifier = Modifier,
    container: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    content: Color = MaterialTheme.colorScheme.onSurface,
    onClick: (() -> Unit)? = null,
    brush: androidx.compose.ui.graphics.Brush? = null,
    decor: (@Composable androidx.compose.foundation.layout.BoxScope.() -> Unit)? = null,
    body: @Composable ColumnScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Surface(
        modifier = modifier.pressScale(source),
        shape = MaterialTheme.shapes.large,
        color = if (brush != null) Color.Transparent else container,
        contentColor = content,
        onClick = onClick ?: {},
        enabled = onClick != null,
        interactionSource = source,
    ) {
        Box(if (brush != null) Modifier.background(brush) else Modifier, propagateMinConstraints = true) {
            decor?.let { Box(Modifier.matchParentSize()) { it() } }
            Column(Modifier.padding(LocalDense.current.tilePadding), content = body)
        }
    }
}

@Composable
fun Modifier.pressScale(source: InteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.97f else 1f, spring(dampingRatio = 0.5f, stiffness = 500f), label = "press")
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.padding(start = 4.dp, top = 12.dp, bottom = 6.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
fun EnergyChip(energy: Energy, modifier: Modifier = Modifier) {
    val tint = energyTint(energy)
    Text(
        "${energy.emoji} ${energy.label}",
        modifier = modifier.clip(CircleShape).background(tint.container).padding(horizontal = 10.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelMedium,
        color = tint.content,
    )
}

@Composable
fun EnergyPicker(selected: Energy?, onSelect: (Energy?) -> Unit, modifier: Modifier = Modifier, allowNone: Boolean = true) {
    val options: List<Energy?> = if (allowNone) listOf(null) + Energy.entries else Energy.entries
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, e ->
            ToggleButton(
                checked = selected == e,
                onCheckedChange = { onSelect(e) },
                modifier = Modifier.weight(1f),
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) {
                Text(e?.let { "${it.emoji} ${if (it == Energy.MEDIUM) "Med" else it.label}" } ?: "None", maxLines = 1)
            }
        }
    }
}

@Composable
fun ChoiceRow(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        options.forEachIndexed { i, label ->
            ToggleButton(
                checked = i == selected,
                onCheckedChange = { onSelect(i) },
                modifier = Modifier.weight(1f),
                contentPadding = if (compact) androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp) else androidx.compose.material3.ButtonDefaults.ContentPadding,
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
fun IntakeButtons(counts: Map<io.github.cst1.remindr.domain.Intake, Int>, onTake: (io.github.cst1.remindr.domain.Intake) -> Unit, modifier: Modifier = Modifier) {
    val dark = androidx.compose.foundation.isSystemInDarkTheme()
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        io.github.cst1.remindr.domain.Intake.entries.forEach { kind ->
            val (bg, fg) = when (kind) {
                io.github.cst1.remindr.domain.Intake.COFFEE -> if (dark) Color(0xFF4A3424) to Color(0xFFF3D9C4) else Color(0xFFF6E3D3) to Color(0xFF5A3A22)
                io.github.cst1.remindr.domain.Intake.IR -> if (dark) Color(0xFF4A3A10) to Color(0xFFFFE08A) else Color(0xFFFFF0C2) to Color(0xFF6B4D00)
                io.github.cst1.remindr.domain.Intake.XR -> if (dark) Color(0xFF2E2A55) to Color(0xFFDCD6FF) else Color(0xFFE9E5FF) to Color(0xFF3A2F8A)
            }
            Surface(
                onClick = { onTake(kind) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(22.dp),
                color = bg,
                contentColor = fg,
            ) {
                Column(Modifier.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(kind.emoji, style = MaterialTheme.typography.headlineSmall)
                    Text(
                        when (kind) {
                            io.github.cst1.remindr.domain.Intake.COFFEE -> "Coffee"
                            io.github.cst1.remindr.domain.Intake.IR -> "IR pill"
                            io.github.cst1.remindr.domain.Intake.XR -> "XR pill"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    val n = counts[kind] ?: 0
                    Text(if (n == 0) "+1" else "×$n today", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
fun SoftCard(item: AgendaItem, onClick: () -> Unit, onToggle: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    when (item) {
        is AgendaItem.Event -> {
            val tint = calendarTint(item.event.color)
            val declined = item.event.declined
            Surface(
                onClick = onClick,
                modifier = modifier.fillMaxWidth().then(if (declined) Modifier.alpha(0.55f) else Modifier),
                shape = MaterialTheme.shapes.medium,
                color = tint.container,
                contentColor = tint.content,
            ) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textDecoration = if (declined) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                        )
                        val sub = listOfNotNull(
                            if (item.allDay) "All day" else "${item.start.format(timeFormat)} – ${item.end.format(timeFormat)}",
                            item.event.location,
                        ).joinToString(" · ")
                        Text(sub, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (item.event.invited && item.event.selfStatus == android.provider.CalendarContract.Attendees.ATTENDEE_STATUS_INVITED) {
                            Text(
                                "Invitation · tap to reply",
                                modifier = Modifier.padding(top = 4.dp).clip(CircleShape).background(tint.content.copy(alpha = 0.12f)).padding(horizontal = 8.dp, vertical = 2.dp),
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                    item.energy?.let { Spacer(Modifier.width(8.dp)); Text(it.emoji) }
                    val meet = item.meet
                    if (meet != null && !declined && (item.allDay || item.end.isAfter(LocalDateTime.now()))) {
                        Spacer(Modifier.width(8.dp))
                        JoinButton(meet, tint.content, tint.container)
                    }
                }
            }
        }
        is AgendaItem.Reminder -> {
            Surface(
                onClick = onClick,
                modifier = modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
            ) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CheckCircle(checked = item.reminder.done, onClick = onToggle)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val start = item.start
                        val sub = listOfNotNull(
                            when {
                                start == null -> null
                                start.toLocalDate().isBefore(LocalDate.now()) -> "Overdue · ${start.format(dateFormat)}"
                                item.allDay -> "Today"
                                else -> start.format(timeFormat)
                            },
                            item.reminder.location,
                        ).joinToString(" · ")
                        if (sub.isNotEmpty()) {
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    item.energy?.let { EnergyChip(it) }
                }
            }
        }
    }
}

@Composable
fun ScreenHeader(title: String, subtitle: String? = null, modifier: Modifier = Modifier, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = if (LocalDense.current.dense) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (subtitle != null && !LocalDense.current.dense) {
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }
}

@Composable
fun TileHeader(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: PillTint) {
    Row(Modifier.padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        ShapeBadge(icon, tint, Blob.entries[Math.floorMod(title.hashCode(), Blob.entries.size)])
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun StatTile(value: String, label: String, tint: PillTint, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        color = tint.container(),
        contentColor = tint.content(),
        border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, tint.content()) else null,
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun PillTint.container(): Color = Color(if (androidx.compose.foundation.isSystemInDarkTheme()) dark else light)

@Composable
fun PillTint.content(): Color = Color(if (androidx.compose.foundation.isSystemInDarkTheme()) onDark else onLight)

@Composable
fun JoinButton(link: String, container: Color, content: Color, modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.material3.Button(
        onClick = { context.openLink(link) },
        modifier = modifier.height(34.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = container, contentColor = content),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
    ) {
        Icon(Icons.Rounded.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Join", style = MaterialTheme.typography.labelLarge)
    }
}

fun android.content.Context.openLink(link: String) {
    runCatching {
        startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
fun CheckCircle(checked: Boolean, onClick: (() -> Unit)?) {
    val color = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier.size(24.dp).clip(CircleShape)
            .then(if (checked) Modifier.background(color) else Modifier.border(2.dp, MaterialTheme.colorScheme.outline, CircleShape))
            .then(if (onClick != null) Modifier.clickable(role = Role.Checkbox, onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
    }
}

@Composable
fun QuickAddBar(
    text: String,
    onText: (String) -> Unit,
    preview: ParsedEntry?,
    aiAvailable: Boolean,
    busy: Boolean,
    onSubmit: () -> Unit,
    onAi: () -> Unit,
    modifier: Modifier = Modifier,
    onVoice: (() -> Unit)? = null,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
) {
    Column(modifier.fillMaxWidth()) {
        if (preview != null && text.isNotBlank()) {
            ParsePreview(preview, Modifier.padding(bottom = if (LocalDense.current.dense) 4.dp else 8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextField(
                value = text,
                onValueChange = onText,
                modifier = Modifier.weight(1f).then(focusRequester?.let { Modifier.focusRequester(it) } ?: Modifier),
                placeholder = { Text("Lunch with Sam fri 1pm…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = onVoice?.let { v -> { IconButton(onClick = v) { Icon(Icons.Rounded.Mic, contentDescription = "Speak") } } },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onSubmit() }),
                trailingIcon = if (aiAvailable) {
                    {
                        IconButton(onClick = onAi, enabled = text.isNotBlank() && !busy) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = "Parse with AI")
                        }
                    }
                } else null,
            )
            Spacer(Modifier.width(8.dp))
            if (busy) {
                LoadingIndicator(Modifier.size(48.dp))
            } else {
                FilledIconButton(onClick = onSubmit, enabled = text.isNotBlank(), modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Add")
                }
            }
        }
    }
}

@Composable
fun ParsePreview(p: ParsedEntry, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        val (kindIcon, kindLabel) = when (p.kind) {
            EntryKind.EVENT -> Icons.Rounded.Event to "Event"
            EntryKind.REMINDER -> Icons.Rounded.TaskAlt to "Reminder"
            EntryKind.NOTE -> Icons.Rounded.Notes to "Note"
        }
        PreviewChip(kindIcon, kindLabel)
        p.start?.let { PreviewChip(Icons.Rounded.Schedule, describe(it, p.end, p.allDay)) }
        p.location?.let { PreviewChip(Icons.Rounded.LocationOn, it) }
        if (p.repeat != Repeat.NONE) PreviewChip(Icons.Rounded.Repeat, p.repeat.label)
        p.energy?.let { EnergyChip(it, Modifier.align(Alignment.CenterVertically)) }
    }
}

@Composable
private fun PreviewChip(icon: ImageVector, label: String) {
    SuggestionChip(
        onClick = {},
        label = { Text(label, maxLines = 1) },
        icon = { Icon(icon, null, Modifier.size(18.dp)) },
        shape = CircleShape,
    )
}

fun describe(start: LocalDateTime, end: LocalDateTime?, allDay: Boolean): String {
    val today = LocalDate.now()
    val day = when (start.toLocalDate()) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> start.format(dateFormat)
    }
    if (allDay) return day
    val range = if (end != null && end.toLocalDate() == start.toLocalDate()) "${start.format(timeFormat)}–${end.format(timeFormat)}" else start.format(timeFormat)
    return "$day $range"
}

@Composable
fun VSpace(h: Int) = Spacer(Modifier.height(h.dp))
