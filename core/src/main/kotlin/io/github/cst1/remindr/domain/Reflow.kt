package io.github.cst1.remindr.domain

data class Span(val start: Int, val end: Int) {
    val length: Int get() = end - start
    fun overlaps(o: Span) = start < o.end && o.start < end
}

data class Slot(val id: Long, val span: Span, val movable: Boolean)

data class ReflowResult(val placed: Map<Long, Span>, val blocker: Long?) {
    val ok: Boolean get() = blocker == null
}

object Reflow {
    const val DAY = 24 * 60
    const val STEP = 15
    const val MIN_LENGTH = 15

    fun snap(minutes: Double, step: Int = STEP): Int = Math.floorDiv(Math.round(minutes).toInt() + step / 2, step) * step

    fun apply(slots: List<Slot>, id: Long, target: Span, dayStart: Int = 0, dayEnd: Int = DAY): ReflowResult {
        if (target.start < dayStart || target.end > dayEnd || target.length < MIN_LENGTH) return ReflowResult(emptyMap(), id)
        val walls = slots.filter { !it.movable && it.id != id }
        walls.firstOrNull { it.span.overlaps(target) }?.let { return ReflowResult(emptyMap(), it.id) }
        val placed = linkedMapOf(id to target)
        val others = slots.filter { it.movable && it.id != id }
        val mid = target.start + target.end

        var cursor = target.end
        for (x in others.filter { it.span.start + it.span.end >= mid }.sortedWith(compareBy({ it.span.start }, { it.span.end }))) {
            if (x.span.start >= cursor) break
            var s = cursor
            while (true) {
                val wall = walls.firstOrNull { it.span.overlaps(Span(s, s + x.span.length)) } ?: break
                s = wall.span.end
            }
            if (s + x.span.length > dayEnd) return ReflowResult(placed, x.id)
            placed[x.id] = Span(s, s + x.span.length)
            cursor = s + x.span.length
        }

        cursor = target.start
        for (x in others.filter { it.span.start + it.span.end < mid }.sortedWith(compareByDescending<Slot> { it.span.end }.thenByDescending { it.span.start })) {
            if (x.span.end <= cursor) break
            var e = cursor
            while (true) {
                val wall = walls.firstOrNull { it.span.overlaps(Span(e - x.span.length, e)) } ?: break
                e = wall.span.start
            }
            if (e - x.span.length < dayStart) return ReflowResult(placed, x.id)
            placed[x.id] = Span(e - x.span.length, e)
            cursor = e - x.span.length
        }
        return ReflowResult(placed, null)
    }
}
