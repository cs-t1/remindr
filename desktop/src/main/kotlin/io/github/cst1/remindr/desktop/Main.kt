package io.github.cst1.remindr.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import io.github.cst1.remindr.desktop.ui.AgendaPane
import io.github.cst1.remindr.desktop.ui.EventDialog
import io.github.cst1.remindr.desktop.ui.PlanPane
import io.github.cst1.remindr.desktop.ui.RemindrIcons
import io.github.cst1.remindr.desktop.ui.RemindrTheme
import io.github.cst1.remindr.desktop.ui.SettingsPane
import io.github.cst1.remindr.desktop.ui.TodayPane
import io.github.cst1.remindr.desktop.ui.timeFormat
import kotlinx.coroutines.delay
import javax.imageio.ImageIO
import java.time.LocalDateTime
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

enum class Tab(val label: String, val on: ImageVector, val off: ImageVector) {
    TODAY("Today", RemindrIcons.Sun, RemindrIcons.Sun),
    AGENDA("Agenda", Icons.Filled.DateRange, Icons.Outlined.DateRange),
    PLAN("Plan", RemindrIcons.Sparkle, RemindrIcons.Sparkle),
    SETTINGS("Settings", Icons.Filled.Settings, Icons.Outlined.Settings),
}

fun main() = application {
    val scope = rememberCoroutineScope()
    val store = remember { Store(scope) }
    var visible by remember { mutableStateOf(true) }
    val tray = rememberTrayState()
    val traySupported = remember { isTraySupported }
    val state = rememberWindowState(size = DpSize(1180.dp, 800.dp))
    var tab by remember { mutableStateOf(System.getProperty("remindr.tab")?.let { t -> Tab.entries.firstOrNull { it.name.equals(t, true) } } ?: Tab.TODAY) }
    val quickAdd = remember { FocusRequester() }
    var refresh by remember { mutableIntStateOf(0) }
    val icon = remember {
        Thread.currentThread().contextClassLoader.getResourceAsStream("remindr.png")?.use { BitmapPainter(ImageIO.read(it).toComposeImageBitmap()) }
    }
    LaunchedEffect(Unit) {
        runCatching {
            val desktop = java.awt.Desktop.getDesktop()
            if (desktop.isSupported(java.awt.Desktop.Action.APP_EVENT_REOPENED)) {
                desktop.addAppEventListener(java.awt.desktop.AppReopenedListener { visible = true })
            }
        }
    }
    LaunchedEffect(store.config.davReady) {
        while (store.config.davReady) {
            store.refresh()
            delay(5.minutes)
        }
    }
    LaunchedEffect(refresh) { if (refresh > 0) store.refresh() }
    LaunchedEffect(Unit) {
        val told = mutableSetOf<String>()
        while (true) {
            val now = LocalDateTime.now()
            HeadsUp.due(store.visible, now, store.config.leadMinutes, told)?.let { e ->
                told += e.key
                tray.sendNotification(HeadsUp.notification(e, store.visible, now))
            }
            delay(20.seconds)
        }
    }
    if (traySupported && icon != null) {
        Tray(
            icon = icon,
            state = tray,
            tooltip = HeadsUp.next(store.visible, LocalDateTime.now())?.let { "Next: ${it.title} at ${it.start.format(timeFormat)}" } ?: "remindr",
            menu = {
                Item("Open remindr", onClick = { visible = true })
                Item("Sync now", onClick = { store.refresh() })
                Separator()
                Item("Quit remindr", onClick = ::exitApplication)
            },
        )
    }
    Window(
        visible = visible,
        onCloseRequest = { if (traySupported) visible = false else exitApplication() },
        title = "remindr",
        icon = icon,
        state = state,
        onPreviewKeyEvent = { e ->
            if (!(e.isMetaPressed || e.isCtrlPressed) || e.type != KeyEventType.KeyDown) return@Window false
            when (e.key) {
                Key.One -> tab = Tab.TODAY
                Key.Two -> tab = Tab.AGENDA
                Key.Three -> tab = Tab.PLAN
                Key.Comma -> tab = Tab.SETTINGS
                Key.R -> refresh++
                Key.N -> {
                    tab = Tab.TODAY
                    runCatching { quickAdd.requestFocus() }
                }
                else -> return@Window false
            }
            true
        },
    ) {
        App(store, tab, { tab = it }, quickAdd)
    }
}

@Composable
fun App(store: Store, tab: Tab, onTab: (Tab) -> Unit, quickAdd: FocusRequester) {
    val snackbar = remember { SnackbarHostState() }
    var open by remember { mutableStateOf<DEvent?>(null) }
    LaunchedEffect(Unit) { if (!store.config.davReady) onTab(Tab.SETTINGS) }
    LaunchedEffect(store.toast) {
        store.toast?.let {
            snackbar.showSnackbar(it)
            store.toast = null
        }
    }
    RemindrTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Row {
                NavigationRail(
                    Modifier.fillMaxHeight(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    header = { Spacer(Modifier.height(12.dp)) },
                ) {
                    Tab.entries.forEach { t ->
                        NavigationRailItem(
                            selected = t == tab,
                            onClick = { onTab(t) },
                            icon = { Icon(if (t == tab) t.on else t.off, contentDescription = t.label) },
                            label = { Text(t.label) },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    SyncState(store)
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when (tab) {
                        Tab.TODAY -> TodayPane(store, quickAdd) { open = it }
                        Tab.AGENDA -> AgendaPane(store) { open = it }
                        Tab.PLAN -> PlanPane(store)
                        Tab.SETTINGS -> SettingsPane(store)
                    }
                    SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 90.dp))
                }
            }
        }
        open?.let { e -> EventDialog(e, store) { open = null } }
    }
}

@Composable
private fun SyncState(store: Store) {
    Column(Modifier.padding(bottom = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (store.loading) {
            CircularProgressIndicator(Modifier.size(20.dp).padding(2.dp), strokeWidth = 2.dp)
        } else {
            IconButton(onClick = { store.refresh() }, enabled = store.config.davReady) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Refresh")
            }
        }
        val label = when {
            store.error != null -> "Sync failed"
            else -> store.lastSync?.format(timeFormat) ?: ""
        }
        Text(label, style = MaterialTheme.typography.labelSmall, color = if (store.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
