package io.github.cst1.remindr.domain

import java.time.Duration

enum class Load(val label: String) { FREE("Free"), LIGHT("Light"), MODERATE("Moderate"), HEAVY("Heavy") }

object DayLoad {
    private const val MODERATE_HOURS = 1.5
    private const val HEAVY_HOURS = 3.5

    fun hours(blocks: List<Block>): Double = blocks.sumOf { b ->
        val hours = Duration.between(b.start, b.end).toMinutes().coerceAtLeast(0) / 60.0
        val weight = when (b.energy) {
            Energy.LOW -> 0.6
            Energy.HIGH -> 1.5
            else -> 1.0
        }
        hours * weight
    }

    fun level(blocks: List<Block>): Load {
        val h = hours(blocks)
        return when {
            h <= 0.0 -> Load.FREE
            h < MODERATE_HOURS -> Load.LIGHT
            h < HEAVY_HOURS -> Load.MODERATE
            else -> Load.HEAVY
        }
    }
}
