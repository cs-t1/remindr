package io.github.cst1.remindr.ui.settings

import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.DirectionsTransit
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Surface
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cst1.remindr.container
import io.github.cst1.remindr.data.calendar.CalendarInfo
import io.github.cst1.remindr.data.settings.AiProvider
import io.github.cst1.remindr.data.settings.AppSettings
import io.github.cst1.remindr.data.settings.SecretStore
import io.github.cst1.remindr.ui.common.ChoiceRow
import io.github.cst1.remindr.ui.common.Tile
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val s by c.settings.settings.collectAsStateWithLifecycle(AppSettings())
    var calendars by remember { mutableStateOf<List<CalendarInfo>>(emptyList()) }
    LaunchedEffect(Unit) { calendars = c.calendar.calendars() }
    fun set(f: (AppSettings) -> AppSettings) = scope.launch {
        c.settings.update(f)
        c.rescheduleAll()
        io.github.cst1.remindr.widget.QuickScheduleWidget.refresh(c.context)
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Settings", fontWeight = FontWeight.SemiBold) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Tile {
                io.github.cst1.remindr.ui.common.TileHeader("Assistant", androidx.compose.material.icons.Icons.Rounded.AutoAwesome, io.github.cst1.remindr.ui.common.PillTint.LAVENDER)
                Label("Provider")
                ChoiceRow(listOf("Off", "Hermes", "Custom"), AiProvider.entries.indexOf(s.aiProvider), { i -> set { it.copy(aiProvider = AiProvider.entries[i], aiModel = "") } })
                when (s.aiProvider) {
                    AiProvider.HERMES -> {
                        Field("Hermes API URL", s.hermesUrl, "http://eros.mesh.geosurge:8642/v1", error = urlError(s.hermesUrl, true)) { v -> set { it.copy(hermesUrl = v.trim()) } }
                        SecretField("API_SERVER_KEY", SecretStore.HERMES_KEY)
                        Field("Conversation", s.hermesConversation, "remindr-planning") { v -> set { it.copy(hermesConversation = v.trim().ifBlank { "remindr-planning" }) } }
                        ConnectionTest { c.smart.testConnection(c.settings.current()) }
                    }
                    AiProvider.CUSTOM -> {
                        Field("Base URL", s.aiBaseUrl, "http://192.168.1.10:11434/v1", error = urlError(s.aiBaseUrl, false)) { v -> set { it.copy(aiBaseUrl = v.trim()) } }
                        Field("Model", s.aiModel, "llama3.3") { v -> set { it.copy(aiModel = v.trim()) } }
                        SecretField("API key (optional)", SecretStore.CUSTOM_KEY)
                        ConnectionTest { c.smart.testConnection(c.settings.current()) }
                    }
                    AiProvider.OFF -> Text("Everything still works on-device: quick-add parsing, energy curve and slot finding. Connect Hermes for planning, insights and smarter parsing; Hermes signs in to your models on your Mac.", style = MaterialTheme.typography.bodySmall)
                }
            }
            Tile {
                io.github.cst1.remindr.ui.common.TileHeader("Quick schedules", androidx.compose.material.icons.Icons.Rounded.EventAvailable, io.github.cst1.remindr.ui.common.PillTint.PEACH)
                Text(
                    "Buttons in Plan. Hermes finds a free slot for each one today, this week or this month.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                var editing by remember { mutableStateOf<Int?>(null) }
                s.quickSchedules.forEachIndexed { i, q ->
                    androidx.compose.material3.ListItem(
                        headlineContent = { Text(q.name) },
                        supportingContent = { Text(q.summary) },
                        trailingContent = {
                            IconButton(onClick = { set { it.copy(quickSchedules = it.quickSchedules.filterIndexed { j, _ -> j != i }) } }) {
                                Icon(androidx.compose.material.icons.Icons.Rounded.Close, "Remove ${q.name}")
                            }
                        },
                        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        modifier = Modifier.clickable { editing = i },
                    )
                }
                OutlinedButton(onClick = { editing = -1 }) { Text("Add a quick schedule") }
                editing?.let { i ->
                    QuickScheduleDialog(
                        initial = s.quickSchedules.getOrNull(i) ?: io.github.cst1.remindr.domain.QuickSchedule("", 30),
                        calendars = calendars.filter { it.writable }.map { it.name }.distinct(),
                        onDismiss = { editing = null },
                        onSave = { q ->
                            set { st -> st.copy(quickSchedules = if (i in st.quickSchedules.indices) st.quickSchedules.mapIndexed { j, old -> if (j == i) q else old } else st.quickSchedules + q) }
                            editing = null
                        },
                    )
                }
            }
            Tile {
                io.github.cst1.remindr.ui.common.TileHeader("Calendars", androidx.compose.material.icons.Icons.Rounded.CalendarMonth, io.github.cst1.remindr.ui.common.PillTint.SKY)
                Text(
                    "Hermes picks the calendar for each event. Quick add also files #work into a calendar named Work.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val writable = calendars.filter { it.writable }
                if (writable.isNotEmpty()) {
                    Label("Log coffee and pills to")
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val chosen = s.intakeCalendarId ?: writable.firstOrNull { it.name.equals(it.account, true) }?.id ?: writable.first().id
                        writable.forEach { cal ->
                            androidx.compose.material3.FilterChip(
                                selected = cal.id == chosen,
                                onClick = { set { it.copy(intakeCalendarId = cal.id) } },
                                label = { Text(cal.name) },
                                shape = androidx.compose.foundation.shape.CircleShape,
                            )
                        }
                    }
                    Label("Show in agenda")
                }
                calendars.forEach { cal ->
                    Toggle(cal.name, cal.id !in s.hiddenCalendars) { on ->
                        set { it.copy(hiddenCalendars = if (on) it.hiddenCalendars - cal.id else it.hiddenCalendars + cal.id) }
                    }
                }
                if (calendars.isEmpty()) Text("No calendars yet. Grant calendar access, and add Google or CalDAV (DAVx⁵) accounts in Android settings.", style = MaterialTheme.typography.bodySmall)
            }
            Tile {
                io.github.cst1.remindr.ui.common.TileHeader("Commute", androidx.compose.material.icons.Icons.Rounded.DirectionsTransit, io.github.cst1.remindr.ui.common.PillTint.MINT)
                Field("Home", s.commute.home, "12 rue Example, Paris") { v -> set { it.copy(commute = it.commute.copy(home = v)) } }
                Field("Work", s.commute.work, "Office address") { v -> set { it.copy(commute = it.commute.copy(work = v)) } }
                Field("Usual commute (min)", s.commute.defaultMinutes.toString(), "30", KeyboardType.Number) { v ->
                    v.toIntOrNull()?.let { m -> set { it.copy(commute = it.commute.copy(defaultMinutes = m)) } }
                }
                Label("Mode")
                val modes = listOf("transit", "walking", "cycling", "driving")
                ChoiceRow(listOf("Transit", "Walk", "Bike", "Car"), modes.indexOf(s.commute.mode).coerceAtLeast(0), { i ->
                    set { it.copy(commute = it.commute.copy(mode = modes[i])) }
                })
            }
            Tile {
                io.github.cst1.remindr.ui.common.TileHeader("Notifications", androidx.compose.material.icons.Icons.Rounded.Notifications, io.github.cst1.remindr.ui.common.PillTint.BUTTER)
                Toggle("Transition nudges", s.transitionNudges) { on -> set { it.copy(transitionNudges = on) } }
                if (s.transitionNudges) {
                    Label("Minutes before")
                    val leads = listOf(5, 10, 15, 20)
                    ChoiceRow(leads.map { "$it" }, leads.indexOf(s.transitionLeadMinutes).coerceAtLeast(0), { i ->
                        set { it.copy(transitionLeadMinutes = leads[i]) }
                    })
                }
                Toggle("Next-up Live Update", s.nextUpLiveUpdates) { on -> set { it.copy(nextUpLiveUpdates = on) } }
                Toggle("Morning brief at 7:30", s.morningBrief) { on -> set { it.copy(morningBrief = on) } }
                Toggle("Wake-up alarms from calendar", s.wakeAlarms) { on -> set { it.copy(wakeAlarms = on) } }
                if (s.wakeAlarms) {
                    Text(
                        "Events in a calendar named Alarms, or titled \"Wake up…\" or \"⏰…\", ring as alarms.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val ctx = LocalContext.current
                    val nm = remember { ctx.getSystemService(android.app.NotificationManager::class.java) }
                    if (android.os.Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) {
                        OutlinedButton(onClick = {
                            ctx.startActivity(
                                android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, android.net.Uri.parse("package:${ctx.packageName}")),
                            )
                        }) { Text("Allow full-screen alarms") }
                    }
                    Toggle("Set tomorrow's alarm each evening", s.autoAlarm) { on -> set { it.copy(autoAlarm = on) } }
                    if (s.autoAlarm) {
                        Text(
                            "First thing before noon, minus travel and getting ready. Hermes adjusts it when it's connected. An alarm you set yourself is never moved.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val checks = listOf(20 * 60 + 30, 21 * 60 + 30, 22 * 60 + 30, 23 * 60 + 30)
                        Text("Check at", style = MaterialTheme.typography.labelLarge)
                        ChoiceRow(checks.map { "%d:%02d".format(it / 60, it % 60) }, checks.indexOf(s.autoAlarmMinute).coerceAtLeast(0), { i ->
                            set { it.copy(autoAlarmMinute = checks[i]) }
                        })
                        val preps = listOf(30, 45, 60, 75, 90)
                        Text("Getting ready takes (min)", style = MaterialTheme.typography.labelLarge)
                        ChoiceRow(preps.map { "$it" }, preps.indexOf(s.prepMinutes).coerceAtLeast(0), { i ->
                            set { it.copy(prepMinutes = preps[i]) }
                        })
                    }
                }
                Toggle("Energy check-in nudges (10, 14, 18 h)", s.checkInNudges) { on -> set { it.copy(checkInNudges = on) } }
                Text("Repeat reminders until done", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 8.dp))
                val nags = listOf(0, 5, 10, 15, 30)
                ChoiceRow(nags.map { if (it == 0) "Off" else "$it min" }, nags.indexOf(s.nagMinutes).coerceAtLeast(0), { i -> set { it.copy(nagMinutes = nags[i]) } }, compact = true)
                Text(
                    "A to-do reminder comes back until you tap Done or snooze it. Swiping it away doesn't stop it. Quiet from 22:00 to 8:00.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Tile {
                io.github.cst1.remindr.ui.common.TileHeader("Routines", androidx.compose.material.icons.Icons.Rounded.Checklist, io.github.cst1.remindr.ui.common.PillTint.MINT)
                Text(
                    "Step-by-step routines with a timer for each step. Start them from Today; one marked \"after the alarm\" is offered when you tap I'm up.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                var editingRoutine by remember { mutableStateOf<Int?>(null) }
                s.routines.forEachIndexed { i, r ->
                    androidx.compose.material3.ListItem(
                        headlineContent = { Text(r.name) },
                        supportingContent = { Text("${r.steps.size} steps · ${r.minutes} min" + if (r.afterWake) " · after the alarm" else "") },
                        trailingContent = {
                            IconButton(onClick = { set { it.copy(routines = it.routines.filterIndexed { j, _ -> j != i }) } }) {
                                Icon(androidx.compose.material.icons.Icons.Rounded.Close, "Remove ${r.name}")
                            }
                        },
                        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        modifier = Modifier.clickable { editingRoutine = i },
                    )
                }
                OutlinedButton(onClick = { editingRoutine = -1 }) { Text("Add a routine") }
                Toggle("Speak each step aloud", s.speakSteps) { on -> set { it.copy(speakSteps = on) } }
                editingRoutine?.let { i ->
                    RoutineDialog(
                        initial = s.routines.getOrNull(i) ?: io.github.cst1.remindr.domain.Routine("", listOf(io.github.cst1.remindr.domain.RoutineStep("", 5))),
                        onDismiss = { editingRoutine = null },
                        onSave = { r ->
                            set { st ->
                                val list = if (i in st.routines.indices) st.routines.mapIndexed { j, old -> if (j == i) r else old } else st.routines + r
                                st.copy(routines = if (r.afterWake) list.map { if (it !== r && it.afterWake && it.name != r.name) it.copy(afterWake = false) else it } else list)
                            }
                            editingRoutine = null
                        },
                    )
                }
            }
            Tile {
                io.github.cst1.remindr.ui.common.TileHeader("Look", androidx.compose.material.icons.Icons.Rounded.Palette, io.github.cst1.remindr.ui.common.PillTint.ROSE)
                Toggle("Match my wallpaper colours", s.wallpaperColors) { on -> set { it.copy(wallpaperColors = on) } }
                Text(
                    "Off uses remindr's own palette. On follows your phone's Material You colours.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Tile {
                io.github.cst1.remindr.ui.common.TileHeader("Home-screen widget", androidx.compose.material.icons.Icons.Rounded.Widgets, io.github.cst1.remindr.ui.common.PillTint.ROSE)
                Text(
                    "Today, your energy and what's next. Tap a day or the arrows to look ahead; tap the date to come back to today.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val ctx = LocalContext.current
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                OutlinedButton(onClick = {
                    scope.launch {
                        androidx.glance.appwidget.GlanceAppWidgetManager(ctx)
                            .requestPinGlanceAppWidget(io.github.cst1.remindr.widget.AgendaWidgetReceiver::class.java)
                    }
                }) { Text("Add agenda widget") }
                OutlinedButton(onClick = {
                    scope.launch {
                        androidx.glance.appwidget.GlanceAppWidgetManager(ctx)
                            .requestPinGlanceAppWidget(io.github.cst1.remindr.widget.QuickScheduleWidgetReceiver::class.java)
                    }
                }) { Text("Add quick schedule widget") }
            }
            Tile {
                io.github.cst1.remindr.ui.common.TileHeader("Parsing", androidx.compose.material.icons.Icons.Rounded.TextFields, io.github.cst1.remindr.ui.common.PillTint.LAVENDER)
                Toggle("Day before month (3/12 = 3 Dec)", s.dayFirstDates) { on -> set { it.copy(dayFirstDates = on) } }
            }
        }
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked, onChange)
    }
}

@Composable
private fun urlError(raw: String, v1: Boolean): String? =
    if (raw.isNotBlank() && io.github.cst1.remindr.ai.normalizeBaseUrl(raw, v1) == null) "Not a valid http(s) URL" else null

@Composable
private fun Field(label: String, value: String, hint: String, type: KeyboardType = KeyboardType.Text, error: String? = null, onCommit: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(value) { if (!focused && text != value) text = value }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it; onCommit(it) },
        label = { Text(label) },
        placeholder = { Text(hint) },
        singleLine = true,
        isError = error != null,
        supportingText = error?.let { { Text(it) } },
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).onFocusChanged { focused = it.isFocused },
        shape = MaterialTheme.shapes.medium,
        keyboardOptions = KeyboardOptions(keyboardType = if (error != null || label.contains("URL")) KeyboardType.Uri else type, autoCorrectEnabled = false),
    )
}

@Composable
private fun SecretField(label: String, key: String) {
    val c = LocalContext.current.container
    var saved by remember { mutableStateOf(c.secrets.has(key)) }
    var editing by remember { mutableStateOf(!saved) }
    var text by remember { mutableStateOf("") }
    if (saved && !editing) {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Lock, null, tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Saved on this phone", style = MaterialTheme.typography.bodyLarge)
                    c.secrets.fingerprint(key)?.let {
                        Text("Fingerprint $it", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                TextButton(onClick = { editing = true }) { Text("Replace") }
                TextButton(onClick = { c.secrets.put(key, null); saved = false; editing = true }) { Text("Remove") }
            }
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(label) },
            placeholder = { Text("Paste key") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            modifier = Modifier.weight(1f).padding(vertical = 4.dp),
            shape = MaterialTheme.shapes.medium,
        )
        FilledTonalButton(
            onClick = { c.secrets.put(key, text.trim()); saved = c.secrets.has(key); editing = !saved; text = "" },
            enabled = text.isNotBlank(),
            modifier = Modifier.padding(start = 8.dp),
        ) { Text("Save") }
        if (saved) TextButton(onClick = { editing = false; text = "" }) { Text("Cancel") }
    }
}

@Composable
private fun ConnectionTest(test: suspend () -> String) {
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { busy = true; result = null; scope.launch { result = test(); busy = false } }, enabled = !busy) {
            Text(if (busy) "Testing…" else "Test connection")
        }
        result?.let { Text(it, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text,
        modifier = Modifier.padding(top = 10.dp, bottom = 6.dp),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun QuickScheduleDialog(
    initial: io.github.cst1.remindr.domain.QuickSchedule,
    calendars: List<String>,
    onDismiss: () -> Unit,
    onSave: (io.github.cst1.remindr.domain.QuickSchedule) -> Unit,
) {
    var q by remember { mutableStateOf(initial) }
    var minutes by remember { mutableStateOf(initial.minutes.toString()) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.name.isBlank()) "New quick schedule" else "Edit quick schedule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.OutlinedTextField(q.name, { q = q.copy(name = it) }, label = { Text("Name") }, placeholder = { Text("Admin block") }, singleLine = true)
                androidx.compose.material3.OutlinedTextField(
                    minutes, { v -> minutes = v.filter(Char::isDigit).take(3) },
                    label = { Text(if (q.flexible) "At least (minutes)" else "Minutes") }, singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Toggle("Longer if there's room", q.flexible) { on -> q = q.copy(flexible = on, maxMinutes = if (on) q.maxMinutes else null) }
                if (q.flexible) {
                    Label("Up to")
                    val caps = listOf(null, 60, 120, 180)
                    ChoiceRow(caps.map { it?.let { m -> "${m / 60} h" } ?: "Any" }, caps.indexOf(q.maxMinutes).coerceAtLeast(0), { q = q.copy(maxMinutes = caps[it]) })
                }
                Label("Energy")
                val energies = listOf(null) + io.github.cst1.remindr.domain.Energy.entries
                ChoiceRow(energies.map { it?.emoji ?: "Any" }, energies.indexOf(q.energy), { q = q.copy(energy = energies[it]) })
                if (calendars.isNotEmpty()) {
                    Label("Calendar")
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        androidx.compose.material3.FilterChip(selected = q.calendar == null, onClick = { q = q.copy(calendar = null) }, label = { Text("Hermes picks") })
                        calendars.forEach { name ->
                            androidx.compose.material3.FilterChip(selected = q.calendar == name, onClick = { q = q.copy(calendar = name) }, label = { Text(name) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                enabled = q.name.isNotBlank() && (minutes.toIntOrNull() ?: 0) >= 5,
                onClick = { onSave(q.copy(name = q.name.trim(), minutes = minutes.toInt())) },
            ) { Text("Save") }
        },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun RoutineDialog(
    initial: io.github.cst1.remindr.domain.Routine,
    onDismiss: () -> Unit,
    onSave: (io.github.cst1.remindr.domain.Routine) -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var afterWake by remember { mutableStateOf(initial.afterWake) }
    val steps = remember { androidx.compose.runtime.mutableStateListOf(*initial.steps.map { it.title to it.minutes.toString() }.toTypedArray()) }
    val valid = name.isNotBlank() && steps.any { it.first.isNotBlank() && (it.second.toIntOrNull() ?: 0) > 0 }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.name.isBlank()) "New routine" else "Edit routine") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Offer it after the alarm", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(afterWake, { afterWake = it })
                }
                steps.forEachIndexed { i, (title, minutes) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(title, { steps[i] = it to minutes }, label = { Text("Step ${i + 1}") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(
                            minutes, { v -> steps[i] = title to v.filter(Char::isDigit).take(3) },
                            label = { Text("min") }, singleLine = true, modifier = Modifier.width(72.dp),
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                        )
                        IconButton(onClick = { if (i > 0) steps.add(i - 1, steps.removeAt(i)) }, enabled = i > 0) {
                            Icon(androidx.compose.material.icons.Icons.Rounded.KeyboardArrowUp, "Move up")
                        }
                        IconButton(onClick = { steps.removeAt(i) }, enabled = steps.size > 1) {
                            Icon(androidx.compose.material.icons.Icons.Rounded.Close, "Remove step")
                        }
                    }
                }
                TextButton(onClick = { steps.add("" to "5") }) { Text("Add a step") }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(
                    io.github.cst1.remindr.domain.Routine(
                        name.trim(),
                        steps.mapNotNull { (t, m) -> m.toIntOrNull()?.takeIf { t.isNotBlank() && it > 0 }?.let { io.github.cst1.remindr.domain.RoutineStep(t.trim(), it.coerceAtMost(240)) } },
                        afterWake,
                    ),
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
