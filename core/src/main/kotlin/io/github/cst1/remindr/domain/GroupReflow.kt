package io.github.cst1.remindr.domain

data class Member(
    val id: Long,
    val span: Span,
    val flex: Flex,
    val limits: Limits = Limits(),
    val group: String? = null,
)

enum class Edit { MOVE, START, END }

data class Plan(
    val placed: Map<Long, Span>,
    val blocker: Long?,
    val refusal: Refusal?,
    val limit: Limit?,
    val lead: Long,
) {
    val ok: Boolean get() = blocker == null
}

data class Reach(val plan: Plan, val delta: Int, val passed: Long?)

data class Carry(val main: Span, val placed: Map<Long, Span>, val blocker: Long?, val refusal: Refusal?) {
    val ok: Boolean get() = blocker == null
}

object GroupReflow {
    private fun Span.shift(by: Int) = Span(start + by, end + by)

    private fun leadOf(members: List<Member>): Member =
        members.filter { it.flex != Flex.ATTACHED }.maxByOrNull { it.span.length } ?: members.maxBy { it.span.length }

    private fun union(spans: Collection<Span>) = Span(spans.minOf { it.start }, spans.maxOf { it.end })

    private fun follow(members: List<Member>, lead: Member, leadSpan: Span): Map<Long, Span> = members.associate { m ->
        m.id to when {
            m.id == lead.id -> leadSpan
            m.span.start >= lead.span.end -> m.span.shift(leadSpan.end - lead.span.end)
            else -> m.span.shift(leadSpan.start - lead.span.start)
        }
    }

    fun groupOf(members: List<Member>, id: Long): List<Member> {
        val m = members.first { it.id == id }
        return m.group?.let { g -> members.filter { it.group == g } } ?: listOf(m)
    }

    fun plan(members: List<Member>, held: Long, edit: Edit, delta: Int, dayStart: Int = 0, dayEnd: Int = Reflow.DAY): Plan {
        val heldMember = members.first { it.id == held }
        val own = groupOf(members, held)
        val lead = if (own.size > 1) leadOf(own) else heldMember
        if (heldMember.flex == Flex.ATTACHED && heldMember.id != lead.id && edit != Edit.MOVE) {
            return Plan(follow(own, lead, lead.span), held, Refusal.ATTACHED, null, lead.id)
        }
        val leadSlot = Slot(lead.id, lead.span, if (lead.flex == Flex.ATTACHED) Flex.FREE else lead.flex, lead.limits)
        val raw = when (edit) {
            Edit.MOVE -> lead.span.shift(delta)
            Edit.START -> Span(lead.span.start + delta, lead.span.end)
            Edit.END -> Span(lead.span.start, lead.span.end + delta)
        }
        val (leadSpan, limit) = Reflow.clamp(leadSlot, raw, moving = edit == Edit.MOVE, dayStart = dayStart, dayEnd = dayEnd)
        val ownSpans = follow(own, lead, leadSpan)
        val target = union(ownSpans.values)

        val ownIds = own.map { it.id }.toSet()
        val composites = HashMap<Long, List<Member>>()
        val slots = mutableListOf<Slot>()
        members.filter { it.id !in ownIds }.groupBy { it.group ?: "#${it.id}" }.values.forEach { g ->
            val l = if (g.size > 1) leadOf(g) else g.single()
            composites[l.id] = g
            if (g.size == 1) {
                slots += Slot(l.id, l.span, if (l.flex == Flex.ATTACHED) Flex.FREE else l.flex, l.limits)
            } else {
                val u = union(g.map { it.span })
                val window = l.limits.window?.let { w -> Span(w.start - (l.span.start - u.start), w.end + (u.end - l.span.end)) }
                val flex = when (l.flex) {
                    Flex.FIXED -> Flex.FIXED
                    else -> Flex.FREE
                }
                slots += Slot(l.id, u, flex, Limits(window = window, maxShift = l.limits.maxShift))
            }
        }
        slots += Slot(lead.id, union(own.map { it.span }), leadSlot.flex)
        val r = Reflow.apply(slots, lead.id, target, dayStart, dayEnd)
        if (!r.ok) return Plan(ownSpans, r.blocker, r.refusal, limit, lead.id)
        val placed = LinkedHashMap<Long, Span>()
        placed.putAll(ownSpans)
        r.placed.forEach { (id, span) ->
            if (id == lead.id) return@forEach
            val g = composites[id] ?: return@forEach
            if (g.size == 1) {
                placed[id] = span
            } else {
                val by = span.start - union(g.map { it.span }).start
                g.forEach { placed[it.id] = it.span.shift(by) }
            }
        }
        return Plan(placed, null, null, limit, lead.id)
    }

    fun reach(members: List<Member>, held: Long, edit: Edit, delta: Int, dayStart: Int = 0, dayEnd: Int = Reflow.DAY): Reach {
        val p = plan(members, held, edit, delta, dayStart, dayEnd)
        if (p.ok || edit != Edit.MOVE || delta == 0 || p.refusal == Refusal.ATTACHED) return Reach(p, delta, null)
        val dir = if (delta > 0) 1 else -1
        var last = p.placed[p.lead]
        var k = Reflow.STEP
        while (k <= dayEnd - dayStart) {
            val q = plan(members, held, edit, delta + dir * k, dayStart, dayEnd)
            if (q.ok) return Reach(q, delta + dir * k, p.blocker)
            if (q.placed[q.lead] == last) break
            last = q.placed[q.lead]
            k += Reflow.STEP
        }
        return Reach(p, delta, null)
    }

    fun carry(main: Member, legs: List<Member>, others: List<Member>, edit: Edit, delta: Int, dayStart: Int = 0, dayEnd: Int = Reflow.DAY, overlap: Boolean = false): Carry {
        val was = main.span
        val now = when (edit) {
            Edit.MOVE -> was.shift(delta)
            Edit.START -> Span(minOf(was.start + delta, was.end - Reflow.MIN_LENGTH), was.end)
            Edit.END -> Span(was.start, maxOf(was.end + delta, was.start + Reflow.MIN_LENGTH))
        }
        val legSpans = legs.associate { l -> l.id to l.span.shift(if (l.span.start < was.start) now.start - was.start else now.end - was.end) }
        if ((legSpans.values + now).any { it.start < dayStart || it.end > dayEnd }) return Carry(now, legSpans, main.id, Refusal.OUT_OF_DAY)
        val current = others.associate { it.id to it.span }.toMutableMap()
        if (!overlap) {
            val placedLegs = mutableListOf<Span>()
            legs.sortedBy { legSpans.getValue(it.id).start }.forEach { leg ->
                val target = legSpans.getValue(leg.id)
                val members = others.map { it.copy(span = current.getValue(it.id)) } +
                    Member(leg.id, leg.span, Flex.FREE) +
                    placedLegs.mapIndexed { k, w -> Member(Long.MIN_VALUE + k, w, Flex.FIXED) }
                val p = plan(members, leg.id, Edit.MOVE, target.start - leg.span.start, dayStart, dayEnd)
                if (!p.ok) return Carry(now, legSpans, p.blocker?.takeIf { b -> others.any { it.id == b } } ?: main.id, p.refusal)
                p.placed.forEach { (id, span) -> if (id in current) current[id] = span }
                placedLegs += target
            }
        }
        val moved = current.filter { (id, span) -> others.first { it.id == id }.span != span }
        return Carry(now, legSpans + moved, null, null)
    }
}
