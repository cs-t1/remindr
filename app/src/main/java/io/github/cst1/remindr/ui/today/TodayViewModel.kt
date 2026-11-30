package io.github.cst1.remindr.ui.today

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.cst1.remindr.AppContainer
import io.github.cst1.remindr.data.settings.AiProvider
import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.PlanRules
import io.github.cst1.remindr.domain.Sleep
import io.github.cst1.remindr.ui.AgendaItem
import io.github.cst1.remindr.ui.QuickAdd
import io.github.cst1.remindr.ui.loadAgenda
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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
)

class TodayViewModel(private val c: AppContainer) : ViewModel() {
    private val _state = MutableStateFlow(TodayState())
    val state: StateFlow<TodayState> = _state
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val quickAdd = QuickAdd(c, viewModelScope) { messages.tryEmit(it); refresh() }

    init {
        viewModelScope.launch {
            merge(
                c.calendar.changes(),
                c.reminders.open().map { },
                c.db.checkIns().since(0).map { },
                c.db.sleep().latestFlow().map { },
                c.settings.settings.map { },
            ).collect { load() }
        }
    }

    fun refresh() {
        viewModelScope.launch { load() }
    }

    fun toggle(item: AgendaItem.Reminder) {
        viewModelScope.launch {
            c.actions.completeReminder(item.reminder.id)
            messages.tryEmit("Done: ${item.title}")
        }
    }

    private suspend fun load() {
        val now = LocalDateTime.now()
        val (energy, _, checkIns) = c.energyNow()
        val day = c.loadAgenda(LocalDate.now(), 1).first()
        val events = day.items.filterIsInstance<AgendaItem.Event>().filter { !it.allDay && it.end.isAfter(now) }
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
            settings.aiProvider == AiProvider.OFF -> "Connect Claude, OpenAI or your own server in settings to get a plan that adapts to your day."
            last != null && last.hours < 6.5 -> "Short night (${"%.1f".format(last.hours)} h). Want me to lighten today?"
            debt > 2 -> "You're ${"%.1f".format(debt)} h behind on sleep this week. Let's protect tonight."
            else -> "Tell me about today and I'll reshuffle it around your energy, sleep and commute."
        }
        _state.value = TodayState(
            energy = energy,
            checkedInRecently = checkIns.firstOrNull()?.let { Duration.between(it.at, java.time.Instant.now()).toMinutes() < 90 } == true,
            lastSleep = last,
            nextUp = next,
            today = today,
            advisorHint = hint,
        )
    }
}
