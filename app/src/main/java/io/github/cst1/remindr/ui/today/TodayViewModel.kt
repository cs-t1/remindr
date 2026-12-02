package io.github.cst1.remindr.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.data.settings.AiProvider
import io.github.cst1.remindr.domain.Block
import io.github.cst1.remindr.domain.DayChecks
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.FreeGap
import io.github.cst1.remindr.domain.PlanRules
import io.github.cst1.remindr.domain.Sleep
import io.github.cst1.remindr.ui.AgendaItem
import io.github.cst1.remindr.ui.QuickAdd
import io.github.cst1.remindr.ui.habits.habitProgress
import io.github.cst1.remindr.ui.loadAgenda
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

data class TodayState(
    val energy: Energy = Energy.MEDIUM,
    val checkedInRecently: Boolean = false,
    val lastSleep: Sleep? = null,
    val nextUp: AgendaItem.Event? = null,
    val today: List<AgendaItem> = emptyList(),
    val advisorHint: String = "Tell me about today and I'll reshuffle it around your energy, sleep and commute.",
    val freeGap: FreeGap? = null,
    val focus: io.github.cst1.remindr.data.db.FocusSessionEntity? = null,
    val stale: Int = 0,
    val intakes: Map<io.github.cst1.remindr.domain.Intake, Int> = emptyMap(),
    val habits: List<io.github.cst1.remindr.ui.habits.HabitProgress> = emptyList(),
    val alarm: io.github.cst1.remindr.alarm.WakeAlarms.NextAlarm? = null,
    val alarmsOn: Boolean = true,
    val warnings: List<String> = emptyList(),
    val brief: TodayBrief? = null,
    val routines: List<io.github.cst1.remindr.domain.Routine> = emptyList(),
    val routinesDone: Map<String, Long> = emptyMap(),
    val hermes: Boolean = false,
)

data class TodayBrief(val head: String, val lines: List<String>, val fromHermesAt: java.time.LocalTime?)

class TodayViewModel(private val c: AppContainer) : ViewModel() {
    private val pokes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val state: StateFlow<TodayState> = merge(
        c.calendar.changes(),
        c.reminders.open().map { },
        c.db.checkIns().since(0).map { },
        c.db.sleep().latestFlow().map { },
        c.settings.settings.map { },
        c.db.focus().activeFlow().map { },
        pokes,
    ).conflate().map { load() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), TodayState())
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val quickAdd = QuickAdd(c, viewModelScope) { messages.tryEmit(it); refresh() }

    fun refresh() {
        pokes.tryEmit(Unit)
    }

    val planningAlarm = c.wake.planningAlarm
    val routineRun = c.routines.run

    fun startRoutine(r: io.github.cst1.remindr.domain.Routine) = c.routines.start(r)
    val askingBrief = c.wake.asking

    fun askBrief() {
        viewModelScope.launch {
            if (c.wake.fetchDigest(waking = false) == null) messages.tryEmit("Hermes didn't answer, so this is the on-device brief")
            refresh()
        }
    }

    private suspend fun brief(): TodayBrief = c.wake.todaysDigest()?.let {
        TodayBrief(it.digest.head, it.digest.lines, java.time.Instant.ofEpochMilli(it.at).atZone(java.time.ZoneId.systemDefault()).toLocalTime())
    } ?: c.morningBrief().let { (head, body) ->
        TodayBrief(head, body.lines().filter { it != "Tap to plan your day" && !it.startsWith("Heads-up:") }, null)
    }

    fun autoAlarm() {
        viewModelScope.launch {
            val result = c.wake.planTomorrow(replaceOwn = true)
            messages.tryEmit("${result.title}: ${result.text}")
            refresh()
        }
    }

    fun setAlarm(at: LocalDateTime) {
        viewModelScope.launch {
            c.wake.override(state.value.alarm, at)
            messages.tryEmit("Alarm set for ${at.format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT))}")
            refresh()
        }
    }

    fun take(kind: io.github.cst1.remindr.domain.Intake) {
        viewModelScope.launch {
            messages.tryEmit("Logged: ${c.actions.logIntake(kind)}")
            refresh()
        }
    }

    fun toggle(item: AgendaItem.Reminder) {
        viewModelScope.launch {
            c.actions.completeReminder(item.reminder.id)
            messages.tryEmit("Done: ${item.title}")
        }
    }

    private suspend fun load(): TodayState {
        c.focus.expireStale()
        val now = LocalDateTime.now()
        val (energy, curve, checkIns) = c.energyNow()
        val day = c.loadAgenda(LocalDate.now(), 1).first()
        val events = day.items.filterIsInstance<AgendaItem.Event>().filter { !it.allDay && !it.event.declined && it.end.isAfter(now) }
        val next = events.firstOrNull { !it.start.isAfter(now) } ?: events.firstOrNull()
        val today = day.items.filter {
            when (it) {
                is AgendaItem.Event -> (it.allDay || it.end.isAfter(now)) && it.key != next?.key
                is AgendaItem.Reminder -> true
            }
        }
        val sleep = c.sleep.recent(4)
        val last = sleep.firstOrNull()?.takeIf { Duration.between(it.end, now).toHours() < 20 }
        val settings = c.settings.current()
        val debt = PlanRules.sleepDebtHours(sleep)
        val hint = when {
            settings.aiProvider == AiProvider.OFF -> "Connect Hermes in settings to get a plan that adapts to your day."
            last != null && last.hours < 6.5 -> "Short night (${"%.1f".format(last.hours)} h). Want me to lighten today?"
            debt > 2 -> "You're ${"%.1f".format(debt)} h behind on sleep this week. Let's protect tonight."
            else -> "Tell me about today and I'll reshuffle it around your energy, sleep and commute."
        }
        val blocks = day.items.filterIsInstance<AgendaItem.Event>().filter { !it.allDay }
            .map { Block(it.title, it.start, it.end, it.energy) }
        return TodayState(
            freeGap = DayChecks.freeGap(blocks, now),
            focus = c.db.focus().active(),
            habits = c.habitProgress(),
            alarm = c.wake.next(),
            alarmsOn = settings.wakeAlarms,
            brief = brief(),
            routines = settings.routines,
            routinesDone = settings.routines.mapNotNull { r -> c.routines.doneToday(r)?.let { r.name to it } }.toMap(),
            hermes = c.smart.hermesReady(settings),
            intakes = c.db.intakes().since(now.toLocalDate().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli())
                .groupBy { runCatching { io.github.cst1.remindr.domain.Intake.valueOf(it.kind) }.getOrNull() }
                .filterKeys { it != null }.mapKeys { it.key!! }.mapValues { (_, v) -> v.sumOf { it.count } },
            stale = c.reminders.staleBefore(java.time.Instant.now().minus(java.time.Duration.ofDays(io.github.cst1.remindr.ui.sheets.STALE_DAYS)).toEpochMilli()).size,
            warnings = DayChecks.overload(now.toLocalDate(), blocks, curve, last),
            energy = energy,
            checkedInRecently = checkIns.firstOrNull()?.let { Duration.between(it.at, java.time.Instant.now()).toMinutes() < 90 } == true,
            lastSleep = last,
            nextUp = next,
            today = today,
            advisorHint = hint,
        )
    }
}
