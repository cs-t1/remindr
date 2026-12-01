package io.github.cst1.remindr.desktop.caldav

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class IcsEvent(
    val uid: String,
    val summary: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    val location: String?,
    val description: String?,
    val recurring: Boolean,
)

object Ics {
    data class Prop(val name: String, val params: Map<String, String>, val value: String)

    private val utc = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
    private val local = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val date = DateTimeFormatter.ofPattern("yyyyMMdd")

    fun unfold(text: String): List<String> {
        val out = mutableListOf<String>()
        text.replace("\r\n", "\n").replace('\r', '\n').split('\n').forEach { line ->
            if ((line.startsWith(" ") || line.startsWith("\t")) && out.isNotEmpty()) {
                out[out.lastIndex] = out.last() + line.substring(1)
            } else if (line.isNotEmpty()) {
                out += line
            }
        }
        return out
    }

    fun prop(line: String): Prop? {
        var quoted = false
        var colon = -1
        for (i in line.indices) {
            when (line[i]) {
                '"' -> quoted = !quoted
                ':' -> if (!quoted) { colon = i; break }
            }
        }
        if (colon <= 0) return null
        val head = line.substring(0, colon)
        val parts = splitParams(head)
        val params = parts.drop(1).mapNotNull { p ->
            val eq = p.indexOf('=')
            if (eq <= 0) null else p.substring(0, eq).uppercase() to p.substring(eq + 1).trim('"')
        }.toMap()
        return Prop(parts.first().uppercase(), params, line.substring(colon + 1))
    }

    private fun splitParams(head: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quoted = false
        head.forEach { ch ->
            when {
                ch == '"' -> { quoted = !quoted; cur.append(ch) }
                ch == ';' && !quoted -> { out += cur.toString(); cur.clear() }
                else -> cur.append(ch)
            }
        }
        out += cur.toString()
        return out
    }

    fun unescape(v: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < v.length) {
            val ch = v[i]
            if (ch == '\\' && i + 1 < v.length) {
                when (val n = v[i + 1]) {
                    'n', 'N' -> sb.append('\n')
                    else -> sb.append(n)
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }

    fun escape(v: String): String = v.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\\n").replace("\n", "\\n")

    fun time(p: Prop, zone: ZoneId): Pair<LocalDateTime, Boolean>? {
        val v = p.value.trim()
        return runCatching {
            when {
                p.params["VALUE"] == "DATE" || v.length == 8 -> LocalDate.parse(v, date).atStartOfDay() to true
                v.endsWith("Z") -> LocalDateTime.parse(v, utc).atOffset(ZoneOffset.UTC).atZoneSameInstant(zone).toLocalDateTime() to false
                p.params["TZID"] != null -> {
                    val tz = runCatching { ZoneId.of(p.params.getValue("TZID")) }.getOrDefault(zone)
                    LocalDateTime.parse(v, local).atZone(tz).withZoneSameInstant(zone).toLocalDateTime() to false
                }
                else -> LocalDateTime.parse(v, local) to false
            }
        }.getOrNull()
    }

    fun duration(v: String): Duration? = runCatching {
        val weeks = Regex("^([+-])?P(\\d+)W$").find(v.trim())
        if (weeks != null) {
            val d = Duration.ofDays(weeks.groupValues[2].toLong() * 7)
            if (weeks.groupValues[1] == "-") d.negated() else d
        } else {
            Duration.parse(v.trim())
        }
    }.getOrNull()

    fun events(text: String, zone: ZoneId): List<IcsEvent> {
        val out = mutableListOf<IcsEvent>()
        var depth = 0
        var inEvent = false
        var props = mutableListOf<Prop>()
        unfold(text).forEach { line ->
            val p = prop(line) ?: return@forEach
            when {
                p.name == "BEGIN" && p.value.equals("VEVENT", true) && depth == 0 -> { inEvent = true; props = mutableListOf() }
                p.name == "BEGIN" && inEvent -> depth++
                p.name == "END" && inEvent && depth > 0 -> depth--
                p.name == "END" && p.value.equals("VEVENT", true) && inEvent -> {
                    inEvent = false
                    build(props, zone)?.let { out += it }
                }
                inEvent && depth == 0 -> props += p
            }
        }
        return out
    }

    private fun build(props: List<Prop>, zone: ZoneId): IcsEvent? {
        fun first(name: String) = props.firstOrNull { it.name == name }
        val (start, allDay) = first("DTSTART")?.let { time(it, zone) } ?: return null
        val end = first("DTEND")?.let { time(it, zone)?.first }
            ?: first("DURATION")?.let { duration(it.value) }?.let { start.plus(it) }
            ?: if (allDay) start.plusDays(1) else start
        return IcsEvent(
            uid = first("UID")?.value ?: "",
            summary = first("SUMMARY")?.value?.let(::unescape)?.ifBlank { null } ?: "(no title)",
            start = start,
            end = if (end.isBefore(start)) start else end,
            allDay = allDay,
            location = first("LOCATION")?.value?.let(::unescape)?.ifBlank { null },
            description = first("DESCRIPTION")?.value?.let(::unescape)?.ifBlank { null },
            recurring = props.any { it.name == "RRULE" || it.name == "RECURRENCE-ID" || it.name == "RDATE" },
        )
    }

    fun stamp(t: Instant): String = utc.format(t.atOffset(ZoneOffset.UTC))

    fun create(
        uid: String,
        summary: String,
        start: LocalDateTime,
        end: LocalDateTime,
        allDay: Boolean,
        zone: ZoneId,
        location: String? = null,
        description: String? = null,
        rrule: String? = null,
        now: Instant = Instant.now(),
    ): String {
        val lines = buildList {
            add("BEGIN:VCALENDAR")
            add("VERSION:2.0")
            add("PRODID:-//remindr//desktop//EN")
            add("BEGIN:VEVENT")
            add("UID:$uid")
            add("DTSTAMP:${stamp(now)}")
            if (allDay) {
                add("DTSTART;VALUE=DATE:${date.format(start.toLocalDate())}")
                add("DTEND;VALUE=DATE:${date.format(maxOf(end.toLocalDate(), start.toLocalDate().plusDays(1)))}")
            } else {
                add("DTSTART:${stamp(start.atZone(zone).toInstant())}")
                add("DTEND:${stamp(end.atZone(zone).toInstant())}")
            }
            rrule?.let { add("RRULE:$it") }
            add("SUMMARY:${escape(summary)}")
            location?.takeIf { it.isNotBlank() }?.let { add("LOCATION:${escape(it)}") }
            description?.takeIf { it.isNotBlank() }?.let { add("DESCRIPTION:${escape(it)}") }
            add("END:VEVENT")
            add("END:VCALENDAR")
        }
        return lines.joinToString("") { fold(it) + "\r\n" }
    }

    fun retime(raw: String, start: LocalDateTime, end: LocalDateTime, zone: ZoneId, now: Instant = Instant.now()): String {
        val out = mutableListOf<String>()
        var inEvent = false
        var depth = 0
        unfold(raw).forEach { line ->
            val p = prop(line)
            when {
                p?.name == "BEGIN" && p.value.equals("VEVENT", true) && !inEvent -> { inEvent = true; out += line }
                p?.name == "BEGIN" && inEvent -> { depth++; out += line }
                p?.name == "END" && inEvent && depth > 0 -> { depth--; out += line }
                p?.name == "END" && p.value.equals("VEVENT", true) && inEvent -> { inEvent = false; out += line }
                inEvent && depth == 0 && p?.name == "DTSTART" -> out += "DTSTART:${stamp(start.atZone(zone).toInstant())}"
                inEvent && depth == 0 && p?.name == "DTEND" -> out += "DTEND:${stamp(end.atZone(zone).toInstant())}"
                inEvent && depth == 0 && p?.name == "DURATION" -> out += "DTEND:${stamp(end.atZone(zone).toInstant())}"
                inEvent && depth == 0 && p?.name == "DTSTAMP" -> out += "DTSTAMP:${stamp(now)}"
                inEvent && depth == 0 && p?.name == "SEQUENCE" -> out += "SEQUENCE:${(p.value.trim().toIntOrNull() ?: 0) + 1}"
                else -> out += line
            }
        }
        return out.joinToString("") { fold(it) + "\r\n" }
    }

    fun fold(line: String): String {
        val bytes = line.toByteArray(Charsets.UTF_8)
        if (bytes.size <= 75) return line
        val sb = StringBuilder()
        var count = 0
        var limit = 75
        line.forEach { ch ->
            val size = ch.toString().toByteArray(Charsets.UTF_8).size
            if (count + size > limit) {
                sb.append("\r\n ")
                count = 0
                limit = 74
            }
            sb.append(ch)
            count += size
        }
        return sb.toString()
    }
}
