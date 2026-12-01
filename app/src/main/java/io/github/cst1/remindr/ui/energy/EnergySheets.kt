package io.github.cst1.remindr.ui.energy

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import io.github.cst1.remindr.container
import io.github.cst1.remindr.data.db.CheckInEntity
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.EnergyCurve
import io.github.cst1.remindr.domain.Sleep
import io.github.cst1.remindr.ui.common.EnergyPicker
import io.github.cst1.remindr.ui.common.timeFormat
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@Composable
fun EnergySheet(onDismiss: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf<Energy?>(null) }
    var learned by remember { mutableStateOf(EnergyCurve.DEFAULT) }
    val defaults = remember { mutableStateListOf<Double>().apply { addAll(EnergyCurve.DEFAULT.hourly) } }
    var logged by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val (e, curve, _) = c.energyNow()
        current = e
        learned = curve
        defaults.clear()
        defaults.addAll(c.settings.current().energyDefaults.hourly)
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("How's your energy right now?", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            EnergyPicker(if (logged) current else null, { e ->
                e ?: return@EnergyPicker
                current = e
                logged = true
                scope.launch {
                    c.db.checkIns().insert(CheckInEntity(at = System.currentTimeMillis(), energy = e.value))
                    c.refreshWidgets()
                    learned = c.energyNow().second
                }
            }, Modifier.fillMaxWidth(), allowNone = false)
            Text("Took something?", style = MaterialTheme.typography.titleMedium)
            var lastLogged by remember { mutableStateOf<String?>(null) }
            io.github.cst1.remindr.ui.common.IntakeButtons(emptyMap(), { kind ->
                scope.launch {
                    lastLogged = c.actions.logIntake(kind)
                    learned = c.energyNow().second
                }
            })
            lastLogged?.let { Text("Logged: $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            Text("Your energy curve", style = MaterialTheme.typography.titleMedium)
            Text(
                "The solid line is learned from your check-ins. Drag the dots to set your usual day.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CurveEditor(learned.hourly, defaults) { h, v -> defaults[h] = v }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    scope.launch {
                        c.settings.update { it.copy(energyDefaults = EnergyCurve(defaults.toList())) }
                        learned = c.energyNow().second
                    }
                }) { Text("Save curve") }
                TextButton(onClick = { defaults.clear(); defaults.addAll(EnergyCurve.DEFAULT.hourly) }) { Text("Reset") }
            }
        }
    }
}

@Composable
private fun CurveEditor(learned: List<Double>, defaults: List<Double>, onSet: (Int, Double) -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val nowHour = LocalDateTime.now().hour
    fun update(x: Float, y: Float, w: Float, h: Float) {
        val hour = ((x / w) * 23f).toInt().coerceIn(0, 23)
        val v = (3.0 - (y / h) * 2.0).coerceIn(1.0, 3.0)
        onSet(hour, Math.round(v * 4) / 4.0)
    }
    Canvas(
        Modifier.fillMaxWidth().height(180.dp)
            .pointerInput(Unit) { detectTapGestures { update(it.x, it.y, size.width.toFloat(), size.height.toFloat()) } }
            .pointerInput(Unit) { detectDragGestures { change, _ -> update(change.position.x, change.position.y, size.width.toFloat(), size.height.toFloat()) } },
    ) {
        val w = size.width
        val h = size.height
        fun px(hour: Int) = w * hour / 23f
        fun py(v: Double) = (h * (3.0 - v) / 2.0).toFloat()
        listOf(1.0, 2.0, 3.0).forEach { drawLine(grid, Offset(0f, py(it)), Offset(w, py(it)), strokeWidth = 1.dp.toPx()) }
        drawLine(secondary, Offset(px(nowHour), 0f), Offset(px(nowHour), h), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        val path = Path()
        learned.forEachIndexed { i, v -> if (i == 0) path.moveTo(px(i), py(v)) else path.lineTo(px(i), py(v)) }
        drawPath(path, primary, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
        defaults.forEachIndexed { i, v -> drawCircle(primary.copy(alpha = 0.45f), radius = 4.dp.toPx(), center = Offset(px(i), py(v))) }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf("0h", "6h", "12h", "18h", "23h").forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
fun SleepSheet(onDismiss: () -> Unit) {
    val c = LocalContext.current.container
    val scope = rememberCoroutineScope()
    var nights by remember { mutableStateOf<List<Sleep>>(emptyList()) }
    var message by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(0) }
    var bed by remember { mutableStateOf(23 to 30) }
    val zone = ZoneId.systemDefault()
    suspend fun reload() { nights = c.sleep.recent(7) }
    LaunchedEffect(Unit) { reload() }
    val hcLauncher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        scope.launch {
            if (granted.containsAll(c.sleep.permissions)) {
                c.settings.update { it.copy(healthConnectSleep = true) }
                message = "Imported ${c.sleep.importFromHealthConnect()} nights from Health Connect"
                reload()
            } else {
                message = "Health Connect access wasn't granted"
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Sleep", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (nights.isEmpty()) Text("No nights logged yet.", style = MaterialTheme.typography.bodyMedium)
            nights.forEach { n ->
                Row(Modifier.fillMaxWidth()) {
                    Text(n.end.toLocalDate().let { if (it == LocalDate.now()) "Last night" else it.dayOfWeek.name.lowercase().replaceFirstChar(Char::uppercase) }, Modifier.weight(1f))
                    Text("${n.start.format(timeFormat)} → ${n.end.format(timeFormat)} · ${"%.1f".format(n.hours)} h", style = MaterialTheme.typography.bodyMedium)
                }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (c.sleep.available()) {
                    FilledTonalButton(onClick = { hcLauncher.launch(c.sleep.permissions) }) { Text("Health Connect") }
                }
                OutlinedButton(onClick = { picking = 1 }) { Text("Log last night") }
            }
        }
    }

    if (picking > 0) {
        val tp = rememberTimePickerState(initialHour = if (picking == 1) 23 else 7, initialMinute = if (picking == 1) 30 else 30)
        AlertDialog(
            onDismissRequest = { picking = 0 },
            title = { Text(if (picking == 1) "When did you fall asleep?" else "When did you wake up?") },
            text = { TimePicker(tp) },
            confirmButton = {
                TextButton(onClick = {
                    if (picking == 1) {
                        bed = tp.hour to tp.minute
                        picking = 2
                    } else {
                        val today = LocalDate.now()
                        val wake = today.atTime(tp.hour, tp.minute)
                        var start = today.atTime(bed.first, bed.second)
                        if (!start.isBefore(wake)) start = start.minusDays(1)
                        scope.launch {
                            c.sleep.logManual(start.atZone(zone).toInstant(), wake.atZone(zone).toInstant())
                            reload()
                        }
                        picking = 0
                    }
                }) { Text(if (picking == 1) "Next" else "Save") }
            },
            dismissButton = { TextButton(onClick = { picking = 0 }) { Text("Cancel") } },
        )
    }
}
