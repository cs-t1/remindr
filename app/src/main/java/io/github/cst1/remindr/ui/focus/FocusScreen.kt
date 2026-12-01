package io.github.cst1.remindr.ui.focus

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cst1.remindr.container
import io.github.cst1.remindr.domain.Activity
import io.github.cst1.remindr.domain.Transition
import io.github.cst1.remindr.domain.TransitionPlanner
import io.github.cst1.remindr.ui.common.LocalDense
import io.github.cst1.remindr.ui.common.timeFormat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

val LocalOpenFocus = compositionLocalOf<() -> Unit> { {} }

@Composable
fun FocusScreen(onMinimize: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    val session by c.db.focus().activeFlow().collectAsStateWithLifecycle(null)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var next by remember { mutableStateOf<Transition?>(null) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                delay(1000)
            }
        }
    }
    LaunchedEffect(session?.id) {
        val zone = ZoneId.systemDefault()
        val nowLocal = LocalDateTime.now()
        val settings = c.settings.current()
        val events = c.calendar.instances(Instant.now(), Instant.now().plusSeconds(12 * 3600)).filter { !it.allDay }
        val acts = events.map { Activity("e${it.eventId}", it.title, it.begin.atZone(zone).toLocalDateTime(), it.end.atZone(zone).toLocalDateTime(), it.location) }
        next = TransitionPlanner.next(acts, nowLocal, settings.transitionLeadMinutes, settings.commute)
    }

    val s = session
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth()) {
                IconButton(onClick = onMinimize) { Icon(Icons.Rounded.KeyboardArrowDown, "Minimize") }
            }
            if (s == null) {
                Spacer(Modifier.weight(1f))
                Text("No focus session running", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                return@Column
            }
            val total = s.plannedMinutes * 60_000L
            val elapsed = (now - s.startedAt).coerceAtLeast(0)
            val left = total - elapsed
            val over = left < 0
            Spacer(Modifier.weight(0.3f))
            Text(s.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            val ring = if (LocalDense.current.dense) 160.dp else 240.dp
            Box(contentAlignment = Alignment.Center) {
                CircularWavyProgressIndicator(
                    progress = { (elapsed.toFloat() / total).coerceIn(0f, 1f) },
                    modifier = Modifier.size(ring),
                    color = if (over) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                )
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(clock(kotlin.math.abs(left)), fontSize = if (LocalDense.current.dense) 34.sp else 48.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (over) "over" else "left", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(24.dp))
            next?.let { t ->
                Text(
                    buildString {
                        append("Next: ${t.to.title} at ${t.to.start.format(timeFormat)}")
                        t.leaveBy?.let { append(" · leave by ${it.format(timeFormat)}") }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { scope.launch { c.focus.finish(false); onMinimize() } }) { Text("Stop") }
                FilledTonalButton(onClick = { scope.launch { c.focus.extend(10) } }) { Text("+10 min") }
                Button(onClick = { scope.launch { c.focus.finish(true); onMinimize() } }) { Text("Done") }
            }
        }
    }
}

private fun clock(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}
