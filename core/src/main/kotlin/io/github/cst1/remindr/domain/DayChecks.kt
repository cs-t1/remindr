package io.github.cst1.remindr.domain

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class Block(val title: String, val start: LocalDateTime, val end: LocalDateTime, val energy: Energy? = null)

data class FreeGap(val since: LocalDateTime?, val until: LocalDateTime, val next: Block) {
    fun minutesLeft(now: LocalDateTime): Long = Duration.between(now, until).toMinutes().coerceAtLeast(0)
    fun elapsed(now: LocalDateTime): Float {
        val from = since ?: return 0f
        val total = Duration.between(from, until).toMinutes().coerceAtLeast(1)
        return (Duration.between(from, now).toMinutes().toFloat() / total).coerceIn(0f, 1f)
    }
}

object DayChecks {
    private val hm = DateTimeFormatter.ofPattern("HH:mm")

    fun freeGap(blocks: List<Block>, now: LocalDateTime): FreeGap? {
        val sorted = blocks.filter { it.end.isAfter(it.start) }.sortedBy { it.start }
        if (sorted.any { !it.start.isAfter(now) && it.end.isAfter(now) }) return null
        val next = sorted.firstOrNull { it.start.isAfter(now) && it.start.toLocalDate() == now.toLocalDate() } ?: return null
        val since = sorted.filter { !it.end.isAfter(now) && it.end.toLocalDate() == now.toLocalDate() }.maxOfOrNull { it.end }
            ?: minOf(now.toLocalDate().atTime(7, 0), now)
        return FreeGap(since, next.start, next)
    }

    fun gaps(blocks: List<Block>, minMinutes: Long = 20): List<Pair<Block, Long>> {
        val sorted = blocks.filter { it.end.isAfter(it.start) }.sortedBy { it.start }
        val out = mutableListOf<Pair<Block, Long>>()
        var lastEnd: LocalDateTime? = null
        for (b in sorted) {
            val le = lastEnd
            if (le != null && le.toLocalDate() == b.start.toLocalDate()) {
                val gap = Duration.between(le, b.start).toMinutes()
                if (gap >= minMinutes) out += b to gap
            }
            lastEnd = if (le == null || b.end.isAfter(le)) b.end else le
        }
        return out
    }

    fun overload(
        day: LocalDate,
        blocks: List<Block>,
        curve: EnergyCurve,
        lastSleep: Sleep?,
        maxHours: Double = 6.0,
    ): List<String> {
        val today = blocks.filter { it.start.toLocalDate() == day && it.end.isAfter(it.start) }.sortedBy { it.start }
        if (today.isEmpty()) return emptyList()
        val out = mutableListOf<String>()

        val booked = mergedMinutes(today) / 60.0
        if (booked > maxHours) out += "%.1f h booked today, more than your %.0f h comfort limit".format(java.util.Locale.ROOT, booked, maxHours)

        val lunchFrom = day.atTime(11, 30)
        val lunchTo = day.atTime(14, 30)
        if (today.any { it.start < lunchTo && it.end > lunchFrom } && !hasFreeWindow(today, lunchFrom, lunchTo, 30)) {
            out += "No 30-minute lunch break between 11:30 and 14:30"
        }

        var runStart: LocalDateTime? = null
        var runEnd: LocalDateTime? = null
        var flagged = false
        for (b in today) {
            val re = runEnd
            if (re != null && Duration.between(re, b.start).toMinutes() < 10) {
                if (b.end.isAfter(re)) runEnd = b.end
            } else {
                runStart = b.start
                runEnd = b.end
            }
            val rs = runStart!!
            if (!flagged && Duration.between(rs, runEnd).toMinutes() >= 180) {
                out += "3 h or more back-to-back from ${rs.format(hm)} with no 10-minute break"
                flagged = true
            }
        }

        val shortNight = lastSleep != null && lastSleep.hours < 6.5
        val lastEnd = today.maxOf { it.end }
        if (shortNight && lastEnd.toLocalTime() > LocalTime.of(21, 30)) {
            out += "Late finish (${lastEnd.format(hm)}) after a %.1f h night".format(java.util.Locale.ROOT, lastSleep!!.hours)
        }

        today.filter { it.energy == Energy.HIGH && curve.at(it.start.hour) < 1.7 }.take(2).forEach {
            out += "${it.title} at ${it.start.format(hm)} sits in your energy dip"
        }
        return out
    }

    private fun mergedMinutes(blocks: List<Block>): Long {
        var total = 0L
        var curStart: LocalDateTime? = null
        var curEnd: LocalDateTime? = null
        for (b in blocks.sortedBy { it.start }) {
            val ce = curEnd
            if (ce == null || b.start.isAfter(ce)) {
                if (curStart != null && ce != null) total += Duration.between(curStart, ce).toMinutes()
                curStart = b.start
                curEnd = b.end
            } else if (b.end.isAfter(ce)) {
                curEnd = b.end
            }
        }
        if (curStart != null && curEnd != null) total += Duration.between(curStart, curEnd).toMinutes()
        return total
    }

    private fun hasFreeWindow(blocks: List<Block>, from: LocalDateTime, to: LocalDateTime, minutes: Long): Boolean {
        var cursor = from
        for (b in blocks.sortedBy { it.start }) {
            if (b.end <= cursor) continue
            if (b.start >= to) break
            if (Duration.between(cursor, minOf(b.start, to)).toMinutes() >= minutes) return true
            if (b.end > cursor) cursor = b.end
        }
        return Duration.between(cursor, to).toMinutes() >= minutes
    }
}
