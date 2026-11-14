package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RoadPois
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The geometry the radar management is built on, checked on the JVM:
 *
 * - the projection of a camera on the route polyline (the km it falls at, how far off
 *   the line it sits), which is what orders the radar list and what the `＋`-less radar
 *   rows show;
 * - the bearing of the segment the camera projects onto, which is what a `direction` tag
 *   is compared against;
 * - the 100° facing window: a camera that looks the other way must never alert, because
 *   alerting for it trains the rider to ignore the alerts.
 *
 * The numbers are the ones a radar beside a motorway has: the camera sits ~0.5 km off
 * the line (it is on the shoulder, not on the centreline), and it stands at the km of
 * the road it is on.
 */
class RadarMathTest {

    /** A straight road due east at latitude 40 (the test box, not a real road). */
    private val route = listOf(40.0 to -3.0, 40.0 to -2.0)

    @Test
    fun eastSegmentBearingIs90() {
        assertEquals(90.0, RoadPois.bearing(route[0], route[1]), 1.0)
    }

    @Test
    fun northSegmentBearingIs0() {
        assertEquals(0.0, RoadPois.bearing(40.0 to -3.0, 41.0 to -3.0), 1.0)
    }

    @Test
    fun radarBesideTheRoadIsProjectedAtItsKm() {
        // 0.005° of latitude off the line ≈ 0.55 km, and half way along a ~85 km segment.
        val (km, off, seg) = RoadPois.projectFull(route, 40.005, -2.5)
        assertEquals(42.6, km, 1.0)
        assertEquals(0.55, off, 0.06)
        assertEquals(90.0, seg, 1.0)
    }

    @Test
    fun radarFarFromTheRoadIsNotOnTheRoute() {
        // 0.1° of latitude north of the line ≈ 11 km off: the corridor filter (1.5 km) is
        // what keeps a camera on a service road parallel to the motorway out of the list.
        val (km, off, _) = RoadPois.projectFull(route, 40.10, -2.5)
        assertEquals(11.1, off, 0.5)
        // The km is still the km of the foot of the projection, not of the camera.
        assertEquals(42.6, km, 1.0)
    }

    @Test
    fun projectionAtTheStartOfTheRouteIsKmZero() {
        val (km, off, _) = RoadPois.projectFull(route, 40.0, -3.0)
        assertEquals(0.0, km, 0.01)
        assertEquals(0.0, off, 0.01)
    }

    @Test
    fun cameraLookingAlongTheRoadAlerts() {
        assertTrue(RadarStore.faces(90, 90.0))
        // Oblique by 45°: it still sees the rider.
        assertTrue(RadarStore.faces(135, 90.0))
        // No bearing in OSM (most Spanish radars have no `direction`): alert as if it faces.
        assertTrue(RadarStore.faces(null, 90.0))
    }

    @Test
    fun cameraLookingTheOtherWayNeverAlerts() {
        assertFalse(RadarStore.faces(270, 90.0))
        // Just past the 100° window: a side-facing camera on a service road is not a risk
        // on the motorway being ridden.
        assertFalse(RadarStore.faces(200, 90.0))
        // West is 180° away, the clear opposite.
        assertFalse(RadarStore.faces(180, 0.0))
    }

    @Test
    fun facingIsRotationalInvariant() {
        // The same relative angle on a road pointing south must give the same answer.
        assertTrue(RadarStore.faces(180 + 45, 180.0))
        assertFalse(RadarStore.faces(180 + 140, 180.0))
    }
}
