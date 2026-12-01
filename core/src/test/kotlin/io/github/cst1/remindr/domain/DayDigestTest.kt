package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DayDigestTest {
    @Test
    fun headlineThenLines() {
        val d = DayDigest.parse("A gentle Tuesday\n08:40 leave for standup\nOne hard thing: the tax form\n")!!
        assertEquals("A gentle Tuesday", d.head)
        assertEquals(listOf("08:40 leave for standup", "One hard thing: the tax form"), d.lines)
        assertEquals("08:40 leave for standup\nOne hard thing: the tax form", d.body)
    }

    @Test
    fun stripsMarkdownAndPlanBlocks() {
        val text = """
            ## **Busy morning, calm afternoon:**

            - 09:00 standup, leave by `08:35`
            * **Deep work** fits 10:00 to 12:00
            1. Call the dentist

            ```remindr-plan
            {"summary": "s", "items": []}
            ```
        """.trimIndent()
        val d = DayDigest.parse(text)!!
        assertEquals("Busy morning, calm afternoon", d.head)
        assertEquals(listOf("09:00 standup, leave by 08:35", "Deep work fits 10:00 to 12:00", "Call the dentist"), d.lines)
    }

    @Test
    fun keepsAtMostEightLines() {
        val d = DayDigest.parse((0..11).joinToString("\n") { "line $it" })!!
        assertEquals("line 0", d.head)
        assertEquals((1..8).map { "line $it" }, d.lines)
    }

    @Test
    fun emptyReplyIsNoDigest() {
        assertNull(DayDigest.parse("  \n\n"))
        assertNull(DayDigest.parse("```remindr-plan\n{}\n```"))
    }
}
