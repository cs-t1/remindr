package io.github.cst1.remindr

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
import androidx.compose.material.icons.rounded.StickyNote2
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

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handle(intent)
        setContent {
            RemindrTheme {
                Root(shared, startTab)
            }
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
        if (intent.getBooleanExtra(EXTRA_QUICK_ADD, false)) startTab = Tab.Today.route
    }

    companion object {
        const val EXTRA_QUICK_ADD = "quick_add"
        const val EXTRA_TAB = "tab"
    }
}

enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    Today("today", "Today", Icons.Rounded.WbSunny),
    Agenda("agenda", "Agenda", Icons.Rounded.CalendarMonth),
    Plan("plan", "Plan", Icons.Rounded.AutoAwesome),
    Notes("notes", "Notes", Icons.Rounded.StickyNote2),
    Insights("insights", "Insights", Icons.Rounded.Insights),
}

@Composable
private fun Root(shared: String?, startTab: String?) {
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    val context = androidx.compose.ui.platform.LocalContext.current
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
    LaunchedEffect(startTab) { startTab?.let { tab = it; nav.navigate(it) { launchSingleTop = true } } }

    val type = if (dense) NavigationSuiteType.ShortNavigationBarCompact
    else NavigationSuiteScaffoldDefaults.navigationSuiteType(adaptive)

    CompositionLocalProvider(LocalDense provides Density(dense)) {
        if (settings) {
            androidx.activity.compose.BackHandler { settings = false }
            SettingsScreen(onBack = { settings = false })
            return@CompositionLocalProvider
        }
        NavigationSuiteScaffold(
            navigationSuiteType = type,
            navigationItems = {
                Tab.entries.forEach { t ->
                    NavigationSuiteItem(
                        navigationSuiteType = type,
                        selected = tab == t.route,
                        onClick = {
                            tab = t.route
                            nav.navigate(t.route) {
                                popUpTo(Tab.Today.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = if (dense) null else ({ Text(t.label) }),
                    )
                }
            },
        ) {
            NavHost(nav, startDestination = Tab.Today.route) {
                composable(Tab.Today.route) {
                    TodayScreen(
                        onOpenSettings = { settings = true },
                        onOpenPlan = { tab = Tab.Plan.route; nav.navigate(Tab.Plan.route) { launchSingleTop = true } },
                        focusQuickAdd = startTab == Tab.Today.route,
                        sharedText = shared,
                    )
                }
                composable(Tab.Agenda.route) { AgendaScreen(sharedText = null) }
                composable(Tab.Plan.route) { PlanScreen() }
                composable(Tab.Notes.route) { NotesScreen() }
                composable(Tab.Insights.route) { InsightsScreen() }
            }
        }
    }
}
