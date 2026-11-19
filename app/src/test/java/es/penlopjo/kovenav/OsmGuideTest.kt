package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OsmGuide
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.OsmSteps
import es.penlopjo.kovenav.core.RoadPois
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The 1 Hz guide, walked on the JVM by a rider that goes along the fixture ride
 * (1 km north on Calle de Alpha, right onto Calle de Beta, the roundabout, the destination).
 *
 * The assertions are the numbers the rider decides with: the step, the metres to the maneuver,
 * the km/minutes left, the road bearing, and the off-road rule. They are compared to
 * [RoadPois.km] of the fixture geometry, so a guide that drifts from the line the app projects
 * onto is a failure, not a rounding.
 *
 * **The maneuver is at the START of a step** (OSRM), so at the middle of Calle de Alpha the card
 * must say the turn onto Calle de Beta, not the road the rider is driving. Answering the current
 * step's maneuver is the bug that tells a rider the turn they already made, and this test is the
 * door that closes it.
 */
class OsmGuideTest {

    private val plan = OsmSteps.decode(OsmFixtures.reply(OsmFixtures.ride))!!

    private fun kmPrefix(n: Int): Double = RoadPois.cumulative(plan.pts).let { if (n < it.size) it[n] else it.last() }

    @Test fun the_rider_at_the_start_reads_the_first_turn() {
        val g = OsmGuide.guide(plan, 40.0000, -3.0000)!!
        assertEquals(0, g.stepIndex)
        assertEquals(1, g.nextIndex)
        assertEquals("Calle de Alpha", g.road)
        assertEquals("Calle de Beta", g.nextRoad)
        assertEquals("Gira a la derecha en Calle de Beta", g.instr)
        assertEquals(2, g.icon)
        assertEquals(0.0, g.kmAlong, 0.001)
        assertEquals(1001.0, g.metersToManeuver.toDouble(), 3.0)
        assertEquals(1761.0, g.remainingMeters.toDouble(), 3.0)
        assertEquals(220.0, g.remainingSeconds.toDouble(), 1.0)
        assertEquals(0.0, g.bearing, 1.0)         // north
        assertTrue(!g.offRoute && !g.arrived)
    }

    @Test fun mid_step_the_card_says_the_turn_ahead_not_the_road_under_the_wheels() {
        val g = OsmGuide.guide(plan, 40.0045, -3.0000)!!
        val half = kmPrefix(1) / 2
        assertEquals(0, g.stepIndex)
        assertEquals("Calle de Alpha", g.road)
        assertEquals("Gira a la derecha en Calle de Beta", g.instr)
        assertEquals(half, g.kmAlong, 0.002)
        assertEquals((plan.steps[0].kmEnd - half) * 1000, g.metersToManeuver.toDouble(), 3.0)
        assertEquals(1761 - half * 1000, g.remainingMeters.toDouble(), 3.0)
        // Half a step of 120 s plus the 100 s of the steps ahead.
        assertEquals(160.0, g.remainingSeconds.toDouble(), 1.0)
    }

    @Test fun the_rider_on_the_second_road_is_on_the_roundabout_step() {
        val g = OsmGuide.guide(plan, 40.0090, -2.9975)!!
        val g2 = RoadPois.cumulative(plan.pts)
        val km = g2[1] + RoadPois.km(plan.pts[1], plan.pts[2]) / 2
        assertEquals(1, g.stepIndex)
        assertEquals(2, g.nextIndex)
        assertEquals("Calle de Beta", g.road)
        assertEquals("En la rotonda, toma la salida 2 en Aparcamientos de Gamma", g.instr)
        assertEquals(8, g.icon)
        assertEquals(km, g.kmAlong, 0.002)
        assertEquals((plan.steps[2].kmStart - km) * 1000, g.metersToManeuver.toDouble(), 3.0)
        assertEquals(90.0, g.bearing, 1.0)         // east: the heading-up camera line
        assertEquals(1761 - km * 1000, g.remainingMeters.toDouble(), 3.0)
        assertEquals(70.0, g.remainingSeconds.toDouble(), 1.0)
    }

    @Test fun the_roundabout_entry_is_0_m_ahead() {
        val g = OsmGuide.guide(plan, 40.0090, -2.9950)!!
        // The maneuver point of the roundabout is the geometry point the steps share: the metres
        // to it are the metres the rider has left, not a rounding away.
        assertEquals(0, g.metersToManeuver)
        assertEquals(kmPrefix(2), g.kmAlong, 0.002)
        assertEquals(334.0, g.remainingMeters.toDouble(), 3.0)
        assertEquals(8, g.icon)
        assertEquals(90.0, g.bearing, 1.0)
        assertTrue(!g.arrived)
    }

    @Test fun the_destination_is_arrived_not_a_turn() {
        val g = OsmGuide.guide(plan, 40.0120, -2.9950)!!
        assertTrue("el final de la línea es llegar", g.arrived)
        assertEquals("Llega a tu destino", g.instr)
        assertEquals(11, g.icon)
        assertEquals(0, g.metersToManeuver)
        assertEquals(0, g.remainingMeters)
        assertEquals(0, g.remainingSeconds)
        assertEquals(plan.steps.lastIndex, g.nextIndex)
        assertEquals(0.0, g.bearing, 1.0)          // north, the last segment
    }

    @Test fun a_rider_2_km_off_the_line_is_off_route() {
        val g = OsmGuide.guide(plan, 40.0090, -2.9700)!!
        assertTrue("2,13 km fuera: offRoute", g.offRoute)
        assertEquals(2.13, g.offKm, 0.05)
        // The projection is clamped at the end of the line, so the km are the roundabout's, and
        // the guide does not invent a km past the destination.
        assertEquals(kmPrefix(2), g.kmAlong, 0.002)
        assertTrue("el rider fuera sigue dentro del paso que dejó", g.stepIndex in 0..plan.steps.lastIndex)
    }

    @Test fun a_rider_200_m_off_stays_on_the_route() {
        // A GPS fix a street away, a bend, a car park: the rule is the 1 km the radar watch uses,
        // so a 230 m detour is not a "fuera de la ruta" the rider hears on every bend. The point
        // is off the roundabout leg, 230 m to the west of its line.
        val g = OsmGuide.guide(plan, 40.0108, -2.9977)!!
        assertTrue(!g.offRoute)
        // 200 m is the perpendicular the projection answers (the haversine of the closest point
        // on the leg, not a flat-plane 230 m): the number that matters is that it is well under
        // the 1 km the radar watch shares, so this detour is not a leave.
        assertEquals(0.200, g.offKm, 0.01)
        assertTrue(g.offKm > 0.15)
    }

    @Test fun a_plan_without_a_line_has_no_guide() {
        assertNull(OsmGuide.guide(OsmPlan(emptyList(), emptyList(), 0, 0, emptyList()), 40.0, -3.0))
        // One point is not a line: no segment, no bearing, no km.
        val one = plan.pts.take(1)
        assertNull(OsmGuide.guide(OsmPlan(plan.steps, one, 1761, 220, listOf(0.0)), 40.0, -3.0))
    }

    @Test fun the_guide_publishes_the_payload_the_cards_already_read() {
        val g = OsmGuide.guide(plan, 40.0045, -3.0000)!!
        val t = OsmGuide.tbtOf(plan, g)
        // `maneuver` is the SDK int: an OSM route has none, and -1 is the "no icon" the cards take.
        assertEquals(-1, t.maneuver)
        assertEquals("Calle de Alpha", t.road)
        assertEquals(g.metersToManeuver, t.distanceToStepMeters)
        assertEquals(g.remainingMeters, t.remainingMeters)
        assertEquals(g.remainingSeconds, t.remainingSeconds)
        assertEquals(1761, t.totalMeters)
        assertEquals("Gira a la derecha en Calle de Beta", t.guidanceText)
        assertEquals(null, t.maneuverIcon)
    }

    @Test fun the_log_line_is_the_ride_the_field_reads() {
        val g = OsmGuide.guide(plan, 40.0045, -3.0000)!!
        val line = OsmGuide.line(g)
        assertTrue("paso 1: $line", line.startsWith("paso 1"))
        assertTrue("el paso por los metros: $line", line.contains("500 m"))
        assertTrue(line.contains("Gira a la derecha en Calle de Beta"))
        assertTrue(line.contains("rumbo 0º"))
        assertTrue(line.contains("quedan"))
    }

    @Test fun the_geometry_is_the_line_of_the_router_reply() {
        // `latLngs` is the envelope the phone and the TFT paint, and the corridor the radars and
        // the prefetch ring use, so the guide and the paint read one line.
        val pts = OsmGuide.latLngs(plan)
        assertEquals(4, pts.size)
        assertEquals(plan.pts, pts.map { it.latitude to it.longitude })
    }
}
