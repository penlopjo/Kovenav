package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.RouteLine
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
 * The numbers are the ones a radar beside a motorway has: the camera sits on the shoulder,
 * within the 50 m roadside window, and it stands at the km of the road it is on. The corridor
 * filter is what keeps a camera on a service road, a village road or the opposite carriageway
 * out of the list.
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
        // 0.00045° of latitude off the line ≈ 50 m, the roadside window, half way along a
        // ~85 km segment. This is the form the radar corridor keeps: on the shoulder.
        val (km, off, seg) = RoadPois.projectFull(route, 40.00045, -2.5)
        assertEquals(42.6, km, 1.0)
        assertEquals(0.05, off, 0.01)
        assertEquals(90.0, seg, 1.0)
    }

    @Test
    fun radarFarFromTheRoadIsNotOnTheRoute() {
        // 0.1° of latitude north of the line ≈ 11 km off: a camera there belongs to another
        // road network, not to the road the rider is taking. The 50 m roadside filter is
        // what keeps a camera on a parallel service road out of the route marks.
        val (km, off, _) = RoadPois.projectFull(route, 40.10, -2.5)
        assertEquals(11.1, off, 0.5)
        assertTrue("a 11 km de la carretera no es un radar de este camino", off > RouteLine.RADAR_MAX_OFF_KM)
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
