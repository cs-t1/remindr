package io.github.cst1.remindr.domain

data class Span(val start: Int, val end: Int) {
    val length: Int get() = end - start
    fun overlaps(o: Span) = start < o.end && o.start < end
}

enum class Flex { FIXED, FLEXIBLE, FREE, BACKGROUND, ATTACHED }

data class Limits(val window: Span? = null, val maxShift: Int? = null, val minLength: Int = Reflow.MIN_LENGTH)

data class Slot(val id: Long, val span: Span, val flex: Flex, val limits: Limits = Limits()) {
    constructor(id: Long, span: Span, movable: Boolean) : this(id, span, if (movable) Flex.FREE else Flex.FIXED)

    val movable: Boolean get() = flex != Flex.FIXED
}

enum class Refusal { WALL, OUT_OF_DAY, WINDOW, DRIFT, ATTACHED }

enum class Limit { DAY, WINDOW_START, WINDOW_END, DRIFT, MIN_LENGTH }

data class ReflowResult(val placed: Map<Long, Span>, val blocker: Long?, val refusal: Refusal? = null) {
    val ok: Boolean get() = blocker == null
}

object Reflow {
    const val DAY = 24 * 60
    const val STEP = 15
    const val MIN_LENGTH = 15

    fun snap(minutes: Double, step: Int = STEP): Int = Math.floorDiv(Math.round(minutes).toInt() + step / 2, step) * step

    fun clamp(slot: Slot, target: Span, moving: Boolean, dayStart: Int = 0, dayEnd: Int = DAY): Pair<Span, Limit?> {
        var s = target.start
        var e = target.end
        var hit: Limit? = null
        val l = slot.limits
        val min = maxOf(MIN_LENGTH, if (slot.flex == Flex.FLEXIBLE) l.minLength else MIN_LENGTH)
        if (!moving && e - s < min) {
            if (s != slot.span.start) s = e - min else e = s + min
            hit = Limit.MIN_LENGTH
        }
        val bounds = listOfNotNull(
            Triple(dayStart, dayEnd, Limit.DAY),
            l.window?.let { Triple(it.start, it.end, null) },
            l.maxShift?.let { Triple(slot.span.start - it, slot.span.end + it, Limit.DRIFT) },
        )
        for ((lo, hi, kind) in bounds) {
            if (s < lo) {
                if (moving) e += lo - s
                s = lo
                hit = kind ?: Limit.WINDOW_START
            }
            if (e > hi) {
                if (moving) s -= e - hi
                e = hi
                hit = kind ?: Limit.WINDOW_END
            }
        }
        if (e - s < MIN_LENGTH) return slot.span to hit
        return Span(s, e) to hit
    }

    private fun fits(x: Slot, span: Span): Refusal? {
        val l = x.limits
        if (l.window != null && (span.start < l.window.start || span.end > l.window.end)) return Refusal.WINDOW
        if (l.maxShift != null && (span.start < x.span.start - l.maxShift || span.end > x.span.end + l.maxShift)) return Refusal.DRIFT
        return null
    }

    fun apply(slots: List<Slot>, id: Long, target: Span, dayStart: Int = 0, dayEnd: Int = DAY): ReflowResult {
        if (target.start < dayStart || target.end > dayEnd || target.length < MIN_LENGTH) return ReflowResult(emptyMap(), id, Refusal.OUT_OF_DAY)
        val walls = slots.filter { !it.movable && it.id != id }
        walls.firstOrNull { it.span.overlaps(target) }?.let { return ReflowResult(emptyMap(), it.id, Refusal.WALL) }
        val placed = linkedMapOf(id to target)
        val others = slots.filter { it.movable && it.id != id }
        val mid = target.start + target.end

        var cursor = target.end
        for (x in others.filter { it.span.start + it.span.end >= mid }.sortedWith(compareBy({ it.span.start }, { it.span.end }))) {
            if (x.span.start >= cursor) break
            val min = x.limits.minLength.coerceAtLeast(MIN_LENGTH)
            val span = if (x.flex == Flex.FLEXIBLE && x.span.end - cursor >= min) {
                Span(cursor, x.span.end)
            } else {
                val len = if (x.flex == Flex.FLEXIBLE) min.coerceAtMost(x.span.length) else x.span.length
                var s = cursor
                while (true) {
                    val wall = walls.firstOrNull { it.span.overlaps(Span(s, s + len)) } ?: break
                    s = wall.span.end
                }
                Span(s, s + len)
            }
            if (span.end > dayEnd) return ReflowResult(placed, x.id, Refusal.OUT_OF_DAY)
            fits(x, span)?.let { return ReflowResult(placed, x.id, it) }
            placed[x.id] = span
            cursor = span.end
        }

        cursor = target.start
        for (x in others.filter { it.span.start + it.span.end < mid }.sortedWith(compareByDescending<Slot> { it.span.end }.thenByDescending { it.span.start })) {
            if (x.span.end <= cursor) break
            val min = x.limits.minLength.coerceAtLeast(MIN_LENGTH)
            val span = if (x.flex == Flex.FLEXIBLE && cursor - x.span.start >= min) {
                Span(x.span.start, cursor)
            } else {
                val len = if (x.flex == Flex.FLEXIBLE) min.coerceAtMost(x.span.length) else x.span.length
                var e = cursor
                while (true) {
                    val wall = walls.firstOrNull { it.span.overlaps(Span(e - len, e)) } ?: break
                    e = wall.span.start
                }
                Span(e - len, e)
            }
            if (span.start < dayStart) return ReflowResult(placed, x.id, Refusal.OUT_OF_DAY)
            fits(x, span)?.let { return ReflowResult(placed, x.id, it) }
            placed[x.id] = span
            cursor = span.start
        }
        return ReflowResult(placed, null)
    }
}
