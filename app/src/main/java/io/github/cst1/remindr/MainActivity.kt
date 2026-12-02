package io.github.cst1.remindr

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffoldDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.window.core.layout.WindowSizeClass
import io.github.cst1.remindr.ui.agenda.AgendaScreen
import io.github.cst1.remindr.ui.common.Density
import io.github.cst1.remindr.ui.common.LocalDense
import io.github.cst1.remindr.ui.insights.InsightsScreen
import io.github.cst1.remindr.ui.notes.NotesScreen
import io.github.cst1.remindr.ui.plan.PlanScreen
import io.github.cst1.remindr.ui.settings.SettingsScreen
import io.github.cst1.remindr.ui.theme.RemindrTheme
import io.github.cst1.remindr.ui.today.TodayScreen

class MainActivity : ComponentActivity() {
    private var shared by mutableStateOf<String?>(null)
    private var startTab by mutableStateOf<String?>(null)
    private var request by mutableStateOf<Pair<String, Long>?>(null)
    private var quick by mutableStateOf<Pair<String, Long>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handle(intent)
        setContent {
            RemindrTheme {
                Root(shared, startTab, request, quick)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        io.github.cst1.remindr.alarm.AlarmRingService.ringing?.let {
            startActivity(Intent(this, io.github.cst1.remindr.alarm.AlarmActivity::class.java).putExtra(io.github.cst1.remindr.alarm.WakeAlarms.EXTRA_TITLE, it))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        if (intent.action == Intent.ACTION_SEND) shared = intent.getStringExtra(Intent.EXTRA_TEXT)
        intent.getStringExtra(EXTRA_TAB)?.let { startTab = it }
        intent.getStringExtra(EXTRA_QUICK_SCHEDULE)?.let {
            startTab = Tab.Plan.route
            quick = it to System.nanoTime()
            intent.removeExtra(EXTRA_QUICK_SCHEDULE)
        }
        val req = intent.getStringExtra(EXTRA_REQUEST) ?: if (intent.getBooleanExtra(EXTRA_QUICK_ADD, false)) REQUEST_QUICK_ADD else null
        if (req != null) {
            startTab = Tab.Today.route
            request = req to System.nanoTime()
            intent.removeExtra(EXTRA_REQUEST)
            intent.removeExtra(EXTRA_QUICK_ADD)
        }
    }

    companion object {
        const val EXTRA_QUICK_ADD = "quick_add"
        const val EXTRA_TAB = "tab"
        const val EXTRA_REQUEST = "request"
        const val EXTRA_QUICK_SCHEDULE = "quick_schedule"
        const val REQUEST_QUICK_ADD = "quick_add"
        const val REQUEST_VOICE = "voice"
        const val REQUEST_ENERGY = "energy"
        const val REQUEST_FOCUS = "focus"
        const val REQUEST_AMNESTY = "amnesty"
        const val REQUEST_ALARM = "alarm"
        const val REQUEST_ROUTINE = "routine"
    }
}

enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    Today("today", "Today", Icons.Rounded.WbSunny),
    Agenda("agenda", "Agenda", Icons.Rounded.CalendarMonth),
    Plan("plan", "Plan", Icons.Rounded.AutoAwesome),
    Tasks("tasks", "Tasks", Icons.Rounded.TaskAlt),
    Insights("insights", "Insights", Icons.Rounded.Insights),
}

@Composable
private fun Root(shared: String?, startTab: String?, request: Pair<String, Long>?, quick: Pair<String, Long>?) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        io.github.cst1.remindr.notify.CalendarWatch.ensure(context)
    }
    LaunchedEffect(Unit) {
        permissions.launch(
            buildList {
                add(Manifest.permission.READ_CALENDAR)
                add(Manifest.permission.WRITE_CALENDAR)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }.toTypedArray(),
        )
    }
    LaunchedEffect(Unit) { context.container.rescheduleAll() }

    val adaptive = currentWindowAdaptiveInfo()
    val dense = !adaptive.windowSizeClass.isHeightAtLeastBreakpoint(WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND)
    val nav = rememberNavController()
    var tab by rememberSaveable { mutableStateOf(Tab.Today.route) }
    var settings by rememberSaveable { mutableStateOf(false) }
    var focusOpen by rememberSaveable { mutableStateOf(false) }
    var notesOpen by rememberSaveable { mutableStateOf(false) }
    var routineOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(request) {
        if (request?.first == MainActivity.REQUEST_FOCUS) focusOpen = true
        if (request?.first == MainActivity.REQUEST_ROUTINE) routineOpen = true
    }
    fun go(route: String) {
        tab = route
        if (route == Tab.Today.route) {
            nav.popBackStack(Tab.Today.route, inclusive = false, saveState = true)
        } else {
            nav.navigate(route) {
                popUpTo(Tab.Today.route) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    LaunchedEffect(startTab, quick, request) {
        if (startTab != null && request?.first != MainActivity.REQUEST_FOCUS && request?.first != MainActivity.REQUEST_ROUTINE) {
            settings = false
            notesOpen = false
        }
        startTab?.let(::go)
    }

    val type = if (dense) NavigationSuiteType.ShortNavigationBarCompact
    else NavigationSuiteScaffoldDefaults.navigationSuiteType(adaptive)

    CompositionLocalProvider(
        LocalDense provides Density(dense),
        io.github.cst1.remindr.ui.focus.LocalOpenFocus provides { focusOpen = true },
        io.github.cst1.remindr.ui.routine.LocalOpenRoutine provides { routineOpen = true },
    ) {
        if (routineOpen) {
            io.github.cst1.remindr.ui.routine.RoutineScreen(onMinimize = { routineOpen = false })
            return@CompositionLocalProvider
        }
        if (focusOpen) {
            androidx.activity.compose.BackHandler { focusOpen = false }
            io.github.cst1.remindr.ui.focus.FocusScreen(onMinimize = { focusOpen = false })
            return@CompositionLocalProvider
        }
        if (settings) {
            androidx.activity.compose.BackHandler { settings = false }
            SettingsScreen(onBack = { settings = false })
            return@CompositionLocalProvider
        }
        if (notesOpen) {
            androidx.activity.compose.BackHandler { notesOpen = false }
            NotesScreen()
            return@CompositionLocalProvider
        }
        val screens: @Composable () -> Unit = {
            NavHost(nav, startDestination = Tab.Today.route) {
                composable(Tab.Today.route) {
                    TodayScreen(
                        onOpenSettings = { settings = true },
                        onOpenNotes = { notesOpen = true },
                        onOpenPlan = { go(Tab.Plan.route) },
                        request = request,
                        sharedText = shared,
                    )
                }
                composable(Tab.Agenda.route) { AgendaScreen(sharedText = null) }
                composable(Tab.Plan.route) { PlanScreen(onOpenSettings = { settings = true }, quick = quick) }
                composable(Tab.Tasks.route) { io.github.cst1.remindr.ui.tasks.TasksScreen() }
                composable(Tab.Insights.route) { InsightsScreen() }
            }
        }
        if (!dense && !adaptive.windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)) {
            var barHeight by remember { mutableStateOf(0.dp) }
            val density = androidx.compose.ui.platform.LocalDensity.current
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                Box(Modifier.weight(1f).consumeWindowInsets(PaddingValues(bottom = barHeight))) {
                    screens()
                    Box(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(18.dp)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background))),
                    )
                }
                FloatingNav(tab, ::go, Modifier.onSizeChanged { barHeight = with(density) { it.height.toDp() } })
            }
        } else {
            NavigationSuiteScaffold(
                navigationSuiteType = type,
                navigationItems = {
                    Tab.entries.forEach { t ->
                        NavigationSuiteItem(
                            navigationSuiteType = type,
                            selected = tab == t.route,
                            onClick = { go(t.route) },
                            icon = { Icon(t.icon, contentDescription = t.label) },
                            label = if (dense) null else ({ Text(t.label) }),
                        )
                    }
                },
            ) { screens() }
        }
    }
}

@Composable
private fun FloatingNav(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp), contentAlignment = Alignment.Center) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 8.dp) {
            Row(Modifier.padding(6.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Tab.entries.forEach { t ->
                    val on = t.route == selected
                    val fill by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, label = "navFill")
                    val ink by animateColorAsState(if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant, label = "navInk")
                    Row(
                        Modifier.fillMaxHeight().clip(CircleShape).background(fill)
                            .clickable(role = Role.Tab, onClickLabel = t.label) { onSelect(t.route) }
                            .animateContentSize(spring(dampingRatio = 0.7f, stiffness = 380f))
                            .padding(horizontal = if (on) 16.dp else 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(t.icon, contentDescription = t.label, tint = ink)
                        if (on) {
                            Spacer(Modifier.width(8.dp))
                            Text(t.label, color = ink, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
