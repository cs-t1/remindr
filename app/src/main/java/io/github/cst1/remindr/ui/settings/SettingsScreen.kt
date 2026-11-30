package io.github.cst1.remindr.ui.settings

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
import io.github.cst1.remindr.ui.common.Tile
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val s by c.settings.settings.collectAsStateWithLifecycle(AppSettings())
    var calendars by remember { mutableStateOf<List<CalendarInfo>>(emptyList()) }
    LaunchedEffect(Unit) { calendars = c.calendar.calendars() }
    fun set(f: (AppSettings) -> AppSettings) = scope.launch { c.settings.update(f); c.rescheduleAll() }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Settings", fontWeight = FontWeight.Medium) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Tile {
                Text("Assistant", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Picker("Provider", s.aiProvider.label, AiProvider.entries.map { it.label }) { i -> set { it.copy(aiProvider = AiProvider.entries[i], aiModel = "") } }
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
                Text("Calendars", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                val writable = calendars.filter { it.writable }
                if (writable.isNotEmpty()) {
                    val current = writable.firstOrNull { it.id == s.defaultCalendarId } ?: writable.first()
                    Picker("New events go to", "${current.name} · ${current.account}", writable.map { "${it.name} · ${it.account}" }) { i ->
                        set { it.copy(defaultCalendarId = writable[i].id) }
                    }
                }
                calendars.forEach { cal ->
                    Toggle(cal.name, cal.id !in s.hiddenCalendars) { on ->
                        set { it.copy(hiddenCalendars = if (on) it.hiddenCalendars - cal.id else it.hiddenCalendars + cal.id) }
                    }
                }
                if (calendars.isEmpty()) Text("No calendars yet. Grant calendar access, and add Google or CalDAV (DAVx⁵) accounts in Android settings.", style = MaterialTheme.typography.bodySmall)
            }
            Tile {
                Text("Commute", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Field("Home", s.commute.home, "12 rue Example, Paris") { v -> set { it.copy(commute = it.commute.copy(home = v)) } }
                Field("Work", s.commute.work, "Office address") { v -> set { it.copy(commute = it.commute.copy(work = v)) } }
                Field("Usual commute (min)", s.commute.defaultMinutes.toString(), "30", KeyboardType.Number) { v ->
                    v.toIntOrNull()?.let { m -> set { it.copy(commute = it.commute.copy(defaultMinutes = m)) } }
                }
                Picker("Mode", s.commute.mode, listOf("transit", "walking", "cycling", "driving")) { i ->
                    set { it.copy(commute = it.commute.copy(mode = listOf("transit", "walking", "cycling", "driving")[i])) }
                }
            }
            Tile {
                Text("Notifications", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Toggle("Transition nudges", s.transitionNudges) { on -> set { it.copy(transitionNudges = on) } }
                if (s.transitionNudges) {
                    Picker("Nudge me", "${s.transitionLeadMinutes} min before", listOf(5, 10, 15, 20).map { "$it min before" }) { i ->
                        set { it.copy(transitionLeadMinutes = listOf(5, 10, 15, 20)[i]) }
                    }
                }
                Toggle("Next-up Live Update", s.nextUpLiveUpdates) { on -> set { it.copy(nextUpLiveUpdates = on) } }
                Toggle("Energy check-in nudges (10, 14, 18 h)", s.checkInNudges) { on -> set { it.copy(checkInNudges = on) } }
            }
            Tile {
                Text("Parsing", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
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
private fun Picker(label: String, value: String, options: List<String>, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(vertical = 4.dp)) {
        Surface(
            onClick = { open = true },
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, style = MaterialTheme.typography.bodyLarge)
                }
                Icon(Icons.Rounded.ExpandMore, null)
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, o -> DropdownMenuItem(text = { Text(o) }, onClick = { onPick(i); open = false }) }
        }
    }
}
