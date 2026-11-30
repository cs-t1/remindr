package io.github.cst1.remindr.domain

import io.github.cst1.remindr.domain.parse.EntryKind
import io.github.cst1.remindr.domain.parse.QuickParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class QuickParserTest {
    private val now = LocalDateTime.of(2026, 11, 30, 10, 0)
    private val parser = QuickParser(dayFirst = true)
    private fun p(s: String) = parser.parse(s, now)

    @Test
    fun eventWithWeekdayTimeAndLocation() {
        val r = p("Lunch with Sam friday 1pm at Café Flore")
        assertEquals(EntryKind.EVENT, r.kind)
        assertEquals("Lunch with Sam", r.title)
        assertEquals(LocalDateTime.of(2026, 12, 4, 13, 0), r.start)
        assertEquals(LocalDateTime.of(2026, 12, 4, 14, 0), r.end)
        assertEquals("Café Flore", r.location)
    }

    @Test
    fun timeRangeAndEnergy() {
        val r = p("Deep work tomorrow 9-11:30am !high")
        assertEquals("Deep work", r.title)
        assertEquals(LocalDateTime.of(2026, 12, 1, 9, 0), r.start)
        assertEquals(LocalDateTime.of(2026, 12, 1, 11, 30), r.end)
        assertEquals(Energy.HIGH, r.energy)
    }

    @Test
    fun reminderWithoutDate() {
        val r = p("remind me to call mom !low")
        assertEquals(EntryKind.REMINDER, r.kind)
        assertEquals("Call mom", r.title)
        assertNull(r.start)
        assertEquals(Energy.LOW, r.energy)
    }

    @Test
    fun relativeReminder() {
        val r = p("remind me to take pills in 2 hours")
        assertEquals(EntryKind.REMINDER, r.kind)
        assertEquals(LocalDateTime.of(2026, 11, 30, 12, 0), r.start)
    }

    @Test
    fun allDayDate() {
        val r = p("Mom's birthday dec 5 every year")
        assertEquals(EntryKind.EVENT, r.kind)
        assertTrue(r.allDay)
        assertEquals(LocalDateTime.of(2026, 12, 5, 0, 0), r.start)
        assertEquals(Repeat.YEARLY, r.repeat)
        assertEquals("Mom's birthday", r.title)
    }

    @Test
    fun europeanNumericDateAnd24hTime() {
        val r = p("Dentist 3/12 14h30 for 45m")
        assertEquals(LocalDateTime.of(2026, 12, 3, 14, 30), r.start)
        assertEquals(LocalDateTime.of(2026, 12, 3, 15, 15), r.end)
        assertEquals("Dentist", r.title)
    }

    @Test
    fun pastTimeTodayRollsToTomorrow() {
        val r = p("Standup 9:15")
        assertEquals(LocalDateTime.of(2026, 12, 1, 9, 15), r.start)
    }

    @Test
    fun everyWeekdayAnchorsDate() {
        val r = p("Gym every tuesday 7pm #health")
        assertEquals(Repeat.WEEKLY, r.repeat)
        assertEquals(LocalDateTime.of(2026, 12, 1, 19, 0), r.start)
        assertEquals(listOf("health"), r.tags)
        assertEquals("Gym", r.title)
    }

    @Test
    fun dayPartAndBareAt() {
        assertEquals(LocalDateTime.of(2026, 11, 30, 19, 0), p("Dinner this evening").start)
        assertEquals(LocalDateTime.of(2026, 11, 30, 15, 0), p("Call at 3").start)
    }

    @Test
    fun note() {
        val r = p("note: ideas for the trip")
        assertEquals(EntryKind.NOTE, r.kind)
        assertEquals("Ideas for the trip", r.title)
    }
}
