package io.github.cst1.remindr.widget

import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.Composable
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
    val energy: Energy,
    val items: List<WidgetItem>,
    val busyDays: Set<LocalDate>,
)

class AgendaWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(SMALL, MEDIUM, LARGE))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = load(context)
        provideContent { GlanceTheme { Content(data) } }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        provideContent { GlanceTheme { Content(sample()) } }
    }

    companion object {
        val SMALL = DpSize(110.dp, 60.dp)
        val MEDIUM = DpSize(250.dp, 110.dp)
        val LARGE = DpSize(250.dp, 280.dp)
        val reminderKey = ActionParameters.Key<Long>("reminderId")

        suspend fun load(context: Context): WidgetData {
            val c = context.container
            val zone = ZoneId.systemDefault()
            val now = Instant.now()
            val today = LocalDate.now()
            val hidden = c.settings.current().hiddenCalendars
            val events = c.calendar.instances(today.atStartOfDay(zone).toInstant(), today.plusDays(7).atStartOfDay(zone).toInstant())
                .filter { it.calendarId !in hidden }
            val soon = events.filter { it.end.isAfter(now) && it.begin.isBefore(today.plusDays(2).atStartOfDay(zone).toInstant()) }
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
            val reminders = c.reminders.openDueBefore(today.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()).map {
                val due = Instant.ofEpochMilli(it.dueAt!!).atZone(zone).toLocalDateTime()
                WidgetItem(
                    key = "r${it.id}",
                    title = it.title,
                    start = if (due.toLocalDate().isBefore(today)) today.atStartOfDay() else due,
                    end = null,
                    allDay = it.allDay || due.toLocalDate().isBefore(today),
                    location = it.location,
                    color = 0,
                    reminderId = it.id,
                    energy = Energy.ofOrNull(it.energy),
                )
            }
            val items = (soon + reminders).sortedWith(compareBy({ it.start?.toLocalDate() }, { !it.allDay }, { it.start }))
            return WidgetData(
                today = today,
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
        Header(data)
        if (size.height >= LARGE_HEIGHT) {
            Spacer(GlanceModifier.height(8.dp))
            WeekStrip(data)
        }
        Spacer(GlanceModifier.height(8.dp))
        val next = data.items.firstOrNull { !it.allDay && it.reminderId == null }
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
private fun Header(data: WidgetData) {
    Row(modifier = GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            data.today.dayOfMonth.toString(),
            style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 30.sp, fontWeight = FontWeight.Bold),
        )
        Spacer(GlanceModifier.width(8.dp))
        Column {
            Text(
                data.today.dayOfWeek.getDisplayName(JTextStyle.FULL, Locale.getDefault()),
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium),
            )
            Text(
                data.today.month.getDisplayName(JTextStyle.FULL, Locale.getDefault()),
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
            )
        }
        Spacer(GlanceModifier.defaultWeight())
        Box(
            modifier = GlanceModifier.background(GlanceTheme.colors.secondaryContainer).cornerRadius(16.dp)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text("${data.energy.emoji} ${data.energy.label}", style = TextStyle(color = GlanceTheme.colors.onSecondaryContainer, fontSize = 12.sp))
        }
        Spacer(GlanceModifier.width(6.dp))
        Box(
            modifier = GlanceModifier.size(32.dp).background(GlanceTheme.colors.secondaryContainer).cornerRadius(16.dp)
                .clickable(actionStartIntent(Intent().setClassName("io.github.cst1.remindr", MainActivity::class.java.name).putExtra(MainActivity.EXTRA_REQUEST, MainActivity.REQUEST_VOICE))),
            contentAlignment = Alignment.Center,
        ) {
            Text("🎙", style = TextStyle(fontSize = 15.sp))
        }
        Spacer(GlanceModifier.width(6.dp))
        Box(
            modifier = GlanceModifier.size(32.dp).background(GlanceTheme.colors.primary).cornerRadius(16.dp)
                .clickable(actionStartIntent(Intent().setClassName("io.github.cst1.remindr", MainActivity::class.java.name).putExtra(MainActivity.EXTRA_QUICK_ADD, true))),
            contentAlignment = Alignment.Center,
        ) {
            Text("+", style = TextStyle(color = GlanceTheme.colors.onPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold))
        }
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
    Row(modifier = GlanceModifier.fillMaxWidth()) {
        (0 until 7).forEach { i ->
            val day = data.today.plusDays(i.toLong())
            val isToday = i == 0
            Column(
                modifier = GlanceModifier.defaultWeight().cornerRadius(12.dp)
                    .background(if (isToday) GlanceTheme.colors.primaryContainer else GlanceTheme.colors.widgetBackground)
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    day.dayOfWeek.getDisplayName(JTextStyle.NARROW, Locale.getDefault()),
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp),
                )
                Text(
                    day.dayOfMonth.toString(),
                    style = TextStyle(
                        color = if (isToday) GlanceTheme.colors.onPrimaryContainer else GlanceTheme.colors.onSurface,
                        fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    ),
                )
                Text(if (day in data.busyDays) "•" else " ", style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 10.sp))
            }
        }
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

class CompleteReminderAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[AgendaWidget.reminderKey] ?: return
        context.container.actions.completeReminder(id)
    }
}

class AgendaWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = AgendaWidget()
}

object WidgetPreviews {
    suspend fun publish(context: Context) {
        if (Build.VERSION.SDK_INT < 35) return
        runCatching {
            GlanceAppWidgetManager(context).setWidgetPreviews(
                AgendaWidgetReceiver::class,
                intSetOf(AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN),
            )
        }
    }
}
