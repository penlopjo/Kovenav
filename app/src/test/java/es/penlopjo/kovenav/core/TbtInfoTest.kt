package es.penlopjo.kovenav.core

import org.junit.Assert.assertEquals
import org.junit.Test

class TbtInfoTest {
    @Test
    fun `new steps retain known totals but never retain the previous maneuver`() {
        val previous = TbtInfo(maneuver = 3, road = "Old road", totalMeters = 5000,
            remainingMeters = 3000, remainingSeconds = 600, guidanceText = "Turn left")
        val next = TbtInfo(maneuver = 4, road = "New road", remainingMeters = 2500)
            .withKnownTotals(previous)
        assertEquals(5000, next.totalMeters)
        assertEquals(2500, next.remainingMeters)
        assertEquals(600, next.remainingSeconds)
        assertEquals(4, next.maneuver)
        assertEquals("New road", next.road)
        assertEquals("", next.guidanceText)
        val noStep = TbtInfo().withKnownTotals(previous)
        assertEquals(-1, noStep.maneuver)
        assertEquals("", noStep.road)
        assertEquals(3000, noStep.remainingMeters)
    }
}
