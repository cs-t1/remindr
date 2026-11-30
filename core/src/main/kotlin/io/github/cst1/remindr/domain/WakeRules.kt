package io.github.cst1.remindr.domain

object WakeRules {
    private val title = Regex("^\\s*(⏰|wake\\b|wake up\\b|alarm\\b|réveil\\b)", RegexOption.IGNORE_CASE)
    private val calendar = Regex("^\\s*(alarms?|wake ?ups?|réveils?)\\s*$", RegexOption.IGNORE_CASE)

    fun isAlarm(eventTitle: String, calendarName: String): Boolean =
        title.containsMatchIn(eventTitle) || calendar.matches(calendarName)
}
