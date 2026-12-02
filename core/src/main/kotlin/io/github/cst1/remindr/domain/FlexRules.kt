package io.github.cst1.remindr.domain

import java.time.LocalDate
import java.time.LocalDateTime

data class GroupTag(val id: String, val secondary: Boolean)

object GroupMarker {
    private val regex = Regex("^\\[group: ([a-z0-9][a-z0-9-]{0,40})( secondary)?\\]\\s*\\n?", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    fun read(description: String?): GroupTag? = description?.let { regex.find(it) }?.let { GroupTag(it.groupValues[1].lowercase(), it.groupValues[2].isNotEmpty()) }

    fun write(description: String?, tag: GroupTag?): String {
        val stripped = description?.replace(regex, "")?.trim().orEmpty()
        if (tag == null) return stripped
        val marker = "[group: ${tag.id}${if (tag.secondary) " secondary" else ""}]"
        return if (stripped.isEmpty()) marker else "$marker\n$stripped"
    }

    fun newId(): String = "g" + (1..6).map { "abcdefghjkmnpqrstuvwxyz23456789".random() }.joinToString("")
}

object FlexMarker {
    private val regex = Regex("^\\[flex: (fixed|flexible|free|background)\\]\\s*\\n?", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    fun read(description: String?): Flex? = description?.let { regex.find(it) }?.groupValues?.get(1)?.let { Flex.valueOf(it.uppercase()) }

    fun write(description: String?, flex: Flex?): String {
        val stripped = description?.replace(regex, "")?.trim().orEmpty()
        if (flex == null) return stripped
        val marker = "[flex: ${flex.name.lowercase()}]"
        return if (stripped.isEmpty()) marker else "$marker\n$stripped"
    }
}

data class FlexRule(val flex: Flex, val limits: Limits, val why: String, val locked: Boolean = false)

object FlexRules {
    private data class TitleRule(val pattern: Regex, val what: String, val window: Span, val minLength: Int)

    private fun t(h: Int, m: Int = 0) = h * 60 + m
    private fun rx(s: String) = Regex(s, RegexOption.IGNORE_CASE)

    private val titles = listOf(
        TitleRule(rx("""breakfast|petit[- ]?d[ée]j"""), "a meal", Span(t(6), t(10, 30)), 15),
        TitleRule(rx("""lunch|d[ée]jeuner|\bd[ée]j\b"""), "a meal", Span(t(11, 30), t(14, 30)), 30),
        TitleRule(rx("""dinner|d[îi]ner|souper"""), "a meal", Span(t(18, 30), t(21, 30)), 30),
        TitleRule(rx("""\bnap\b|sieste"""), "a nap", Span(t(12), t(17)), 15),
        TitleRule(rx("""sleep|bedtime|\bbed\b|coucher|dodo|wind[- ]?down"""), "sleep", Span(t(20, 30), Reflow.DAY + t(12)), 15),
    )

    private val clock = { m: Int -> "%02d:%02d".format(m / 60 % 24, m % 60) }

    fun isBackground(description: String?): Boolean = FlexMarker.read(description) == Flex.BACKGROUND

    fun describe(rule: FlexRule): String = when (rule.flex) {
        Flex.FIXED -> "Fixed: ${rule.why}"
        Flex.FREE -> "Free: ${rule.why}"
        Flex.BACKGROUND -> "Background: ${rule.why}"
        Flex.ATTACHED -> "Attached: ${rule.why}"
        Flex.FLEXIBLE -> buildString {
            append("Flexible")
            rule.limits.window?.let { append(" between ${clock(it.start)} and ${clock(it.end)}") }
            rule.limits.maxShift?.let { append(", within ${if (it % 60 == 0) "${it / 60} h" else "$it min"} of its time") }
            append(", at least ${rule.limits.minLength} min")
            append(" (${rule.why})")
        }
    }

    fun classify(
        title: String,
        description: String?,
        start: LocalDateTime,
        end: LocalDateTime,
        day: LocalDate,
        now: LocalDateTime,
        recurring: Boolean,
        withPeople: Boolean,
        call: Boolean,
        readOnly: Boolean,
        canSplit: Boolean = true,
        overnight: Boolean = false,
    ): FlexRule {
        if (isBackground(description)) return FlexRule(Flex.BACKGROUND, Limits(), "it's tagged background, so other blocks can sit on top of it")
        if (readOnly) return FlexRule(Flex.FIXED, Limits(), "it's in a read-only calendar", locked = true)
        if (withPeople) return FlexRule(Flex.FIXED, Limits(), "it involves other people", locked = true)
        if (recurring && !canSplit) return FlexRule(Flex.FIXED, Limits(), "it repeats in a calendar that isn't synced, where one day can't be moved on its own", locked = true)
        if (start.toLocalDate() != day) return FlexRule(Flex.FIXED, Limits(), "it started the day before", locked = true)
        if (end.isAfter(day.plusDays(1).atStartOfDay()) && (!overnight || !end.isBefore(start.plusDays(1)))) return FlexRule(Flex.FIXED, Limits(), "it spans more than this day", locked = true)
        if (GroupMarker.read(description)?.secondary == true) return FlexRule(Flex.ATTACHED, Limits(), "it's part of a group and moves with its main block")
        val length = java.time.Duration.between(start, end).toMinutes().toInt()
        val byTitle = titles.firstOrNull { it.pattern.containsMatchIn(title) }
        val titleLimits = byTitle?.let { Limits(window = it.window, minLength = minOf(it.minLength, length).coerceAtLeast(Reflow.MIN_LENGTH)) }
        val flexibleLimits = titleLimits ?: Limits(maxShift = 60, minLength = (length / 2 / Reflow.STEP * Reflow.STEP).coerceIn(Reflow.MIN_LENGTH, length.coerceAtLeast(Reflow.MIN_LENGTH)))
        when (FlexMarker.read(description)) {
            Flex.FIXED -> return FlexRule(Flex.FIXED, Limits(), "you marked it fixed")
            Flex.FLEXIBLE -> return FlexRule(Flex.FLEXIBLE, flexibleLimits, "you marked it flexible")
            Flex.FREE -> return FlexRule(Flex.FREE, Limits(), "you marked it free")
            Flex.BACKGROUND, Flex.ATTACHED, null -> {}
        }
        if (!end.isAfter(now)) return FlexRule(Flex.FIXED, Limits(), "it already happened")
        if (!start.isAfter(now)) return FlexRule(Flex.FIXED, Limits(), "it's happening now")
        if (byTitle != null) return FlexRule(Flex.FLEXIBLE, titleLimits!!, "it's ${byTitle.what}")
        if (call) return FlexRule(Flex.FIXED, Limits(), "it's a call")
        if (recurring) return FlexRule(Flex.FIXED, Limits(), "it repeats")
        return FlexRule(Flex.FREE, Limits(), "goes wherever there's room")
    }
}
