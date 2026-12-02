package io.github.cst1.remindr.domain

data class TaskTag(val uid: String, val auto: Boolean)

object TaskMarker {
    private val regex = Regex("""^\[task: ([^\]\s]+)( auto)?\]\s*\n?""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    fun read(description: String?): TaskTag? {
        val m = description?.let { regex.find(it) } ?: return null
        return TaskTag(m.groupValues[1], m.groupValues[2].isNotEmpty())
    }

    fun write(description: String?, tag: TaskTag?): String {
        val stripped = regex.replace(description.orEmpty(), "").trim()
        tag ?: return stripped
        val marker = "[task: ${tag.uid}${if (tag.auto) " auto" else ""}]"
        return if (stripped.isEmpty()) marker else "$marker\n$stripped"
    }
}

object LengthMarker {
    private val regex = Regex("""^\[length: (?:(\d+)h)?(\d+)?m?\]\s*\n?""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))

    fun read(notes: String?): Int? {
        val m = notes?.let { regex.find(it) } ?: return null
        val minutes = (m.groupValues[1].toIntOrNull() ?: 0) * 60 + (m.groupValues[2].toIntOrNull() ?: 0)
        return minutes.takeIf { it > 0 }
    }

    fun write(notes: String?, minutes: Int?): String {
        val stripped = regex.replace(notes.orEmpty(), "").trim()
        minutes ?: return stripped
        val label = if (minutes >= 60) "${minutes / 60}h${if (minutes % 60 == 0) "" else "${minutes % 60}"}" else "${minutes}m"
        val marker = "[length: $label]"
        return if (stripped.isEmpty()) marker else "$marker\n$stripped"
    }
}

data class TaskSpec(val id: String, val length: Int, val deadline: Int? = null, val priority: Int = 0)

data class TaskPlan(val placed: Map<String, Span>, val late: Set<String>)

object TaskPlanner {
    private fun rank(p: Int) = if (p in 1..9) p else 10

    fun plan(tasks: List<TaskSpec>, busy: List<Span>, from: Int, windows: List<Span>): TaskPlan {
        val taken = busy.toMutableList()
        val placed = linkedMapOf<String, Span>()
        val late = mutableSetOf<String>()
        val start = (from + Reflow.STEP - 1) / Reflow.STEP * Reflow.STEP
        fun first(task: TaskSpec, until: Int?): Span? {
            for (w in windows) {
                var cursor = maxOf(w.start, start)
                val end = if (until == null) w.end else minOf(w.end, until)
                while (cursor + task.length <= end) {
                    val slot = Span(cursor, cursor + task.length)
                    val clash = taken.filter { it.overlaps(slot) }.maxOfOrNull { it.end } ?: return slot
                    cursor = (clash + Reflow.STEP - 1) / Reflow.STEP * Reflow.STEP
                }
            }
            return null
        }
        tasks.sortedWith(compareBy<TaskSpec>({ it.deadline ?: Int.MAX_VALUE }, { rank(it.priority) }, { -it.length })).forEach { t ->
            val slot = first(t, t.deadline) ?: first(t, null)?.also { late += t.id } ?: run {
                late += t.id
                return@forEach
            }
            placed[t.id] = slot
            taken += slot
        }
        return TaskPlan(placed, late)
    }

    fun windows(days: Int, dayStart: Int, dayEnd: Int): List<Span> =
        (0 until days).map { d -> Span(d * Reflow.DAY + dayStart, d * Reflow.DAY + dayEnd) }
}
