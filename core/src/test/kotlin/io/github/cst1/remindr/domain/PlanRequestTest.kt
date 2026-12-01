package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanRequestTest {
    @Test
    fun quickSchedulePromptSaysHowLongAndWhen() {
        val flexible = PlanRequest.Schedule(QuickSchedule("Admin block", 15, flexible = true, maxMinutes = 60, energy = Energy.LOW), PlanHorizon.TODAY)
        assertTrue(flexible.prompt.contains("at least 15 minutes long, and longer if there's room (up to 60 minutes)"))
        assertTrue(flexible.prompt.contains("sometime later today"))
        assertEquals("Admin block · today", flexible.title)
        val fixed = PlanRequest.Schedule(QuickSchedule("Sport", 60, calendar = "Health"), PlanHorizon.WEEK)
        assertTrue(fixed.prompt.contains("exactly 60 minutes long") && fixed.prompt.contains("my Health calendar"))
        assertEquals(7, fixed.days)
    }

    @Test
    fun quickSchedulesRoundTrip() {
        QuickSchedule.DEFAULTS.forEach { assertEquals(it, QuickSchedule.parse(it.serialize())) }
    }
}
