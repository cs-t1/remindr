package io.github.cst1.remindr.domain

import java.time.Duration

enum class Load(val label: String) { FREE("Free"), LIGHT("Light"), MODERATE("Moderate"), HEAVY("Heavy") }

object DayLoad {
    private const val COMFORT_HOURS = 6.0

    fun score(blocks: List<Block>): Double = blocks.sumOf { b ->
        val hours = Duration.between(b.start, b.end).toMinutes().coerceAtLeast(0) / 60.0
        val weight = when (b.energy) {
            Energy.LOW -> 0.6
            Energy.HIGH -> 1.5
            else -> 1.0
        }
        hours * weight
    } / COMFORT_HOURS

    fun level(blocks: List<Block>): Load {
        val s = score(blocks)
        return when {
            s <= 0.0 -> Load.FREE
            s < 0.4 -> Load.LIGHT
            s < 0.85 -> Load.MODERATE
            else -> Load.HEAVY
        }
    }
}
