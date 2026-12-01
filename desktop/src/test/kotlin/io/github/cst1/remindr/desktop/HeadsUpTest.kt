package io.github.cst1.remindr.desktop

import io.github.cst1.remindr.desktop.caldav.CalDav
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class HeadsUpTest {
    private val cal = CalDav.Calendar("u", "Work", null, true)
    private fun ev(key: String, start: LocalDateTime, end: LocalDateTime, allDay: Boolean = false) =
        DEvent(key, key, start, end, allDay, null, null, null, 0, cal, key, null, false)

    private val now = LocalDateTime.of(2026, 12, 1, 11, 0)
    private val deep = ev("Deep work", now.minusHours(1), now.plusMinutes(5))
    private val lunch = ev("Lunch", now.plusMinutes(3), now.plusMinutes(63))
    private val later = ev("Review", now.plusMinutes(30), now.plusMinutes(60))
    private val birthday = ev("Birthday", now.toLocalDate().atStartOfDay(), now.toLocalDate().plusDays(1).atStartOfDay(), allDay = true)
    private val all = listOf(birthday, deep, lunch, later)

    @Test
    fun picksTheNextEventInsideTheLead() {
        assertEquals("Lunch", HeadsUp.due(all, now, 5, emptySet())?.title)
        assertNull(HeadsUp.due(all, now, 5, setOf("Lunch")))
        assertNull(HeadsUp.due(all, now, 0, emptySet()))
        assertNull(HeadsUp.due(listOf(later), now, 5, emptySet()))
        assertEquals("Review", HeadsUp.due(listOf(later), now, 30, emptySet())?.title)
    }

    @Test
    fun saysWhatToWrapUp() {
        val n = HeadsUp.notification(lunch, all, now)
        assertEquals("Wrap up Deep work → Lunch", n.title)
        assertTrue(n.message.startsWith("in 3 min"))
        val alone = HeadsUp.notification(later, listOf(later), now)
        assertEquals("Review in 30 min", alone.title)
    }

    @Test
    fun nextSkipsAllDayAndPast() {
        assertEquals("Lunch", HeadsUp.next(all, now)?.title)
    }
}
