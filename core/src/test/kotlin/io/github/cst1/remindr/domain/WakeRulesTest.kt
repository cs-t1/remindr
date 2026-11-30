package io.github.cst1.remindr.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeRulesTest {
    @Test
    fun matchesTitlesAndAlarmCalendars() {
        assertTrue(WakeRules.isAlarm("⏰ Wake up", "Personal"))
        assertTrue(WakeRules.isAlarm("Wake up, flight day", "Personal"))
        assertTrue(WakeRules.isAlarm("Alarm", "Work"))
        assertTrue(WakeRules.isAlarm("Gym", "Alarms"))
        assertTrue(WakeRules.isAlarm("anything", "Wake ups"))
        assertFalse(WakeRules.isAlarm("Wakeboarding lesson", "Personal"))
        assertFalse(WakeRules.isAlarm("Deep work", "Personal"))
    }
}
