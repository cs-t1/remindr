package io.github.cst1.remindr.widget

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.appwidget.updateAll
import androidx.glance.currentState
import androidx.glance.state.PreferencesGlanceStateDefinition
import java.time.temporal.ChronoUnit
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity as actionStartIntent
import androidx.collection.intSetOf
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import io.github.cst1.remindr.MainActivity
import io.github.cst1.remindr.container
import io.github.cst1.remindr.domain.Energy
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle as JTextStyle
import java.util.Locale

data class WidgetItem(
    val key: String,
    val title: String,
    val start: LocalDateTime?,
    val end: LocalDateTime?,
    val allDay: Boolean,
    val location: String?,
    val color: Int,
    val reminderId: Long?,
    val energy: Energy?,
)

data class WidgetData(
    val today: LocalDate,
    val selected: LocalDate,
    val weekStart: LocalDate,
    val energy: Energy,
    val items: List<WidgetItem>,
    val busyDays: Set<LocalDate>,
)

class AgendaWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, MEDIUM, WIDE, LARGE, WIDE_LARGE))

    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = load(context, selectedDay(getAppWidgetState<Preferences>(context, id)))
        provideContent {
            val prefs = currentState<Preferences>()
            val selected = selectedDay(prefs)
            val stamp = prefs[STAMP] ?: 0L
            var data by remember { mutableStateOf(initial) }
            LaunchedEffect(selected, stamp) { data = load(context, selected) }
            GlanceTheme { Content(data) }
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent { GlanceTheme { Content(sample()) } }
    }

    companion object {
        val SMALL = DpSize(110.dp, 60.dp)
        val MEDIUM = DpSize(250.dp, 110.dp)
        val LARGE = DpSize(250.dp, 280.dp)
        val WIDE = DpSize(320.dp, 110.dp)
        val WIDE_LARGE = DpSize(320.dp, 280.dp)
        val reminderKey = ActionParameters.Key<Long>("reminderId")
        val dayKey = ActionParameters.Key<Long>("day")
        val shiftKey = ActionParameters.Key<Long>("shift")
        val SELECTED = longPreferencesKey("selected_day")
        val SELECTED_AT = longPreferencesKey("selected_at")
        val STAMP = longPreferencesKey("stamp")
        private const val SPAN_DAYS = 3L
        private const val RESET_AFTER_MS = 15 * 60_000L

        fun selectedDay(p: Preferences): LocalDate {
            val day = p[SELECTED] ?: return LocalDate.now()
            if (System.currentTimeMillis() - (p[SELECTED_AT] ?: 0L) > RESET_AFTER_MS) return LocalDate.now()
            return LocalDate.ofEpochDay(day)
        }

        suspend fun placed(context: Context): Boolean =
            runCatching { GlanceAppWidgetManager(context).getGlanceIds(AgendaWidget::class.java).isNotEmpty() }.getOrDefault(false)

        suspend fun refresh(context: Context) {
            GlanceAppWidgetManager(context).getGlanceIds(AgendaWidget::class.java).forEach { id ->
                updateAppWidgetState(context, id) { it[STAMP] = System.currentTimeMillis() }
            }
            AgendaWidget().updateAll(context)
        }

        suspend fun load(context: Context, selected: LocalDate = LocalDate.now()): WidgetData {
            val c = context.container
            val zone = ZoneId.systemDefault()
            val now = Instant.now()
            val today = LocalDate.now()
            val weekStart = today.plusWeeks(Math.floorDiv(ChronoUnit.DAYS.between(today, selected), 7L))
            val until = maxOf(weekStart.plusDays(7), selected.plusDays(SPAN_DAYS))
            val hidden = c.settings.current().hiddenCalendars
            val events = c.calendar.instances(weekStart.atStartOfDay(zone).toInstant(), until.atStartOfDay(zone).toInstant())
                .filter { it.calendarId !in hidden }
            val from = if (selected == today) now else selected.atStartOfDay(zone).toInstant()
            val to = selected.plusDays(SPAN_DAYS).atStartOfDay(zone).toInstant()
            val fromMs = selected.atStartOfDay(zone).toInstant().toEpochMilli()
            val soon = events.filter { it.end.isAfter(from) && it.begin.isBefore(to) }
                .map {
                    WidgetItem(
                        key = "e${it.eventId}${it.begin}",
                        title = it.title,
                        start = it.begin.atZone(zone).toLocalDateTime(),
                        end = it.end.atZone(zone).toLocalDateTime(),
                        allDay = it.allDay,
                        location = it.location,
                        color = it.color,
                        reminderId = null,
                        energy = it.energy,
                    )
                }
            val reminders = c.reminders.openDueBefore(to.toEpochMilli()).filter { selected == today || it.dueAt!! >= fromMs }.map {
                val due = Instant.ofEpochMilli(it.dueAt!!).atZone(zone).toLocalDateTime()
                val overdue = selected == today && due.toLocalDate().isBefore(today)
                WidgetItem(
                    key = "r${it.id}",
                    title = it.title,
                    start = if (overdue) today.atStartOfDay() else due,
                    end = null,
                    allDay = it.allDay || overdue,
                    location = it.location,
                    color = 0,
                    reminderId = it.id,
                    energy = Energy.ofOrNull(it.energy),
                )
            }
            val items = (soon + reminders).sortedWith(compareBy({ it.start?.toLocalDate() }, { !it.allDay }, { it.start }))
            return WidgetData(
                today = today,
                selected = selected,
                weekStart = weekStart,
                energy = c.energyNow().first,
                items = items,
                busyDays = events.map { it.begin.atZone(zone).toLocalDate() }.toSet(),
            )
        }

        fun sample(): WidgetData {
            val today = LocalDate.now()
            val t = { h: Int, m: Int -> today.atTime(h, m) }
            return WidgetData(
                today = today,
                selected = today,
                weekStart = today,
                energy = Energy.HIGH,
                items = listOf(
                    WidgetItem("1", "Deep work", t(9, 30), t(11, 30), false, null, 0xFF6750A4.toInt(), null, Energy.HIGH),
                    WidgetItem("2", "Lunch with Sam", t(12, 30), t(13, 30), false, "Café Flore", 0xFF00897B.toInt(), null, Energy.LOW),
                    WidgetItem("3", "Call the bank", t(15, 0), null, false, null, 0, 3, Energy.MEDIUM),
                    WidgetItem("4", "Gym", today.plusDays(1).atTime(18, 0), today.plusDays(1).atTime(19, 0), false, "Climbing Up", 0xFFE65100.toInt(), null, Energy.HIGH),
                ),
                busyDays = (0..6).filter { it % 2 == 0 }.map { today.plusDays(it.toLong()) }.toSet(),
            )
        }
    }
}

private val timeFmt = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)

@Composable
private fun Content(data: WidgetData) {
    val size = LocalSize.current
    val open = actionStartActivity<MainActivity>()
    Column(
        modifier = GlanceModifier.fillMaxSize()
            .background(GlanceTheme.colors.widgetBackground)
            .cornerRadius(24.dp)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .clickable(open),
    ) {
        if (size.width < MEDIUM_WIDTH || size.height < MEDIUM_HEIGHT) {
            Small(data)
            return@Column
        }
        val large = size.height >= LARGE_HEIGHT
        Header(data, arrows = !large, roomy = size.width >= ROOMY_WIDTH)
        if (large) {
            Spacer(GlanceModifier.height(8.dp))
            WeekStrip(data)
        }
        Spacer(GlanceModifier.height(8.dp))
        val next = data.items.firstOrNull { !it.allDay && it.reminderId == null }?.takeIf { data.selected == data.today }
        next?.let {
            NextTile(it, data.today)
            Spacer(GlanceModifier.height(6.dp))
        }
        val rest = data.copy(items = data.items.filter { it.key != next?.key })
        if (data.items.isEmpty()) {
            Text("Nothing planned. Enjoy it ✨", style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 14.sp))
        } else {
            Agenda(rest)
        }
    }
}

private val MEDIUM_WIDTH = 200.dp
private val MEDIUM_HEIGHT = 100.dp
private val LARGE_HEIGHT = 260.dp
private val ROOMY_WIDTH = 300.dp

private fun goTo(day: LocalDate) = actionRunCallback<WidgetDayAction>(actionParametersOf(AgendaWidget.dayKey to day.toEpochDay()))

private fun shiftBy(days: Long) = actionRunCallback<WidgetDayAction>(actionParametersOf(AgendaWidget.shiftKey to days))

@Composable
private fun NavButton(label: String, days: Long) {
    Box(
        modifier = GlanceModifier.size(28.dp).cornerRadius(14.dp).background(GlanceTheme.colors.secondaryContainer).clickable(shiftBy(days)),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = TextStyle(color = GlanceTheme.colors.onSecondaryContainer, fontSize = 17.sp, fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun Small(data: WidgetData) {
    val next = data.items.firstOrNull { !it.allDay } ?: data.items.firstOrNull()
    Text(
        "${data.today.dayOfWeek.getDisplayName(JTextStyle.SHORT, Locale.getDefault())} ${data.today.dayOfMonth} · ${data.energy.emoji}",
        style = TextStyle(color = GlanceTheme.colors.primary, fontWeight = FontWeight.Bold, fontSize = 13.sp),
    )
    Spacer(GlanceModifier.height(4.dp))
    if (next == null) {
        Text("All clear", style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium))
    } else {
        Text(next.title, maxLines = 2, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium))
        Text(whenLabel(next, data.today), style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
    }
}

@Composable
private fun Header(data: WidgetData, arrows: Boolean, roomy: Boolean) {
    val day = data.selected
    val isToday = day == data.today
    val full = roomy && !arrows
    val name = if (full) JTextStyle.FULL else JTextStyle.SHORT
    val second = when {
        arrows && isToday -> "${day.month.getDisplayName(JTextStyle.SHORT, Locale.getDefault())} · ${data.energy.emoji}"
        arrows -> "↩ today"
        else -> day.month.getDisplayName(name, Locale.getDefault())
    }
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (arrows) {
            NavButton("‹", -1)
            Spacer(GlanceModifier.width(6.dp))
        }
        Row(modifier = GlanceModifier.clickable(goTo(data.today)), verticalAlignment = Alignment.CenterVertically) {
            Text(
                day.dayOfMonth.toString(),
                style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 30.sp, fontWeight = FontWeight.Bold),
            )
            Spacer(GlanceModifier.width(8.dp))
            Column {
                Text(
                    day.dayOfWeek.getDisplayName(name, Locale.getDefault()),
                    style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                )
                Text(
                    second,
                    style = TextStyle(
                        color = if (arrows && !isToday) GlanceTheme.colors.primary else GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 12.sp,
                    ),
                )
            }
        }
        if (arrows) {
            Spacer(GlanceModifier.width(6.dp))
            NavButton("›", 1)
        }
        Spacer(GlanceModifier.defaultWeight())
        if (!arrows && !isToday) {
            Pill("Today", GlanceTheme.colors.primaryContainer, GlanceTheme.colors.onPrimaryContainer, goTo(data.today))
        } else if (!arrows && roomy) {
            Pill("${data.energy.emoji} ${data.energy.label}", GlanceTheme.colors.secondaryContainer, GlanceTheme.colors.onSecondaryContainer, null)
        }
        if (roomy || isToday) {
            RoundButton("🎙", GlanceTheme.colors.secondaryContainer, GlanceTheme.colors.onSecondaryContainer, 15) {
                actionStartIntent(Intent().setClassName("io.github.cst1.remindr", MainActivity::class.java.name).putExtra(MainActivity.EXTRA_REQUEST, MainActivity.REQUEST_VOICE))
            }
            Spacer(GlanceModifier.width(6.dp))
        }
        RoundButton("+", GlanceTheme.colors.primary, GlanceTheme.colors.onPrimary, 20) {
            actionStartIntent(Intent().setClassName("io.github.cst1.remindr", MainActivity::class.java.name).putExtra(MainActivity.EXTRA_QUICK_ADD, true))
        }
    }
}

@Composable
private fun Pill(label: String, bg: ColorProvider, fg: ColorProvider, onClick: androidx.glance.action.Action?) {
    Box(
        modifier = GlanceModifier.background(bg).cornerRadius(16.dp).padding(horizontal = 10.dp, vertical = 4.dp)
            .let { if (onClick != null) it.clickable(onClick) else it },
    ) {
        Text(label, style = TextStyle(color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium))
    }
    Spacer(GlanceModifier.width(6.dp))
}

@Composable
private fun RoundButton(label: String, bg: ColorProvider, fg: ColorProvider, size: Int, action: () -> androidx.glance.action.Action) {
    Box(
        modifier = GlanceModifier.size(32.dp).background(bg).cornerRadius(16.dp).clickable(action()),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = TextStyle(color = fg, fontSize = size.sp, fontWeight = FontWeight.Bold))
    }
}

@Composable
private fun NextTile(item: WidgetItem, today: LocalDate) {
    Column(
        modifier = GlanceModifier.fillMaxWidth().background(GlanceTheme.colors.inverseSurface).cornerRadius(18.dp)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(whenLabel(item, today), style = TextStyle(color = GlanceTheme.colors.inverseOnSurface, fontSize = 11.sp))
        Text(
            item.title,
            maxLines = 1,
            style = TextStyle(color = GlanceTheme.colors.inverseOnSurface, fontSize = 17.sp, fontWeight = FontWeight.Medium),
        )
        item.location?.let { Text(it, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.inverseOnSurface, fontSize = 12.sp)) }
    }
}

@Composable
private fun WeekStrip(data: WidgetData) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        NavButton("‹", -7)
        (0 until 7).forEach { i ->
            val day = data.weekStart.plusDays(i.toLong())
            val selected = day == data.selected
            val isToday = day == data.today
            Column(
                modifier = GlanceModifier.defaultWeight().cornerRadius(12.dp)
                    .background(
                        when {
                            selected -> GlanceTheme.colors.primary
                            isToday -> GlanceTheme.colors.primaryContainer
                            else -> GlanceTheme.colors.widgetBackground
                        },
                    )
                    .padding(vertical = 4.dp)
                    .clickable(goTo(day)),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    day.dayOfWeek.getDisplayName(JTextStyle.NARROW, Locale.getDefault()),
                    style = TextStyle(color = if (selected) GlanceTheme.colors.onPrimary else GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp),
                )
                Text(
                    day.dayOfMonth.toString(),
                    style = TextStyle(
                        color = when {
                            selected -> GlanceTheme.colors.onPrimary
                            isToday -> GlanceTheme.colors.onPrimaryContainer
                            else -> GlanceTheme.colors.onSurface
                        },
                        fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    ),
                )
                Text(
                    if (day in data.busyDays) "•" else " ",
                    style = TextStyle(color = if (selected) GlanceTheme.colors.onPrimary else GlanceTheme.colors.primary, fontSize = 10.sp),
                )
            }
        }
        NavButton("›", 7)
    }
}

@Composable
private fun Agenda(data: WidgetData) {
    val rows = buildList<Any> {
        var lastDay: LocalDate? = null
        data.items.forEach {
            val d = it.start?.toLocalDate() ?: data.today
            if (d != lastDay) {
                add(d)
                lastDay = d
            }
            add(it)
        }
    }
    LazyColumn {
        items(rows.size) { i ->
            when (val row = rows[i]) {
                is LocalDate -> DayHeader(row, data.today)
                is WidgetItem -> ItemRow(row)
            }
        }
    }
}

@Composable
private fun DayHeader(day: LocalDate, today: LocalDate) {
    val label = when (day) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        else -> day.format(DateTimeFormatter.ofPattern("EEEE d MMM"))
    }
    Text(
        label.uppercase(),
        modifier = GlanceModifier.padding(top = 6.dp, bottom = 2.dp),
        style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 11.sp, fontWeight = FontWeight.Bold),
    )
}

@Composable
private fun ItemRow(item: WidgetItem) {
    Row(
        modifier = GlanceModifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (item.reminderId != null) {
            CheckBox(
                checked = false,
                onCheckedChange = actionRunCallback<CompleteReminderAction>(actionParametersOf(AgendaWidget.reminderKey to item.reminderId)),
                modifier = GlanceModifier.size(28.dp),
            )
        } else {
            Box(
                modifier = GlanceModifier.width(4.dp).height(30.dp).cornerRadius(2.dp)
                    .background(ColorProvider(Color(item.color or 0xFF000000.toInt()))),
            ) {}
            Spacer(GlanceModifier.width(8.dp))
        }
        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                item.title + (item.energy?.let { " ${it.emoji}" } ?: ""),
                maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
            )
            val sub = listOfNotNull(
                when {
                    item.allDay -> "All day"
                    item.start != null && item.end != null -> "${item.start.format(timeFmt)} – ${item.end.format(timeFmt)}"
                    item.start != null -> item.start.format(timeFmt)
                    else -> null
                },
                item.location,
            ).joinToString(" · ")
            if (sub.isNotEmpty()) {
                Text(sub, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
            }
        }
    }
}

private fun whenLabel(item: WidgetItem, today: LocalDate): String {
    val start = item.start ?: return "Anytime"
    if (item.allDay) return if (start.toLocalDate() == today) "Today" else "Tomorrow"
    val mins = Duration.between(LocalDateTime.now(), start).toMinutes()
    return when {
        mins in 0..59 -> "in $mins min · ${start.format(timeFmt)}"
        mins < 0 && item.end?.isAfter(LocalDateTime.now()) == true -> "now · until ${item.end.format(timeFmt)}"
        start.toLocalDate() == today -> start.format(timeFmt)
        else -> "Tomorrow ${start.format(timeFmt)}"
    }
}

class WidgetDayAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) { p ->
            val target = parameters[AgendaWidget.dayKey]?.let(LocalDate::ofEpochDay)
                ?: AgendaWidget.selectedDay(p).plusDays(parameters[AgendaWidget.shiftKey] ?: 0L)
            p[AgendaWidget.SELECTED] = target.toEpochDay()
            p[AgendaWidget.SELECTED_AT] = System.currentTimeMillis()
        }
        AgendaWidget().update(context, glanceId)
    }
}

class CompleteReminderAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[AgendaWidget.reminderKey] ?: return
        context.container.actions.completeReminder(id)
    }
}

class AgendaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AgendaWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        context.container.scheduler.scheduleWidgetTick(true)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        context.container.scheduler.scheduleWidgetTick(false)
    }
}

object WidgetPreviews {
    private const val KEY_VERSION = "previews_version"

    suspend fun publishIfStale(context: Context) {
        if (Build.VERSION.SDK_INT < 35) return
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode }.getOrNull() ?: return
        val prefs = context.getSharedPreferences("widget", Context.MODE_PRIVATE)
        if (prefs.getLong(KEY_VERSION, -1) == version) return
        val result = runCatching {
            GlanceAppWidgetManager(context).setWidgetPreviews(
                AgendaWidgetReceiver::class,
                intSetOf(AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN),
            )
        }.getOrNull()
        if (result == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) prefs.edit().putLong(KEY_VERSION, version).apply()
    }
}
