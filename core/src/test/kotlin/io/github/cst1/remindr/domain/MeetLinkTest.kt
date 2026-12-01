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
    fun hidesGooglesInviteBlockButKeepsTheRest() {
        val rule = "-::~:~::~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~::~:~::-"
        val block = "$rule\nJoin with Google Meet: https://meet.google.com/xtb-ifng-pqd\nOr dial: (GB) +44 20 3937 3265 PIN: 447647807#\n\nPlease do not edit this section.\n$rule"
        assertEquals("Agenda: budget review", MeetLink.stripInvite("Agenda: budget review\n\n$block"))
        assertEquals("Before\nAfter", MeetLink.stripInvite("Before\n$block\nAfter"))
        assertNull(MeetLink.stripInvite(block))
        assertNull(MeetLink.stripInvite("$rule\nJoin with Google Meet: https://meet.google.com/xtb-ifng-pqd"))
        assertEquals("Notes\n--------------------------\nmore", MeetLink.stripInvite("Notes\n--------------------------\nmore"))
        assertEquals("https://meet.google.com/xtb-ifng-pqd", MeetLink.find(block))
    }

    @Test
    fun ignoresOtherLinks() {
        assertNull(MeetLink.find("https://zoom.us/j/123", "meet.google.com/", "Meet at the café", null))
    }
}
