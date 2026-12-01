package io.github.cst1.remindr.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import io.github.cst1.remindr.container
import io.github.cst1.remindr.ui.theme.RemindrTheme
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class AlarmActivity : ComponentActivity() {
    private var up by mutableStateOf(false)

    private val finisher = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!up) finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        ContextCompat.registerReceiver(this, finisher, IntentFilter(ACTION_FINISH), ContextCompat.RECEIVER_NOT_EXPORTED)
        val title = intent.getStringExtra(WakeAlarms.EXTRA_TITLE) ?: "Wake up"
        setContent {
            RemindrTheme {
                var brief by remember { mutableStateOf<Pair<String, String>?>(null) }
                LaunchedEffect(Unit) { brief = runCatching { container.morningBrief() }.getOrNull() }
                val stored by container.wake.digest.collectAsState()
                val asking by container.wake.asking.collectAsState()
                val digest = stored?.takeIf { it.fresh() }?.digest
                val head = digest?.head ?: brief?.first
                val lines = digest?.lines ?: brief?.second?.lines().orEmpty().filter { it != "Tap to plan your day" }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer) {
                    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Spacer(Modifier.weight(0.6f))
                        Text(LocalTime.now().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)), fontSize = 72.sp, fontWeight = FontWeight.Medium)
                        Text(if (up) greeting() else title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                        Spacer(Modifier.height(28.dp))
                        if (head != null) {
                            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(18.dp)) {
                                    Text(head, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                                    lines.forEach {
                                        Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                                    }
                                    val source = if (digest != null) "From Hermes" else if (asking) "Asking Hermes for your morning brief…" else null
                                    source?.let {
                                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 10.dp))
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            if (up) {
                                Button(onClick = { finish() }, modifier = Modifier.height(64.dp)) {
                                    Text("Done", style = MaterialTheme.typography.titleMedium)
                                }
                            } else {
                                FilledTonalButton(onClick = { send(WakeAlarms.ACTION_SNOOZE); finish() }, modifier = Modifier.height(64.dp)) {
                                    Text("Snooze ${WakeAlarms.SNOOZE_MINUTES} min", style = MaterialTheme.typography.titleMedium)
                                }
                                Button(onClick = { up = true; send(WakeAlarms.ACTION_STOP) }, modifier = Modifier.height(64.dp)) {
                                    Text("I'm up", style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun greeting(): String = when (LocalTime.now().hour) {
        in 3..11 -> "Good morning"
        in 12..17 -> "Good afternoon"
        else -> "Good evening"
    }

    private fun send(action: String) {
        startService(Intent(this, AlarmRingService::class.java).setAction(action))
    }

    override fun onDestroy() {
        unregisterReceiver(finisher)
        super.onDestroy()
    }

    companion object {
        const val ACTION_FINISH = "remindr.WAKE_FINISH"
    }
}
