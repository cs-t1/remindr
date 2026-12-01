package io.github.cst1.remindr.desktop

import androidx.compose.ui.window.Notification
import io.github.cst1.remindr.desktop.ui.timeLabel
import java.time.Duration
import java.time.LocalDateTime

object HeadsUp {
    fun next(events: List<DEvent>, now: LocalDateTime): DEvent? =
        events.filter { !it.allDay && it.start > now && it.start.toLocalDate() == now.toLocalDate() }.minByOrNull { it.start }

    fun due(events: List<DEvent>, now: LocalDateTime, leadMinutes: Int, told: Set<String>): DEvent? {
        if (leadMinutes <= 0) return null
        return events.filter { !it.allDay && it.key !in told && it.start > now && Duration.between(now, it.start).toSeconds() <= leadMinutes * 60L }
            .minByOrNull { it.start }
    }

    fun notification(e: DEvent, events: List<DEvent>, now: LocalDateTime): Notification {
        val minutes = ((Duration.between(now, e.start).toSeconds() + 59) / 60).coerceAtLeast(1)
        val current = events.firstOrNull { !it.allDay && it.start <= now && it.end > now && it.key != e.key }
        val title = if (current != null) "Wrap up ${current.title} → ${e.title}" else "${e.title} in $minutes min"
        val body = listOfNotNull(
            if (current != null) "in $minutes min" else null,
            e.timeLabel(),
            e.location,
        ).joinToString(" · ")
        return Notification(title, body, Notification.Type.Info)
    }
}
