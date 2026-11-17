package es.penlopjo.kovenav

import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapCentre
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The framing the routes ask for: the whole route inside the visible part of the map.
 *
 * The app cannot ask for the exact route: the public Navigation SDK publishes the km and the
 * minutes of the route it computed, plus the points the rider has driven, and **no** polyline,
 * so the rectangle the app knows is the rectangle of the stops ([MapCentre.frameOf] grows it).
 * The camera padding (the pill, the tile column, the cards) is what turns that rectangle into
 * the visible area, and the request of the framing is a Flow, so the phone and the bike screen
 * see the same framing from the same press.
 *
 * The field bug this guards: `Calcular` drew the route on the map and the camera stayed parked
 * where it was, so the rider read the numbers of the list and never saw the route; pressing a
 * row painted a route with its end outside the screen.
 */
class RouteFrameTest {

    /** The bounds of two stops are grown, and the detour that leaves the straight line is inside. */
    @Test
    fun theFrameOfARouteIsTheStopsGrownSoTheRoadStaysInside() {
        val a = LatLng(40.0, -3.0)
        val b = LatLng(40.4, -4.0)
        val box = MapCentre.frameOf(listOf(a, b))
        assertTrue("the start is inside", box.contains(a))
        assertTrue("the destination is inside", box.contains(b))
        val margin = box.northeast.latitude - b.latitude
        // The larger span is the longitude (1,0° from −3,0 to −4,0), so the growth is 0,18° of
        // lat and of lng: the rectangle of the stops grown by 18%. The margin is a `Float` (the
        // fraction parameter is a Float), so the tolerance is the float step, not 0.
        assertEquals(0.18, margin, 1e-6)
        // A road that arcs 1,5 km west of the western stop (≈0,015° of longitude) is inside.
        assertTrue("the arc outside the stops is inside the frame", box.contains(LatLng(40.2, -4.015)))
    }

    /** One stop: the span is 0, so the floor margin (≈2 km) is the frame. */
    @Test
    fun oneStopStillGetsAFrame() {
        val p = LatLng(41.38, 2.17)
        val box = MapCentre.frameOf(listOf(p))
        val span = box.northeast.latitude - box.southwest.latitude
        assertEquals(0.04, span, 1e-9)
        assertTrue(box.contains(p))
    }

    /** A frame grown past 180° E comes back into the world (the same rule as the pan). */
    @Test
    fun theFrameNeverWrapsAroundTheWorld() {
        val box = MapCentre.frameOf(listOf(LatLng(40.0, 179.95)))
        assertTrue("east stays east", box.northeast.longitude <= 180.0)
        assertTrue("west stays west", box.southwest.longitude >= -180.0)
    }

    /** The framing is a counter: two presses frame twice, and the app-start value is not a press. */
    @Test
    fun theRoutesAskForTheFramingTwiceAndTheAppStartIsNotAPress() {
        KoveState.routesFrame.value = 0
        KoveState.requestRoutesFrame("fin de la tanda")
        assertEquals(1, KoveState.routesFrame.value)
        KoveState.requestRoutesFrame("ruta elegida")
        assertEquals(2, KoveState.routesFrame.value)
    }
}
