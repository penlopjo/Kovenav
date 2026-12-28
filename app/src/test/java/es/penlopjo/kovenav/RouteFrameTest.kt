package es.penlopjo.kovenav

import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapCentre
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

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

    /**
     * A 100 km route whose road bends 2 km off the straight line of the two stops. Framing the
     * **stops** needs an 18 % margin to keep the bend inside; framing the **road** the SDK published
     * (`Navigator.routeSegments`, the API `NavCoordinator.routeEnvelopeOf` reads) needs 5 % and
     * keeps the same bend inside, so the route is as big as the screen allows.
     *
     * This is the envelope of the task: points per point, `MapCentre.frameOf` draws the frame that
     * fits the map, and the margin fraction depends on what the points **are**.
     */
    @Test
    fun theFrameOfTheRoadIsTighterThanTheFrameOfTheStops() {
        val stops = listOf(LatLng(0.0, 0.0), LatLng(0.0, 0.9))
        val road = stops + List(200) { i ->
            LatLng(-0.02 * (1 - abs((i - 100) / 100.0)), 0.0 + i / 200.0 * 0.9)
        }
        val onlyStops = MapCentre.frameOf(stops, marginFraction = 0.18f, minDeg = 0.02)
        val realRoad = MapCentre.frameOf(road, marginFraction = 0.05f, minDeg = 0.004)
        road.forEach { p -> assertTrue("la carretera $p sale del frame", realRoad.contains(p)) }
        val heightStops = onlyStops.northeast.latitude - onlyStops.southwest.latitude
        val heightRoad = realRoad.northeast.latitude - realRoad.southwest.latitude
        val tighter = heightRoad < heightStops
        assertTrue("la carretera manda: el frame real es más estrecho", tighter)
        // The bend is inside the frame, and the whole of the road stays inside: the frame never
        // cuts the line the SDK painted.
        val bendInside = realRoad.southwest.latitude <= -0.02 && realRoad.northeast.latitude >= 0.0
        val spanInside = realRoad.southwest.longitude <= 0.0 && realRoad.northeast.longitude >= 0.9
        assertTrue("el giro de la carretera está dentro", bendInside)
        assertTrue("el extremo de la ruta está dentro", spanInside)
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
        KoveState.routesFrame.value = 0 to ""
        KoveState.requestRoutesFrame("fin de la tanda")
        assertEquals(1, KoveState.routesFrame.value.first)
        KoveState.requestRoutesFrame("ruta elegida")
        assertEquals(2, KoveState.routesFrame.value.first)
        // La razón viaja con el contador: el último pedido es el que se lee.
        assertEquals("ruta elegida", KoveState.routesFrame.value.second)
    }
}
