package io.github.cst1.remindr.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.cst1.remindr.desktop.ConfigStore
import io.github.cst1.remindr.desktop.Store
import kotlinx.coroutines.launch

@Composable
fun SettingsPane(store: Store) {
    val scope = rememberCoroutineScope()
    val c = store.config
    var davUrl by remember { mutableStateOf(c.davUrl) }
    var davUser by remember { mutableStateOf(c.davUser) }
    var davPassword by remember { mutableStateOf(c.davPassword) }
    var davStatus by remember { mutableStateOf<String?>(null) }
    var hermesUrl by remember { mutableStateOf(c.hermesUrl) }
    var hermesKey by remember { mutableStateOf(c.hermesKey) }
    var conversation by remember { mutableStateOf(c.hermesConversation) }
    var hermesStatus by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
        Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Tile {
                Text("Calendars (CalDAV)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text(
                    "The same calendars your phone syncs through DAVx⁵. For Nextcloud, use https://your-cloud/remote.php/dav and an app password from Settings › Security.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Field("Server URL", davUrl, { davUrl = it }, "https://cloud.example.com/remote.php/dav")
                Field("Username", davUser, { davUser = it })
                Field("App password", davPassword, { davPassword = it }, secret = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(enabled = !busy, onClick = {
                        busy = true
                        davStatus = "Connecting…"
                        val next = store.config.copy(davUrl = davUrl.trim(), davUser = davUser.trim(), davPassword = davPassword)
                        scope.launch {
                            davStatus = store.testCalendars(next)
                            if (davStatus?.endsWith("✓") == true) store.save(next)
                            busy = false
                        }
                    }) { Text("Connect") }
                    Spacer(Modifier.width(12.dp))
                    davStatus?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
                if (store.calendars.isNotEmpty()) {
                    Label("Show")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        store.calendars.forEach { cal ->
                            val shown = cal.url !in store.config.hiddenCalendars
                            FilterChip(
                                selected = shown,
                                onClick = {
                                    val hidden = store.config.hiddenCalendars.let { if (shown) it + cal.url else it - cal.url }
                                    store.save(store.config.copy(hiddenCalendars = hidden))
                                },
                                label = { Text(cal.name) },
                                leadingIcon = { Dot(solid(cal.color ?: Store.DEFAULT_COLOR)) },
                            )
                        }
                    }
                    Label("New events go to")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        store.writable.forEach { cal ->
                            FilterChip(
                                selected = cal.url == store.config.defaultCalendar,
                                onClick = { store.save(store.config.copy(defaultCalendar = cal.url)) },
                                label = { Text(cal.name) },
                                leadingIcon = { Dot(solid(cal.color ?: Store.DEFAULT_COLOR)) },
                            )
                        }
                    }
                    Text(
                        "Tag a quick add with a calendar's name, like #work, to put it there instead.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Tile {
                Text("Hermes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text(
                    "Your Hermes API server over NetBird, with the API_SERVER_KEY from eros. Use the same conversation name as the phone to share one planning thread.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Field("URL", hermesUrl, { hermesUrl = it }, "http://eros.netbird.cloud:8642/v1")
                Field("API key", hermesKey, { hermesKey = it }, secret = true)
                Field("Conversation", conversation, { conversation = it })
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(enabled = !busy, onClick = {
                        busy = true
                        hermesStatus = "Testing…"
                        val next = store.config.copy(hermesUrl = hermesUrl.trim(), hermesKey = hermesKey.trim(), hermesConversation = conversation.trim().ifBlank { "remindr-planning" })
                        store.save(next)
                        scope.launch {
                            hermesStatus = store.testHermes(next)
                            busy = false
                        }
                    }) { Text("Save and test") }
                    Spacer(Modifier.width(12.dp))
                    hermesStatus?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            Tile {
                Text("Heads-up before events", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Text(
                    "A notification before each event, from the remindr item in the menu bar. Closing the window keeps it running there.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val leads = listOf(0, 5, 10, 15)
                ChoiceRow(
                    leads.map { if (it == 0) "Off" else "$it min" },
                    leads.indexOf(store.config.leadMinutes).coerceAtLeast(0),
                    { store.save(store.config.copy(leadMinutes = leads[it])) },
                )
            }
            Tile {
                Text("Quick add", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Day before month (3/12 = 3 Dec)", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(store.config.dayFirstDates, { store.save(store.config.copy(dayFirstDates = it)) })
                }
            }
            Text(
                "Settings live in ${ConfigStore.dir}/config.json, readable only by you.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, placeholder: String? = null, secret: Boolean = false) {
    var reveal by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        placeholder = if (placeholder != null) { { Text(placeholder) } } else null,
        singleLine = true,
        visualTransformation = if (secret && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (secret && value.isNotEmpty()) {
            { TextButton(onClick = { reveal = !reveal }) { Text(if (reveal) "Hide" else "Show") } }
        } else {
            null
        },
    )
}
