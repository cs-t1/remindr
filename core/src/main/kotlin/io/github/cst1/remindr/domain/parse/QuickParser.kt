package io.github.cst1.remindr.domain.parse

import io.github.cst1.remindr.domain.Energy
import io.github.cst1.remindr.domain.Repeat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.temporal.TemporalAdjusters

enum class EntryKind { EVENT, REMINDER, NOTE }

data class ParsedEntry(
    val kind: EntryKind,
    val title: String,
    val start: LocalDateTime? = null,
    val end: LocalDateTime? = null,
    val allDay: Boolean = false,
    val location: String? = null,
    val energy: Energy? = null,
    val repeat: Repeat = Repeat.NONE,
    val tags: List<String> = emptyList(),
    val durationMinutes: Int? = null,
    val calendar: String? = null,
)

class QuickParser(private val dayFirst: Boolean = true) {

    private class Work(var text: String) {
        fun take(regex: Regex): MatchResult? {
            val m = regex.find(text) ?: return null
            text = " " + text.removeRange(m.range).replace(Regex("\\s{2,}"), " ").trim() + " "
            return m
        }
    }

    fun parse(input: String, now: LocalDateTime): ParsedEntry {
        val w = Work(" ${input.trim()} ")

        var kind: EntryKind? = null
        w.take(Regex("^\\s*(remind me to|remind me|todo:?|task:?|/r)\\s+", RegexOption.IGNORE_CASE))?.let { kind = EntryKind.REMINDER }
        if (kind == null) w.take(Regex("^\\s*(note:?|/n)\\s+", RegexOption.IGNORE_CASE))?.let { kind = EntryKind.NOTE }
        if (kind == null) w.take(Regex("^\\s*(event:?|/e)\\s+", RegexOption.IGNORE_CASE))?.let { kind = EntryKind.EVENT }
        w.text = " ${w.text} "

        val energy = parseEnergy(w)
        val tags = generateSequence { w.take(Regex("(?<=\\s)#([\\p{L}\\d_-]+)"))?.groupValues?.get(1) }.toList()
        val repeatParse = parseRepeat(w)
        val duration = parseDuration(w)

        var date: LocalDate? = null
        var time: LocalTime? = null
        var endTime: LocalTime? = null
        var relative: LocalDateTime? = null

        parseRelativeTime(w, now)?.let { relative = it }
        if (relative == null) {
            parseRange(w)?.let { (s, e) -> time = s; endTime = e }
            if (time == null) time = parseTime(w)
        }
        date = parseDate(w, now.toLocalDate()) ?: repeatParse.second?.let { nextWeekday(now.toLocalDate(), it, includeToday = true) }
        if (time == null && relative == null) time = parseDayPart(w)

        val location = w.take(Regex("(?:\\s(?:at|@|in)\\s+|\\s@)([^@]+?)\\s*$", RegexOption.IGNORE_CASE))
            ?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }

        val title = w.text.replace(Regex("\\s(on|at|from|for|by)\\s*$", RegexOption.IGNORE_CASE), "")
            .trim().trim(',', '-', ' ')
            .replaceFirstChar { it.uppercase() }

        var start: LocalDateTime? = null
        var allDay = false
        val r = relative
        when {
            r != null -> start = r
            time != null -> {
                val t = time!!
                start = if (date != null) date!!.atTime(t) else {
                    val today = now.toLocalDate().atTime(t)
                    if (today.isAfter(now)) today else today.plusDays(1)
                }
            }
            date != null -> {
                start = date!!.atStartOfDay()
                allDay = true
            }
        }

        val resolvedKind = kind ?: if (start != null) EntryKind.EVENT else EntryKind.REMINDER

        var end: LocalDateTime? = null
        if (start != null && resolvedKind == EntryKind.EVENT) {
            end = when {
                allDay -> start.plusDays(1)
                endTime != null -> start.toLocalDate().atTime(endTime!!).let { if (!it.isAfter(start)) it.plusDays(1) else it }
                else -> start.plusMinutes((duration ?: 60).toLong())
            }
        }

        return ParsedEntry(
            kind = resolvedKind,
            title = title.ifBlank { input.trim() },
            start = start,
            end = end,
            allDay = allDay,
            location = location,
            energy = energy,
            repeat = repeatParse.first,
            tags = tags,
            durationMinutes = duration ?: if (start != null && end != null && !allDay) java.time.Duration.between(start, end).toMinutes().toInt() else null,
        )
    }

    private fun parseEnergy(w: Work): Energy? {
        val m = w.take(Regex("(?<=\\s)(?:!|energy[:=]\\s*)(low|lo|l|medium|med|m|high|hi|h)\\b", RegexOption.IGNORE_CASE))
            ?: w.take(Regex("(🪫|🔋|⚡)"))
            ?: return null
        return when (m.groupValues[1].lowercase()) {
            "low", "lo", "l", "🪫" -> Energy.LOW
            "medium", "med", "m", "🔋" -> Energy.MEDIUM
            else -> Energy.HIGH
        }
    }

    private fun parseRepeat(w: Work): Pair<Repeat, DayOfWeek?> {
        val i = RegexOption.IGNORE_CASE
        w.take(Regex("\\s(every\\s+weekday|weekdays|every\\s+work\\s*day)\\b", i))?.let { return Repeat.WEEKDAYS to null }
        w.take(Regex("\\s(every\\s+day|daily)\\b", i))?.let { return Repeat.DAILY to null }
        w.take(Regex("\\severy\\s+(${WEEKDAY_PATTERN})\\b", i))?.let { return Repeat.WEEKLY to weekday(it.groupValues[1]) }
        w.take(Regex("\\s(every\\s+week|weekly)\\b", i))?.let { return Repeat.WEEKLY to null }
        w.take(Regex("\\s(every\\s+month|monthly)\\b", i))?.let { return Repeat.MONTHLY to null }
        w.take(Regex("\\s(every\\s+year|yearly|annually)\\b", i))?.let { return Repeat.YEARLY to null }
        return Repeat.NONE to null
    }

    private fun parseDuration(w: Work): Int? {
        val m = w.take(Regex("\\sfor\\s+(\\d+(?:[.,]\\d+)?)\\s*(h|hr|hrs|hours?|m|min|mins|minutes?)\\b", RegexOption.IGNORE_CASE)) ?: return null
        val n = m.groupValues[1].replace(',', '.').toDouble()
        return if (m.groupValues[2].lowercase().startsWith("h")) (n * 60).toInt() else n.toInt()
    }

    private fun parseRelativeTime(w: Work, now: LocalDateTime): LocalDateTime? {
        val m = w.take(Regex("\\sin\\s+(\\d+|an?|one)\\s*(minutes?|mins?|m|hours?|hrs?|h)\\b", RegexOption.IGNORE_CASE)) ?: return null
        val n = m.groupValues[1].toLongOrNull() ?: 1L
        return if (m.groupValues[2].lowercase().startsWith("h")) now.plusHours(n) else now.plusMinutes(n)
    }

    private fun parseRange(w: Work): Pair<LocalTime, LocalTime>? {
        val t = TIME_PATTERN
        val m = w.take(Regex("\\s(?:from\\s+)?$t\\s*(?:-|–|to|until)\\s*$t(?=\\s)", RegexOption.IGNORE_CASE)) ?: return null
        val g = m.groupValues
        val endMer = g[8].ifEmpty { null }
        val startMer = g[4].ifEmpty { null } ?: endMer?.takeIf { (g[1].toIntOrNull() ?: 0) <= (g[5].toIntOrNull() ?: 0) }
        val s = toTime(g[1], g[2].ifEmpty { g[3] }, startMer) ?: return null
        val e = toTime(g[5], g[6].ifEmpty { g[7] }, endMer) ?: return null
        return s to e
    }

    private fun parseTime(w: Work): LocalTime? {
        val i = RegexOption.IGNORE_CASE
        w.take(Regex("\\s(?:at\\s+)?(noon|midday)\\b", i))?.let { return LocalTime.NOON }
        w.take(Regex("\\s(?:at\\s+)?midnight\\b", i))?.let { return LocalTime.of(23, 59) }
        w.take(Regex("\\s(?:at\\s+|@\\s*)?(\\d{1,2})(?::(\\d{2})|h(\\d{2})?)?\\s*(am|pm|a\\.m\\.|p\\.m\\.)(?=[\\s,.]|$)", i))?.let {
            return toTime(it.groupValues[1], it.groupValues[2].ifEmpty { it.groupValues[3] }, it.groupValues[4])
        }
        w.take(Regex("\\s(?:at\\s+|@\\s*)?(\\d{1,2})(?::(\\d{2})|h(\\d{2})?)(?=[\\s,.]|$)", i))?.let {
            return toTime(it.groupValues[1], it.groupValues[2].ifEmpty { it.groupValues[3] }, null)
        }
        w.take(Regex("\\sat\\s+(\\d{1,2})(?=[\\s,.]|$)", i))?.let {
            val h = it.groupValues[1].toInt()
            val hour = if (h in 1..7) h + 12 else h
            return if (hour in 0..23) LocalTime.of(hour, 0) else null
        }
        return null
    }

    private fun parseDayPart(w: Work): LocalTime? {
        val m = w.take(Regex("\\s(?:this\\s+|in\\s+the\\s+)?(morning|afternoon|evening|tonight|lunch(?:time)?)\\b", RegexOption.IGNORE_CASE)) ?: return null
        return when (m.groupValues[1].lowercase()) {
            "morning" -> LocalTime.of(9, 0)
            "afternoon" -> LocalTime.of(14, 0)
            "evening" -> LocalTime.of(19, 0)
            "tonight" -> LocalTime.of(20, 0)
            else -> LocalTime.of(12, 30)
        }
    }

    private fun parseDate(w: Work, today: LocalDate): LocalDate? {
        val i = RegexOption.IGNORE_CASE
        w.take(Regex("\\s(?:the\\s+)?day\\s+after\\s+tomorrow\\b", i))?.let { return today.plusDays(2) }
        w.take(Regex("\\s(today|tonight)\\b", i))?.let {
            if (it.groupValues[1].equals("tonight", true)) w.text = "${w.text} tonight"
            return today
        }
        w.take(Regex("\\s(tomorrow|tmrw|tmr|tom)\\b", i))?.let { return today.plusDays(1) }
        w.take(Regex("\\sin\\s+(\\d+|a|one)\\s+(days?|weeks?|months?)\\b", i))?.let {
            val n = it.groupValues[1].toLongOrNull() ?: 1L
            return when (it.groupValues[2].lowercase().first()) {
                'd' -> today.plusDays(n)
                'w' -> today.plusWeeks(n)
                else -> today.plusMonths(n)
            }
        }
        w.take(Regex("\\snext\\s+week\\b", i))?.let { return today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) }
        w.take(Regex("\\s(\\d{4})-(\\d{2})-(\\d{2})\\b"))?.let {
            return runCatching { LocalDate.of(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }.getOrNull()
        }
        w.take(Regex("\\s(?:on\\s+)?(\\d{1,2})[/.](\\d{1,2})(?:[/.](\\d{2,4}))?(?=[\\s,]|$)"))?.let {
            val a = it.groupValues[1].toInt()
            val b = it.groupValues[2].toInt()
            val (day, month) = if (dayFirst) a to b else b to a
            val year = it.groupValues[3].toIntOrNull()?.let { y -> if (y < 100) 2000 + y else y }
            return resolveDayMonth(today, day, month, year)
        }
        val monthRegex = MONTH_PATTERN
        w.take(Regex("\\s(?:on\\s+)?(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?($monthRegex)\\.?(?:\\s+(\\d{4}))?\\b", i))?.let {
            return resolveDayMonth(today, it.groupValues[1].toInt(), month(it.groupValues[2]).value, it.groupValues[3].toIntOrNull())
        }
        w.take(Regex("\\s(?:on\\s+)?($monthRegex)\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s+(\\d{4}))?\\b", i))?.let {
            return resolveDayMonth(today, it.groupValues[2].toInt(), month(it.groupValues[1]).value, it.groupValues[3].toIntOrNull())
        }
        w.take(Regex("\\s(?:on\\s+)?(?:(next|this)\\s+)?($WEEKDAY_PATTERN)\\b", i))?.let {
            val target = weekday(it.groupValues[2])
            val base = nextWeekday(today, target, includeToday = it.groupValues[1].isEmpty() || it.groupValues[1].equals("this", true))
            return base
        }
        w.take(Regex("\\son\\s+the\\s+(\\d{1,2})(?:st|nd|rd|th)\\b", i))?.let {
            val d = it.groupValues[1].toInt()
            return resolveDayMonth(today, d, today.monthValue, null) ?: resolveDayMonth(today.plusMonths(1), d, today.plusMonths(1).monthValue, null)
        }
        return null
    }

    private fun resolveDayMonth(today: LocalDate, day: Int, month: Int, year: Int?): LocalDate? {
        if (year != null) return runCatching { LocalDate.of(year, month, day) }.getOrNull()
        val thisYear = runCatching { LocalDate.of(today.year, month, day) }.getOrNull() ?: return null
        return if (thisYear.isBefore(today)) thisYear.plusYears(1) else thisYear
    }

    private fun nextWeekday(today: LocalDate, dow: DayOfWeek, includeToday: Boolean): LocalDate =
        if (includeToday) today.with(TemporalAdjusters.nextOrSame(dow)) else today.with(TemporalAdjusters.next(dow))

    private fun toTime(h: String, m: String?, meridiem: String?): LocalTime? {
        var hour = h.toIntOrNull() ?: return null
        val minute = m?.takeIf { it.isNotEmpty() }?.toInt() ?: 0
        val mer = meridiem?.lowercase()?.replace(".", "")
        if (mer == "pm" && hour < 12) hour += 12
        if (mer == "am" && hour == 12) hour = 0
        if (hour !in 0..23 || minute !in 0..59) return null
        return LocalTime.of(hour, minute)
    }

    private fun weekday(s: String): DayOfWeek {
        val k = s.lowercase().take(2)
        return when (k) {
            "mo" -> DayOfWeek.MONDAY
            "tu" -> DayOfWeek.TUESDAY
            "we" -> DayOfWeek.WEDNESDAY
            "th" -> DayOfWeek.THURSDAY
            "fr" -> DayOfWeek.FRIDAY
            "sa" -> DayOfWeek.SATURDAY
            else -> DayOfWeek.SUNDAY
        }
    }

    private fun month(s: String): Month = Month.entries.first { it.name.startsWith(s.uppercase().take(3)) }

    companion object {
        private const val WEEKDAY_PATTERN =
            "mon(?:day)?|tue(?:s|sday)?|wed(?:nesday)?|thu(?:rs|rsday)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?"
        private const val MONTH_PATTERN =
            "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t|tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
        private const val TIME_PATTERN = "(\\d{1,2})(?::(\\d{2})|h(\\d{2})?)?\\s*(am|pm)?"
    }
}
