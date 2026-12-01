package io.github.cst1.remindr.desktop.caldav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class IcsTest {
    private val paris = ZoneId.of("Europe/Paris")

    @Test
    fun parsesUtcTzidAllDayAndFolding() {
        val text = listOf(
            "BEGIN:VCALENDAR",
            "BEGIN:VTIMEZONE",
            "TZID:Europe/Paris",
            "BEGIN:STANDARD",
            "DTSTART:19701025T030000",
            "END:STANDARD",
            "END:VTIMEZONE",
            "BEGIN:VEVENT",
            "UID:a",
            "DTSTART:20261201T080000Z",
            "DTEND:20261201T090000Z",
            "SUMMARY:Stand\\, up",
            "DESCRIPTION:[energy: high]\\nline two that is long enough to be folded by",
            "  the server",
            "BEGIN:VALARM",
            "DTSTART:20261201T074500Z",
            "END:VALARM",
            "END:VEVENT",
            "BEGIN:VEVENT",
            "UID:b",
            "DTSTART;TZID=Europe/Paris:20261202T140000",
            "DURATION:PT1H30M",
            "SUMMARY:Review",
            "RRULE:FREQ=WEEKLY",
            "END:VEVENT",
            "BEGIN:VEVENT",
            "UID:c",
            "DTSTART;VALUE=DATE:20261203",
            "SUMMARY:Birthday",
            "END:VEVENT",
            "END:VCALENDAR",
        ).joinToString("\r\n")
        val (a, b, c) = Ics.events(text, paris)
        assertEquals("Stand, up", a.summary)
        assertEquals(LocalDateTime.of(2026, 12, 1, 9, 0), a.start)
        assertEquals(LocalDateTime.of(2026, 12, 1, 10, 0), a.end)
        assertEquals("[energy: high]\nline two that is long enough to be folded by the server", a.description)
        assertFalse(a.recurring)
        assertEquals(LocalDateTime.of(2026, 12, 2, 15, 30), b.end)
        assertTrue(b.recurring)
        assertTrue(c.allDay)
        assertEquals(LocalDateTime.of(2026, 12, 4, 0, 0), c.end)
    }

    @Test
    fun createRoundTripsAndRetimeMovesOnlyTheEvent() {
        val ics = Ics.create(
            "uid-1", "Lunch; with Sam, maybe", LocalDateTime.of(2026, 12, 4, 13, 0), LocalDateTime.of(2026, 12, 4, 14, 0),
            false, paris, location = "Café Flore", description = "[energy: low]",
        )
        val e = Ics.events(ics, paris).single()
        assertEquals("Lunch; with Sam, maybe", e.summary)
        assertEquals("Café Flore", e.location)
        assertEquals(LocalDateTime.of(2026, 12, 4, 13, 0), e.start)
        val moved = Ics.retime(ics, LocalDateTime.of(2026, 12, 4, 15, 0), LocalDateTime.of(2026, 12, 4, 16, 30), paris)
        val m = Ics.events(moved, paris).single()
        assertEquals(LocalDateTime.of(2026, 12, 4, 15, 0), m.start)
        assertEquals(LocalDateTime.of(2026, 12, 4, 16, 30), m.end)
        assertEquals("uid-1", m.uid)
    }

    @Test
    fun foldsLongLinesAtOctetBoundaries() {
        val line = "SUMMARY:" + "é".repeat(60)
        val folded = Ics.fold(line)
        folded.split("\r\n").forEach { assertTrue(it.toByteArray().size <= 75) }
        assertEquals(line, Ics.unfold(folded).single())
    }

    @Test
    fun parsesCalendarColours() {
        assertEquals(0xFF0082C9.toInt(), CalDav.parseColor("#0082c9"))
        assertEquals(0xFF0082C9.toInt(), CalDav.parseColor("#0082C9FF"))
        assertEquals(null, CalDav.parseColor("blue"))
    }
}
