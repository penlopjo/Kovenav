package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.ProgressMark
import es.penlopjo.kovenav.core.Radar
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RouteProgress
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The progress bar geometry, checked on the JVM: the bar the rider reads during guidance
 * is laid out by these functions (the SDK's own trip progress bar lives inside the
 * `NavigationView` and its marks are not the app's to place), so what the rider sees must
 * be what is asserted here.
 *
 * The test route is a straight road due east at latitude 40, with the waypoints at
 * longitudes -3, -2, -1 (≈85.2 km apart at that latitude), so:
 * - the waypoints fall at km 0, 85.2, 170.3;
 * - the last waypoint is the **destination** (the end of the bar), not one more stop;
 * - a waypoint Places has not resolved is skipped, and the km of the ones after it
 *   follows the **resolved** points, not the route list (a route that is only half
 *   resolved after a process kill must not put every mark at the start);
 * - only **gas stations** are marked from the POI list, and only **facing** radars;
 * - the road-snapped position projects to the km the rider is at.
 */
class RouteProgressTest {

    private fun wp(id: String) = Prediction(placeId = id, primary = id, secondary = "")

    private val resolved = mapOf(
        "a" to (40.0 to -3.0),
        "b" to (40.0 to -2.0),
        "c" to (40.0 to -1.0),
    )

    private fun poi(kind: String, km: Double, lat: Double, lng: Double) =
        RoadPoi(placeId = "p$kind$km", name = "$kind at $km", lat = lat, lng = lng, kind = kind, icon = "·", kmAlong = km)

    private fun radar(km: Double, off: Double, facing: Boolean) =
        RadarOnRoute(Radar(id = 1L, lat = 40.0, lng = -2.0, limitKmh = 50, bearing = null, label = "cam"), km, off, facing)

    @Test
    fun marksAreInRouteOrderAndTheLastWaypointIsTheDestination() {
        val route = listOf(wp("a"), wp("b"), wp("c"))
        val marks = RouteProgress.marks(route, resolved, emptyList(), emptyList())
        assertEquals(3, marks.size)
        assertEquals(RouteProgress.WP, marks[0].kind)
        assertEquals(0.0, marks[0].km, 0.01)
        assertEquals(85.2, marks[1].km, 1.0)
        assertEquals(RouteProgress.DEST, marks[2].kind)
        assertEquals(170.3, marks[2].km, 1.0)
    }

    @Test
    fun aWaypointWithoutCoordinatesIsSkippedAndTheKmOfTheOnesAfterFollowsTheResolvedPoints() {
        // `b` is not resolved, so the bar is the polyline `a`→`c` (170.3 km): `c` lands at
        // the **end of the resolved line**, not at index 2 of the route list, and it is
        // the destination. A route that is only half resolved after a process kill must
        // not put every mark at the start.
        val route = listOf(wp("a"), wp("b"), wp("c"))
        val marks = RouteProgress.marks(route, mapOf("a" to (40.0 to -3.0), "c" to (40.0 to -1.0)), emptyList(), emptyList())
        assertEquals(2, marks.size)
        assertEquals(170.3, marks[1].km, 1.0)
        assertEquals(RouteProgress.DEST, marks[1].kind)
    }

    @Test
    fun gasStationsAreMarkedAndOtherPoiKindsAreNot() {
        val route = listOf(wp("a"), wp("b"))
        val pois = listOf(poi("gas", 40.0, 40.0, -2.5), poi("comida", 60.0, 40.0, -2.3))
        val marks = RouteProgress.marks(route, resolved, pois, emptyList())
        val gas = marks.filter { it.kind == RouteProgress.GAS }
        assertEquals(1, gas.size)
        assertEquals(40.0, gas[0].km, 0.01)
        // Sorted by km: gas at 40 sits between the waypoint at 0 and the one at 85.2.
        assertEquals(listOf("wp", "gas", "dest"), marks.map { it.kind })
    }

    @Test
    fun onlyRadarsThatFaceTheRiderAreMarked() {
        val route = listOf(wp("a"), wp("b"))
        val marks = RouteProgress.marks(route, resolved, emptyList(), listOf(radar(30.0, 0.5, true), radar(60.0, 0.5, false)))
        assertEquals(1, marks.count { it.kind == RouteProgress.RADAR })
        assertEquals(listOf("wp", "radar", "dest"), marks.map { it.kind })
    }

    @Test
    fun theBarNeedsTwoResolvedPoints() {
        assertEquals(0.0, RouteProgress.totalKm(mapOf("a" to (40.0 to -3.0)), listOf(wp("a"))), 0.0)
        assertEquals(emptyList<ProgressMark>(), RouteProgress.marks(listOf(wp("a")), mapOf("a" to (40.0 to -3.0)), emptyList(), emptyList()))
    }

    @Test
    fun totalKmIsTheLengthOfTheResolvedPolyline() {
        val route = listOf(wp("a"), wp("b"), wp("c"))
        assertEquals(170.3, RouteProgress.totalKm(resolved, route), 1.0)
    }

    @Test
    fun theRiderPositionProjectsToTheKmItIsAt() {
        val pts = listOf(40.0 to -3.0, 40.0 to -2.0, 40.0 to -1.0)
        // Half way between `a` and `b`.
        val km = RouteProgress.kmAt(pts, 40.0, -2.5)
        assertNotNull(km)
        assertEquals(42.6, km!!, 1.0)
        // The start and the end of the bar are clamped (a position behind the start, or
        // past the destination, does not push the marker off the bar).
        assertEquals(0.0, RouteProgress.kmAt(pts, 40.0, -4.0)!!, 0.01)
        assertEquals(170.3, RouteProgress.kmAt(pts, 40.0, 0.0)!!, 1.0)
        assertNull(RouteProgress.kmAt(listOf(40.0 to -3.0), 40.0, -3.0))
    }
}
