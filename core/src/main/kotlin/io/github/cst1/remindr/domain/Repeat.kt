package io.github.cst1.remindr.domain

import java.time.DayOfWeek
import java.time.LocalDateTime

enum class Repeat(val label: String) {
    NONE("Never"),
    DAILY("Every day"),
    WEEKDAYS("Weekdays"),
    WEEKLY("Every week"),
    MONTHLY("Every month"),
    YEARLY("Every year");

    fun next(after: LocalDateTime): LocalDateTime? = when (this) {
        NONE -> null
        DAILY -> after.plusDays(1)
        WEEKDAYS -> {
            var n = after.plusDays(1)
            while (n.dayOfWeek == DayOfWeek.SATURDAY || n.dayOfWeek == DayOfWeek.SUNDAY) n = n.plusDays(1)
            n
        }
        WEEKLY -> after.plusWeeks(1)
        MONTHLY -> after.plusMonths(1)
        YEARLY -> after.plusYears(1)
    }

    fun rrule(): String? = when (this) {
        NONE -> null
        DAILY -> "FREQ=DAILY"
        WEEKDAYS -> "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"
        WEEKLY -> "FREQ=WEEKLY"
        MONTHLY -> "FREQ=MONTHLY"
        YEARLY -> "FREQ=YEARLY"
    }
}
