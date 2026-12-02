package io.github.cst1.remindr.ui.routine

import android.speech.tts.TextToSpeech
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.cst1.remindr.container
import io.github.cst1.remindr.domain.RoutineRun
import io.github.cst1.remindr.ui.common.Blob
import io.github.cst1.remindr.ui.common.PillTint
import io.github.cst1.remindr.ui.common.container
import io.github.cst1.remindr.ui.common.content
import io.github.cst1.remindr.ui.common.shape
import io.github.cst1.remindr.ui.common.timeFormat
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

val LocalOpenRoutine = androidx.compose.runtime.compositionLocalOf<() -> Unit> { {} }

@Composable
fun RoutineScreen(onMinimize: () -> Unit) {
    val context = LocalContext.current
    val c = context.container
    val run by c.routines.run.collectAsStateWithLifecycle()
    val finished by c.routines.finished.collectAsStateWithLifecycle()
    val settings by c.settings.settings.collectAsStateWithLifecycle(initialValue = null)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    var ready by remember { mutableStateOf(false) }
    val tts = remember {
        TextToSpeech(context) { status -> ready = status == TextToSpeech.SUCCESS }
    }
    DisposableEffect(Unit) { onDispose { tts.shutdown() } }
    fun say(text: String) {
        if (ready && settings?.speakSteps != false) {
            tts.language = Locale.getDefault()
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "routine")
        }
    }
    BackHandler(onBack = onMinimize)

    val tint = PillTint.MINT
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val r = run
        val f = finished
        when {
            r != null -> Player(r, now, tint, onMinimize, ::say)
            f != null -> {
                LaunchedEffect(f) { say("${f.routine.name} done. Nice.") }
                Done(f, tint) {
                    c.routines.dismissFinished()
                    onMinimize()
                }
            }
            else -> LaunchedEffect(Unit) { onMinimize() }
        }
    }
}

@Composable
private fun Player(r: RoutineRun, now: Long, tint: PillTint, onMinimize: () -> Unit, say: (String) -> Unit) {
    val c = LocalContext.current.container
    val i = r.current ?: return
    val step = r.routine.steps[i]
    val end = r.stepEnd()!!
    val left = end - now
    val over = left < 0
    val spokenOver = remember(i, r.stepStartedAt, r.extraMs) { mutableStateOf(false) }
    LaunchedEffect(i, r.stepStartedAt) { say("${step.title}. ${step.minutes} minute${if (step.minutes == 1) "" else "s"}.") }
    LaunchedEffect(over) {
        if (over && !spokenOver.value) {
            spokenOver.value = true
            val next = r.routine.steps.indices.firstOrNull { it > i && it !in r.done && it !in r.skipped }
            say(next?.let { "Time's up. Next: ${r.routine.steps[it].title}." } ?: "Time's up. That's the last one.")
        }
    }
    val finishAt = Instant.ofEpochMilli(r.finishAt(now)).atZone(ZoneId.systemDefault()).toLocalTime()
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onMinimize) { Icon(Icons.Rounded.KeyboardArrowDown, "Minimize") }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(r.routine.name, style = MaterialTheme.typography.titleLarge)
                Text("Done around ${finishAt.format(timeFormat)}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { c.routines.stop() }) { Text("End") }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 4.dp), contentAlignment = Alignment.Center) {
                    val ring = minOf(200.dp, maxWidth * 0.5f)
                    val total = (end - r.stepStartedAt).coerceAtLeast(1)
                    val progress = ((now - r.stepStartedAt).toFloat() / total).coerceIn(0f, 1f)
                    val ink = if (over) PillTint.PEACH.content() else tint.content()
                    Box(Modifier.size(ring).clip(Blob.SCALLOP.shape()).background(if (over) PillTint.PEACH.container() else tint.container()))
                    CircularWavyProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.size(ring * 0.86f),
                        color = ink,
                        trackColor = ink.copy(alpha = 0.18f),
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val secs = kotlin.math.abs(left) / 1000
                        Text(
                            (if (over) "+" else "") + "%d:%02d".format(secs / 60, secs % 60),
                            style = MaterialTheme.typography.displaySmall,
                            fontSize = 44.sp,
                            color = ink,
                        )
                        Text("step ${i + 1} of ${r.routine.steps.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item {
                AnimatedContent(step.title, label = "step") { title ->
                    Text(
                        title,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp),
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            itemsIndexed(r.routine.steps) { j, s ->
                val done = j in r.done
                val skipped = j in r.skipped
                val current = j == i
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (current) tint.container() else MaterialTheme.colorScheme.surfaceContainerLowest,
                    contentColor = if (current) tint.content() else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable { c.routines.toggle(j) },
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(if (done) tint.content() else MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                done -> Icon(Icons.Rounded.Check, null, Modifier.size(18.dp), tint = tint.container())
                                skipped -> Icon(Icons.Rounded.Close, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            s.title,
                            modifier = Modifier.weight(1f),
                            style = if (current) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                            textDecoration = if (done || skipped) TextDecoration.LineThrough else null,
                            color = if (done || skipped) MaterialTheme.colorScheme.onSurfaceVariant else androidx.compose.ui.graphics.Color.Unspecified,
                        )
                        Text("${s.minutes} min", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { c.routines.skip() }, modifier = Modifier.height(60.dp)) {
                Icon(Icons.Rounded.SkipNext, "Skip")
            }
            Button(onClick = { c.routines.tick() }, modifier = Modifier.weight(1f).height(64.dp)) {
                Icon(Icons.Rounded.Check, null)
                Spacer(Modifier.width(8.dp))
                Text("Done", style = MaterialTheme.typography.titleLarge)
            }
            FilledTonalButton(onClick = { c.routines.extend(2) }, modifier = Modifier.height(60.dp)) { Text("+2") }
        }
    }
}

@Composable
private fun Done(f: io.github.cst1.remindr.notify.RoutineController.Finished, tint: PillTint, onClose: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(180.dp).clip(Blob.SUNNY.shape()).background(tint.content()), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Check, null, Modifier.size(84.dp), tint = tint.container())
        }
        Text("${f.routine.name} done", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 24.dp))
        Text(
            buildString {
                append("${f.minutes} min (planned ${f.routine.minutes})")
                append(" · ${f.done} done")
                if (f.skipped > 0) append(", ${f.skipped} skipped")
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        Spacer(Modifier.weight(1f))
        Button(onClick = onClose, modifier = Modifier.fillMaxWidth().height(64.dp)) { Text("Close", style = MaterialTheme.typography.titleLarge) }
    }
}
