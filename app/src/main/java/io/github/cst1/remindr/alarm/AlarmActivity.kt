package io.github.cst1.remindr.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import io.github.cst1.remindr.container
import io.github.cst1.remindr.ui.common.Blob
import io.github.cst1.remindr.ui.common.shape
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
                val dark = isSystemInDarkTheme()
                val sky = if (dark) listOf(Color(0xFF1B1447), Color(0xFF4A2468), Color(0xFF8A3A52)) else listOf(Color(0xFFBFD9FF), Color(0xFFFFD9C2), Color(0xFFFFE594))
                val ink = if (dark) Color.White else Color(0xFF2A1B4A)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(sky))) {
                    Box(
                        Modifier.align(Alignment.TopCenter).offset(y = 40.dp).size(360.dp).clip(Blob.SUNNY.shape())
                            .background(Color.White.copy(alpha = if (dark) 0.06f else 0.32f)),
                    )
                    CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides ink) {
                        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Spacer(Modifier.weight(0.5f))
                            Text(
                                LocalTime.now().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
                                style = MaterialTheme.typography.displayLarge,
                                fontSize = 72.sp,
                                lineHeight = 78.sp,
                                maxLines = 1,
                            )
                            Text(if (up) greeting() else title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(24.dp))
                            if (head != null) {
                                Surface(
                                    shape = MaterialTheme.shapes.extraLarge,
                                    color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = if (dark) 0.82f else 0.9f),
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(Modifier.padding(20.dp)) {
                                        Text(head, style = MaterialTheme.typography.titleLarge)
                                        lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 5.dp)) }
                                        val source = if (digest != null) "From Hermes" else if (asking) "Asking Hermes for your morning brief…" else null
                                        source?.let {
                                            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            if (up) {
                                val settings by container.settings.settings.collectAsState(initial = null)
                                val routine = settings?.routines?.firstOrNull { it.afterWake }
                                if (routine != null) {
                                    Button(onClick = { startRoutine(routine) }, modifier = Modifier.fillMaxWidth().height(76.dp)) {
                                        Text("Start ${routine.name.lowercase()} routine", style = MaterialTheme.typography.titleLarge)
                                    }
                                    Spacer(Modifier.height(12.dp))
                                    Button(
                                        onClick = { finish() },
                                        modifier = Modifier.fillMaxWidth().height(60.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = if (dark) 0.16f else 0.6f), contentColor = ink),
                                    ) { Text("Done", style = MaterialTheme.typography.titleMedium) }
                                } else {
                                    Button(onClick = { finish() }, modifier = Modifier.fillMaxWidth().height(68.dp)) {
                                        Text("Done", style = MaterialTheme.typography.titleLarge)
                                    }
                                }
                            } else {
                                Button(onClick = { up = true; send(WakeAlarms.ACTION_STOP) }, modifier = Modifier.fillMaxWidth().height(76.dp)) {
                                    Text("I'm up", style = MaterialTheme.typography.headlineSmall)
                                }
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = { send(WakeAlarms.ACTION_SNOOZE); finish() },
                                    modifier = Modifier.fillMaxWidth().height(60.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = if (dark) 0.16f else 0.6f), contentColor = ink),
                                ) {
                                    Text("Snooze ${WakeAlarms.SNOOZE_MINUTES} min", style = MaterialTheme.typography.titleMedium)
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

    private fun startRoutine(routine: io.github.cst1.remindr.domain.Routine) {
        container.routines.start(routine)
        val open = Intent(this, io.github.cst1.remindr.MainActivity::class.java)
            .putExtra(io.github.cst1.remindr.MainActivity.EXTRA_REQUEST, io.github.cst1.remindr.MainActivity.REQUEST_ROUTINE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val keyguard = getSystemService(android.app.KeyguardManager::class.java)
        if (keyguard?.isKeyguardLocked == true) {
            keyguard.requestDismissKeyguard(this, object : android.app.KeyguardManager.KeyguardDismissCallback() {
                override fun onDismissSucceeded() {
                    startActivity(open)
                    finish()
                }
            })
        } else {
            startActivity(open)
            finish()
        }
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
