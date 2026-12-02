package io.github.cst1.remindr.domain

data class RoutineStep(val title: String, val minutes: Int)

data class Routine(val name: String, val steps: List<RoutineStep>, val afterWake: Boolean = false) {
    val minutes: Int get() = steps.sumOf { it.minutes }

    fun serialize(): String =
        listOf(clean(name), afterWake.toString(), steps.joinToString(";") { "${clean(it.title)}~${it.minutes}" }).joinToString("|")

    companion object {
        val DEFAULTS = listOf(
            Routine(
                "Morning",
                listOf(
                    RoutineStep("Glass of water", 1),
                    RoutineStep("Stretch", 10),
                    RoutineStep("Coffee", 10),
                    RoutineStep("Shower", 10),
                    RoutineStep("Get dressed", 5),
                    RoutineStep("Pack your bag", 5),
                ),
                afterWake = true,
            ),
            Routine(
                "Evening wind-down",
                listOf(
                    RoutineStep("Tidy one thing", 5),
                    RoutineStep("Lay out tomorrow's clothes", 5),
                    RoutineStep("Phone on charge, away from bed", 1),
                    RoutineStep("Brush teeth", 3),
                    RoutineStep("Read", 15),
                ),
            ),
        )

        private fun clean(s: String) = s.replace('|', '/').replace(';', ',').replace('~', '-').replace('\n', ' ').trim()

        fun parse(line: String): Routine? {
            val p = line.split('|')
            if (p.size < 3) return null
            val steps = p[2].split(';').mapNotNull { s ->
                val i = s.lastIndexOf('~')
                if (i <= 0) return@mapNotNull null
                val minutes = s.substring(i + 1).toIntOrNull() ?: return@mapNotNull null
                RoutineStep(s.substring(0, i).ifBlank { return@mapNotNull null }, minutes.coerceIn(1, 240))
            }
            if (steps.isEmpty()) return null
            return Routine(p[0].ifBlank { return null }, steps, p[1].toBoolean())
        }
    }
}

data class RoutineRun(
    val routine: Routine,
    val startedAt: Long,
    val stepStartedAt: Long,
    val extraMs: Long = 0,
    val done: Set<Int> = emptySet(),
    val skipped: Set<Int> = emptySet(),
) {
    val current: Int? get() = routine.steps.indices.firstOrNull { it !in done && it !in skipped }
    val finished: Boolean get() = current == null

    fun stepEnd(): Long? = current?.let { stepStartedAt + routine.steps[it].minutes * MINUTE + extraMs }

    fun finishAt(now: Long): Long {
        val i = current ?: return now
        val rest = routine.steps.indices.filter { it > i && it !in done && it !in skipped }.sumOf { routine.steps[it].minutes } * MINUTE
        return maxOf(now, stepEnd()!!) + rest
    }

    fun toggle(i: Int, now: Long): RoutineRun {
        if (i !in routine.steps.indices) return this
        val before = current
        val next = if (i in done) copy(done = done - i) else copy(done = done + i, skipped = skipped - i)
        return next.restartIfMoved(before, now)
    }

    fun skip(now: Long): RoutineRun {
        val i = current ?: return this
        return copy(skipped = skipped + i).restartIfMoved(i, now)
    }

    fun extend(minutes: Int): RoutineRun = if (finished) this else copy(extraMs = extraMs + minutes * MINUTE)

    private fun restartIfMoved(before: Int?, now: Long): RoutineRun =
        if (current == before) this else copy(stepStartedAt = now, extraMs = 0)

    fun serialize(): String = listOf(
        startedAt, stepStartedAt, extraMs, done.joinToString(","), skipped.joinToString(","), routine.serialize(),
    ).joinToString("\n")

    companion object {
        const val MINUTE = 60_000L

        fun start(routine: Routine, now: Long) = RoutineRun(routine, now, now)

        fun parse(text: String): RoutineRun? {
            val p = text.split('\n', limit = 6)
            if (p.size < 6) return null
            fun ints(s: String) = s.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
            return RoutineRun(
                routine = Routine.parse(p[5]) ?: return null,
                startedAt = p[0].toLongOrNull() ?: return null,
                stepStartedAt = p[1].toLongOrNull() ?: return null,
                extraMs = p[2].toLongOrNull() ?: 0,
                done = ints(p[3]),
                skipped = ints(p[4]),
            )
        }
    }
}
