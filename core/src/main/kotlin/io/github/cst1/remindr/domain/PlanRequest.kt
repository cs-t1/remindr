package io.github.cst1.remindr.domain

enum class PlanHorizon(val label: String, val phrase: String, val days: Int) {
    TODAY("Today", "sometime later today", 1),
    TOMORROW("Tomorrow", "sometime tomorrow", 2),
    WEEK("This week", "sometime in the next 7 days", 7),
    MONTH("This month", "sometime in the next 30 days", 30),
}

data class QuickSchedule(
    val name: String,
    val minutes: Int,
    val flexible: Boolean = false,
    val maxMinutes: Int? = null,
    val energy: Energy? = null,
    val calendar: String? = null,
) {
    val summary: String
        get() = buildList {
            add((if (flexible) "≥ $minutes min" else "$minutes min") + (maxMinutes?.takeIf { flexible }?.let { " (up to $it)" } ?: ""))
            energy?.let { add("${it.emoji} ${it.label.lowercase()} energy") }
            calendar?.let { add(it) }
        }.joinToString(" · ")

    fun serialize(): String = listOf(name.replace('|', '/'), minutes, flexible, maxMinutes ?: "", energy?.name ?: "", calendar?.replace('|', '/') ?: "").joinToString("|")

    companion object {
        val DEFAULTS = listOf(
            QuickSchedule("Admin block", 15, flexible = true, maxMinutes = 60, energy = Energy.LOW),
            QuickSchedule("Sport session", 60, energy = Energy.HIGH),
            QuickSchedule("Deep work", 90, flexible = true, maxMinutes = 180, energy = Energy.HIGH),
            QuickSchedule("Walk outside", 20),
        )

        fun parse(line: String): QuickSchedule? {
            val p = line.split('|')
            if (p.size < 6) return null
            return QuickSchedule(
                name = p[0].ifBlank { return null },
                minutes = p[1].toIntOrNull() ?: return null,
                flexible = p[2].toBoolean(),
                maxMinutes = p[3].toIntOrNull(),
                energy = p[4].takeIf { it.isNotBlank() }?.let { runCatching { Energy.valueOf(it) }.getOrNull() },
                calendar = p[5].ifBlank { null },
            )
        }
    }
}

sealed interface PlanRequest {
    val title: String
    val days: Int
    val prompt: String

    data class Schedule(val q: QuickSchedule, val horizon: PlanHorizon) : PlanRequest {
        override val title get() = "${q.name} · ${horizon.label.lowercase()}"
        override val days get() = horizon.days
        override val prompt: String
            get() {
                var length = if (q.flexible) {
                    "at least ${q.minutes} minutes long, and longer if there's room" + (q.maxMinutes?.let { " (up to $it minutes)" } ?: "")
                } else {
                    "exactly ${q.minutes} minutes long"
                }
                q.energy?.let { length += ", at a time when my energy is usually ${it.label.lowercase()}" }
                val where = q.calendar?.let { " Put it in my $it calendar." }.orEmpty()
                return "Schedule one ${q.name} session ${horizon.phrase}, $length. Pick a free slot that doesn't clash with my events, " +
                    "leaves a few minutes of buffer around them, and fits my energy curve.$where Reply with a single add_block item titled \"${q.name}\"."
            }
    }

    data class Organize(val horizon: PlanHorizon) : PlanRequest {
        override val title get() = "Organize " + if (horizon == PlanHorizon.WEEK) "the week" else horizon.label.lowercase()
        override val days get() = horizon.days
        override val prompt get() =
            "Organize ${if (horizon == PlanHorizon.WEEK) "the next 7 days" else horizon.label.lowercase()} for me: look at my events and open to-dos, " +
                "schedule the to-dos into free time where my energy fits them, add short breaks and buffers around back-to-back events, " +
                "and move movable events if it makes the day flow better. Keep it realistic, not packed."
    }

    data object Offload : PlanRequest {
        override val title = "Offload today"
        override val days = 7
        override val prompt = "Offload today: I need a lighter day. Push movable events and to-dos that can wait to the coming days (say where each goes), " +
            "keep only what really matters today, and protect a lunch break and some recovery time."
    }

    data object LoadMore : PlanRequest {
        override val title = "Load today more"
        override val days = 1
        override val prompt = "Load today more: I have energy to spare. Fill my free time today with open to-dos and useful focus blocks that match my energy curve, " +
            "with short breaks in between, without overbooking the evening."
    }

    data class Custom(val text: String) : PlanRequest {
        override val title get() = text
        override val days get() = 2
        override val prompt get() = text
    }
}
