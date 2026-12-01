package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MeetLinkTest {
    @Test
    fun findsLinksInLocationDescriptionOrTitle() {
        assertEquals("https://meet.google.com/abc-defg-hij", MeetLink.find("https://meet.google.com/abc-defg-hij", null))
        assertEquals("https://meet.google.com/abc-defg-hij", MeetLink.find(null, "Join with Google Meet: meet.google.com/abc-defg-hij\nOr dial +33 1 23"))
        assertEquals("https://meet.google.com/abc-defg-hij?authuser=1", MeetLink.find("Room 4", "<a href=\"https://meet.google.com/abc-defg-hij?authuser=1\">join</a>"))
        assertEquals("https://meet.google.com/lookup/team-sync", MeetLink.find("Sync meet.google.com/lookup/team-sync"))
    }

    @Test
    fun ignoresOtherLinks() {
        assertNull(MeetLink.find("https://zoom.us/j/123", "meet.google.com/", "Meet at the café", null))
    }
}
