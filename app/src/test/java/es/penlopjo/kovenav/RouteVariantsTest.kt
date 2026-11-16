package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.core.RoutingFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The alternatives of a route, checked on the JVM:
 *
 * - the **rider's own knobs come first** in the list asked to the SDK, so the card starts
 *   with the route they are riding;
 *   the car route is second (the SDK's `TWO_WHEELER` answers `NO_ROUTE_FOUND` outside the
 *   US, so the car route is the alternate that most often exists in Spain);
 * - **no duplicate knob sets and no more than 4**: every candidate is one route
 *   computation of the session, so a list that repeats a combination pays twice for the
 *   same road, and a long list is a billable sweep the rider never reads;
 * - a route the SDK refused is **named by its status**, not as a 0 km route: the row must
 *   read `NO_ROUTE_FOUND`, because a line of `0,0 km` on a bike screen looks like a route.
 *
 * The number formats are checked without the locale: `%.1f` prints `34,2` in Spanish and
 * `34.2` in English, so the assertions test the digits and the unit, not the separator.
 */
class RouteVariantsTest {

    @Test
    fun theRidersOwnKnobsComeFirst() {
        val base = RoutingFlags(twoWheeler = true, avoidHighways = true, avoidTolls = true)
        val cands = RouteVariants.candidates(base)
        assertEquals(base, cands[0])
        // The car route is the second asked: it is the one that answers in Spain.
        assertEquals(RoutingFlags(false, true, true), cands[1])
    }

    @Test
    fun noKnobSetIsAskedTwiceAndTheSweepIsShort() {
        val base = RoutingFlags(twoWheeler = true, avoidHighways = false, avoidTolls = false)
        val cands = RouteVariants.candidates(base)
        assertTrue(cands.size <= 4)
        assertTrue(cands.toSet().size == cands.size)
        // A rider who avoids nothing: the two "turn the avoid on" candidates are the same
        // knob set as the base + the two-wheeler pair, so the sweep is 3 routes, not 5.
        // A duplicate knob set would be a billable route computation of the same road.
        assertEquals(3, cands.size)
        assertTrue(cands.contains(RoutingFlags(false, false, false)))
        assertTrue(cands.contains(RoutingFlags(true, true, true)))
    }

    @Test
    fun aRiderWithAllThreeKnobsOnGetsFourDistinctRoutes() {
        val base = RoutingFlags(twoWheeler = true, avoidHighways = true, avoidTolls = true)
        val cands = RouteVariants.candidates(base)
        assertEquals(4, cands.size)
        // The car route with the same avoids, the fast road, the cheap road: the three
        // variations a ride cares about, all distinct from the rider's own.
        assertTrue(cands.contains(RoutingFlags(false, true, true)))
        assertTrue(cands.contains(RoutingFlags(true, false, true)))
        assertTrue(cands.contains(RoutingFlags(true, true, false)))
    }

    @Test
    fun onceTheZoneHasNoTwoWheelerRoutingNoTwoWheelerRouteIsAsked() {
        // `NO_ROUTE_FOUND` on `TWO_WHEELER` outside the US (the field log of Spain): the
        // sweep must not spend billable computations on a route the SDK can never give.
        val base = RoutingFlags(twoWheeler = true, avoidHighways = true, avoidTolls = true)
        val cands = RouteVariants.candidates(base, allowTwoWheeler = false)
        assertTrue(cands.none { it.twoWheeler })
        // The rider's own knobs are the chip the rider has on, and the chip is on moto, so
        // the first candidate asked is the same road computed as a car.
        assertEquals(RoutingFlags(false, true, true), cands[0])
        assertTrue(cands.size <= 4)
    }

    @Test
    fun theLabelsAreTheWordsTheRiderUsesOnTheChips() {
        assertEquals(
            "moto · sin autovías · sin peajes",
            RouteVariants.label(RoutingFlags(true, true, true)),
        )
        assertEquals(
            "coche · autovía · peajes",
            RouteVariants.label(RoutingFlags(false, false, false)),
        )
    }

    @Test
    fun theNumbersSayKmAndMinutes() {
        assertTrue(RouteVariants.kmOf(34200).startsWith("34"))
        assertTrue(RouteVariants.kmOf(34200).endsWith("km"))
        assertEquals("41 min", RouteVariants.minOf(2460))
        // A route under a minute never prints `0 min` (a 0 on a bike screen reads as a bug).
        assertEquals("1 min", RouteVariants.minOf(50))
        assertEquals("—", RouteVariants.kmOf(0))
        assertEquals("—", RouteVariants.minOf(0))
    }

    @Test
    fun aRefusedRouteIsNamedByItsStatus() {
        val v = RouteVariant(RoutingFlags(true, true, true), 0, 0, "NO_ROUTE_FOUND")
        assertTrue(!v.ok)
        assertEquals("moto · sin autovías · sin peajes · NO_ROUTE_FOUND", RouteVariants.summary(v))
        val ok = RouteVariant(RoutingFlags(false, false, true), 34200, 2460, "OK")
        assertTrue(ok.ok)
        val s = RouteVariants.summary(ok)
        assertTrue(s.startsWith("coche · autovía · sin peajes · 34"))
        assertTrue(s.endsWith("41 min"))
    }

    @Test
    fun theKeyIsStableSoTheActiveRouteCanBeMatched() {
        // The `✓` in the card compares this key with the chips the rider has on, so two
        // identical knob sets must give the same string.
        assertEquals(
            RoutingFlags(true, false, true).key,
            RoutingFlags(true, false, true).key,
        )
        assertTrue(RoutingFlags(true, false, true).key != RoutingFlags(false, false, true).key)
    }
}
