package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OsmGuide
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.OsmRecalc
import es.penlopjo.kovenav.core.OsmSteps
import es.penlopjo.kovenav.core.OsmStop
import es.penlopjo.kovenav.core.RoadPois
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [OsmRecalc] is the door that asks the router again when the rider left the router road (P6):
 * today `OsmGuide.offRoute` only speaks, and the card keeps counting metres to a turn on a line
 * the wheels are not on. The assertions are the field rules, not the code:
 *
 * - **A new road is measured from its own ticks**: the seconds off the old line are not the
 *   seconds off the new one, and a parallel road (same steps, same metres, line 2.5 km east) is
 *   a new plan, not the plan the rider left.
 * - **The ask starts at the rider's position**: the router needs the fix, not the projection; the
 *   stops ahead keep their route order; the stop already driven is not on the new road; the
 *   finish is kept when the projection puts it inside the short window.
 * - **The line is not paid twice**: 7 ticks off are a wobble, the 8th is the ask, the same plan
 *   is not asked inside the throttle, no ask on the line, no ask at the arrival.
 *
 * The road is the fixture ride (1 km north + 426 m east + 334 m north, 1.762 km): every position
 * in the test is a rider **1 km or more off the line** (the [OsmGuide.OFF_ROUTE_KM] rule), so
 * `kmAlong`, `offKm` and the projection are the numbers the Kove screen paints.
 */
class OsmRecalcTest {

    private val plan: OsmPlan = OsmSteps.decode(OsmFixtures.reply(OsmFixtures.ride))!!
    private val start = 40.0000 to -3.0000
    private val station = 40.0090 to -2.9950
    private val dest = 40.0120 to -2.9950
    /** 1.02 km west of the north leg, projected at km 0.36 of the ride. */
    private val off = 40.0032 to -3.0120

    /** The stop's km on `plan`'s road, the way `OsmNav` builds it from `Prediction` + `RouteStore`. */
    private fun stopsOf(plan: OsmPlan, vararg pts: Pair<Double, Double>) =
        pts.map { OsmStop("stop", it.first, it.second,
            RoadPois.project(plan.pts, it.first, it.second).first) }

    private fun guideAt(lat: Double, lng: Double, plan: OsmPlan) =
        checkNotNull(OsmGuide.guide(plan, lat, lng))

    /** Walks `n` ticks (1 Hz, `firstSec` .. `firstSec + n - 1`) and answers the last ask it got. */
    private fun walk(state: OsmRecalc.State, plan: OsmPlan, at: Pair<Double, Double>,
                     stops: List<OsmStop>, n: Int, firstSec: Int): List<Pair<Double, Double>>? {
        var out: List<Pair<Double, Double>>? = null
        for (s in firstSec until firstSec + n) {
            val wps = OsmRecalc.decide(state, plan, guideAt(at.first, at.second, plan),
                at.first, at.second, stops, s)
            if (wps != null) out = wps
        }
        return out
    }

    @Test fun the_line_is_not_paid_twice_when_the_rider_is_on_it() {
        val state = OsmRecalc.State()
        val stops = stopsOf(plan, start, dest)
        assertNull("no ask when the rider is on the line",
            OsmRecalc.decide(state, plan, guideAt(40.0022, -3.0002, plan), 40.0022, -3.0002, stops, 0))
        val wps = walk(state, plan, off, stops, OsmRecalc.OFF_S, 0)!!
        assertEquals("the ask starts at the rider", off, wps.first())
        // Back on the line, and out again 5 s later: inside the throttle of this plan, no new ask.
        walk(state, plan, 40.0022 to -3.0002, stops, 5, 9)
        assertNull("the same plan is not paid twice inside the throttle",
            walk(state, plan, off, stops, OsmRecalc.OFF_S, 14))
        // After the throttle window, a new exit is a new ask.
        val again = walk(state, plan, off, stops, OsmRecalc.OFF_S, OsmRecalc.REASK_S + 8)!!
        assertEquals("after the throttle the exit asks again", off, again.first())
    }

    @Test fun a_sustained_exit_is_the_only_one_that_asks() {
        val state = OsmRecalc.State()
        val stops = stopsOf(plan, start, dest)
        // 7 ticks off are a wobble (the 1 km off-rule is 100 times a GPS fix), not a rider who left.
        assertNull("7 ticks off the line do not ask",
            walk(state, plan, off, stops, OsmRecalc.OFF_S - 1, 0))
        // The 8th tick off is the ask.
        val ask = OsmRecalc.decide(state, plan, guideAt(off.first, off.second, plan), off.first,
            off.second, stops, OsmRecalc.OFF_S)
        assertTrue("the 8th off tick asks the router", ask != null)
        // 120 s on the same plan: the throttle opens, a router that never answered must be asked.
        val late = OsmRecalc.decide(state, plan, guideAt(off.first, off.second, plan), off.first,
            off.second, stops, OsmRecalc.OFF_S + OsmRecalc.REASK_S)
        assertTrue("the same plan is asked again after the throttle", late != null)
    }

    @Test fun the_ask_starts_at_the_rider_and_keeps_the_stops_ahead() {
        val state = OsmRecalc.State()
        // The start of the ride (already driven), the gas station ahead, the destination last.
        val stops = stopsOf(plan, start, station, dest)
        val wps = walk(state, plan, off, stops, OsmRecalc.OFF_S, 0)!!
        assertEquals("the first waypoint is the rider", off, wps.first())
        assertEquals("the stop already driven is not on the new road", 3, wps.size)
        assertEquals("the stop ahead stays in route order", station, wps[1])
        assertEquals("the destination is the last waypoint", dest, wps.last())
    }

    @Test fun the_finish_is_kept_when_the_projection_puts_it_inside_the_window() {
        val state = OsmRecalc.State()
        // 1.1 km east of the last leg, with the projection 200 m short of the finish: the finish
        // is inside the AHEAD window, and it is the point the rider is riding to, so it stays.
        // (East, not west: west of that leg the rider is 688 m from the corner of the L, which is
        // not an exit by the 1 km rule.)
        val rider = 40.010203 to -2.982073
        val g = guideAt(rider.first, rider.second, plan)
        assertTrue("the rider is off the line near the finish: ${g.offKm}", g.offRoute && !g.arrived)
        assertTrue("the finish projects inside the window",
            RoadPois.project(plan.pts, dest.first, dest.second).first <= g.kmAlong + OsmRecalc.AHEAD_KM)
        val wps = walk(state, plan, rider, stopsOf(plan, start, dest), OsmRecalc.OFF_S, 0)!!
        assertEquals("the finish is kept, with the rider as the start", 2, wps.size)
        assertEquals("the ask starts at the rider", rider, wps.first())
        assertEquals("the finish is the last waypoint", dest, wps.last())
    }

    @Test fun a_new_plan_does_not_keep_the_memory_of_the_old() {
        val state = OsmRecalc.State()
        val stops1 = stopsOf(plan, start, station, dest)
        walk(state, plan, off, stops1, OsmRecalc.OFF_S, 0)!!
        // Back on the old line: the seconds off the old road are forgotten.
        walk(state, plan, 40.0022 to -3.0002, stops1, OsmRecalc.OFF_S, 21)
        // The router answered with a road that runs 2.5 km east: the same number of steps, the
        // same metres, a line the rider is not on. A signature of steps+metres alone would not
        // see it, and the rider would ride off it with the throttle of the road he left.
        val pts2 = plan.pts.map { it.first to it.second + 0.0300 }
        val plan2 = plan.copy(pts = pts2)
        assertTrue("a parallel road is a new plan", OsmRecalc.sigOf(plan2) != OsmRecalc.sigOf(plan))
        val stops2 = stopsOf(plan2, start, station, dest)
        val rider2 = 40.0100 to -2.9995
        val g2 = guideAt(rider2.first, rider2.second, plan2)
        assertTrue("the rider is off the new plan", g2.offRoute && !g2.arrived)
        // 7 ticks off the **new** plan: the 8 off seconds of the old one are not inherited.
        assertNull("the seconds off the old road are not paid on the new one",
            walk(state, plan2, rider2, stops2, OsmRecalc.OFF_S - 1, 29))
        // The 8th tick off the new plan asks, from the rider's position, not the old exit.
        val wps = walk(state, plan2, rider2, stops2, 1, 36)!!
        assertEquals("the new ask starts at the rider", rider2, wps.first())
        assertFalse("the new road is asked with a start and a finish", wps.size < 2)
        // And the new line is not paid twice: inside the throttle, the same plan asks nothing.
        assertNull("the line is not paid twice",
            OsmRecalc.decide(state, plan2, g2, rider2.first, rider2.second, stops2, 100))
    }

    @Test fun a_route_whose_only_stop_is_behind_asks_the_road_back_to_it() {
        val state = OsmRecalc.State()
        // One stop, already driven: the road the rider needs is the road back to it, not no road.
        val wps = walk(state, plan, off, stopsOf(plan, start), OsmRecalc.OFF_S, 0)!!
        assertEquals("the ask is the rider and the stop", 2, wps.size)
        assertEquals("the stop is the destination of the new road", start, wps.last())
    }

    @Test fun a_places_stop_without_coordinates_is_the_one_that_is_not_asked() {
        val state = OsmRecalc.State()
        // `OsmNav.stopsOf` drops a Places stop whose `FetchPlace` has not arrived; the list here is
        // already the reduced one, and the stop that did arrive is the ask.
        val arrived = OsmStop("q9s0587770588010296455", station.first, station.second,
            RoadPois.project(plan.pts, station.first, station.second).first)
        val wps = walk(state, plan, 40.0075 to -3.0120, listOf(arrived), OsmRecalc.OFF_S, 0)!!
        assertEquals("the stop whose coordinates arrived is the ask", 2, wps.size)
        assertEquals("the ask ends at that stop", station, wps.last())
    }

    @Test fun arriving_asks_nothing() {
        val state = OsmRecalc.State()
        val stops = stopsOf(plan, start, dest)
        val g = guideAt(dest.first, dest.second, plan)
        assertTrue("the rider has arrived", g.arrived)
        assertNull("the arrival asks nothing",
            OsmRecalc.decide(state, plan, g, dest.first, dest.second, stops, 20))
    }

    @Test fun the_manual_pin_key_is_read_by_the_core() {
        // The map-dropped pin keeps its coordinates in the place id; the ask reads them here, so
        // the core does not need the SDK `LatLng` `Prediction.coordPin()` answers.
        assertEquals(40.0032 to -3.0005, OsmRecalc.manualCoord("coord:40.0032,-3.0005"))
        assertNull(OsmRecalc.manualCoord("q9s0587770588010296455"))
        assertNull(OsmRecalc.manualCoord("coord:40.0032"))
        assertNull(OsmRecalc.manualCoord("coord:40.0032,-3.0005,7"))
    }
}
