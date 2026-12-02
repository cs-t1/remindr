package io.github.cst1.remindr.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FlexRulesTest {
    private val day = LocalDate.of(2026, 12, 3)
    private val now = day.minusDays(1).atTime(20, 0)
    private fun rule(title: String, h: Int, m: Int, minutes: Long, description: String? = null, recurring: Boolean = false, people: Boolean = false, call: Boolean = false, readOnly: Boolean = false, at: java.time.LocalDateTime = now) =
        FlexRules.classify(title, description, day.atTime(h, m), day.atTime(h, m).plusMinutes(minutes), day, at, recurring, people, call, readOnly)

    @Test
    fun mealsAndSleepAreFlexibleEvenWhenTheyRepeat() {
        val lunch = rule("Déjeuner", 12, 30, 60, recurring = true)
        assertEquals(Flex.FLEXIBLE, lunch.flex)
        assertEquals(Span(11 * 60 + 30, 14 * 60 + 30), lunch.limits.window)
        assertEquals(30, lunch.limits.minLength)
        assertEquals(Span(6 * 60, 10 * 60 + 30), rule("Petit déjeuner", 8, 0, 20).limits.window)
        assertEquals(Flex.FLEXIBLE, rule("Bedtime", 23, 0, 30, recurring = true).flex)
        assertEquals("Flexible between 11:30 and 14:30, at least 30 min (it's a meal)", FlexRules.describe(lunch))
    }

    @Test
    fun peopleAndReadOnlyCalendarsAreAlwaysFixed() {
        val call = rule("Lunch with Sam", 12, 30, 60, people = true, description = "[flex: free]")
        assertEquals(Flex.FIXED, call.flex)
        assertTrue(call.locked)
        assertEquals(Flex.FIXED, rule("Gym", 18, 0, 60, readOnly = true).flex)
    }

    @Test
    fun repeatsCallsAndThePastAreFixedUntilYouSayOtherwise() {
        assertEquals("it repeats", rule("Daily standup", 11, 0, 30, recurring = true).why)
        assertEquals("it's a call", rule("Focus room", 9, 0, 60, call = true).why)
        assertEquals("it already happened", rule("Gym", 8, 0, 60, at = day.atTime(10, 0)).why)
        assertEquals("it's happening now", rule("Gym", 9, 30, 60, at = day.atTime(10, 0)).why)
        val freed = rule("Daily standup", 11, 0, 30, recurring = true, description = "[flex: flexible]")
        assertEquals(Flex.FLEXIBLE, freed.flex)
        assertEquals(60, freed.limits.maxShift)
        assertEquals(15, freed.limits.minLength)
    }

    @Test
    fun onlyTheBackgroundTagPutsABlockBehindOthers() {
        assertEquals(Flex.BACKGROUND, rule("OOO", 9, 0, 480, description = "[flex: background]\nBack Monday", people = true).flex)
        assertEquals(Flex.FREE, rule("OOO", 9, 0, 480).flex)
        assertEquals(Flex.FREE, rule("Out of office", 9, 0, 480).flex)
    }

    @Test
    fun repeatsStayFixedWhereOneDayCannotBeSplitOff() {
        val lunch = FlexRules.classify("Lunch", null, day.atTime(12, 0), day.atTime(13, 0), day, now, recurring = true, withPeople = false, call = false, readOnly = false, canSplit = false)
        assertEquals(Flex.FIXED, lunch.flex)
        assertTrue(lunch.locked)
    }

    @Test
    fun groupTagsMarkThePrimaryAndItsSecondaries() {
        assertEquals(Flex.ATTACHED, rule("Travel to the bank", 13, 30, 30, description = "[group: g7k2 secondary]").flex)
        assertEquals(Flex.FREE, rule("Bank", 14, 0, 60, description = "[group: g7k2]").flex)
        val d = GroupMarker.write(FlexMarker.write("Bring ID", Flex.FIXED), GroupTag("g7k2", secondary = true))
        assertEquals(GroupTag("g7k2", true), GroupMarker.read(d))
        assertEquals(Flex.FIXED, FlexMarker.read(d))
        assertEquals("[flex: fixed]\nBring ID", GroupMarker.write(d, null))
        assertEquals(GroupTag("g7k2", false), GroupMarker.read("[group: G7K2]"))
    }

    @Test
    fun everythingElseIsFree() {
        assertEquals(Flex.FREE, rule("Work on: slides", 14, 0, 50).flex)
    }

    @Test
    fun markersRoundTripNextToTheEnergyMarker() {
        val d = FlexMarker.write(EnergyMarker.write("Notes", Energy.HIGH), Flex.FLEXIBLE)
        assertEquals(Flex.FLEXIBLE, FlexMarker.read(d))
        assertEquals(Energy.HIGH, EnergyMarker.read(d))
        assertEquals("[energy: high]\nNotes", FlexMarker.write(d, null))
        assertNull(FlexMarker.read("plain"))
    }

    @Test
    fun sleepThatEndsTomorrowMovesOnlyWhenOvernightBlocksAreAllowed() {
        val start = day.atTime(22, 0)
        val end = day.plusDays(1).atTime(7, 0)
        assertEquals(Flex.FIXED, FlexRules.classify("Sleep / wind down", null, start, end, day, now, false, false, false, false).flex)
        val rule = FlexRules.classify("Sleep / wind down", null, start, end, day, now, false, false, false, false, overnight = true)
        assertEquals(Flex.FLEXIBLE, rule.flex)
        assertEquals("it started the day before", FlexRules.classify("Sleep", null, start, end, day.plusDays(1), now, false, false, false, false, overnight = true).why)
    }
}
