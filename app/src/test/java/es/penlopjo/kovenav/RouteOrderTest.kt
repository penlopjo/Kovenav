package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The route order rules, checked on the JVM:
 *
 * - **two identical stops next to each other are refused**: pressing the same result
 *   twice (gloves, a double tap) must not add the same place twice in a row, which
 *   doubles the corridor search and sends the rider back to the same stop;
 * - the same place picked **far apart** in the route is allowed (a round trip that
 *   passes the same station twice is a legitimate route);
 * - `＋` on a corridor POI refuses a duplicate of the waypoint it would be inserted
 *   between, so the POI list cannot grow a pair of identical rows;
 * - `▲`/`▼` swap a stop with its neighbour, and an arrow that has no neighbour is a
 *   no-op (the first stop cannot go up, the destination cannot go down).
 *
 * The key is the **place id**, so a map pin (`coord:lat,lng`) and a Places place never
 * collide, and the same station with a different query text is the same stop.
 */
class RouteOrderTest {

    private fun wp(id: String) = Prediction(placeId = id, primary = id, secondary = "")

    @Test
    fun appendingTheSamePlaceAsTheLastIsRefused() {
        val r = listOf(wp("a"), wp("b"))
        val next = RouteStore.appendUnique(r, wp("b"))
        // The same list object back means "nothing was added" (the callers check `===`).
        assertSame(r, next)
    }

    @Test
    fun theSamePlaceFarApartInRouteIsAllowed() {
        val r = listOf(wp("a"), wp("b"))
        val next = RouteStore.appendUnique(r, wp("a"))
        assertTrue(next !== r)
        assertTrue(next.size == 3 && next.last().placeId == "a")
    }

    @Test
    fun insertingADuplicateOfANeighbourIsRefused() {
        val r = listOf(wp("a"), wp("c"))
        // The POI `a` would land between `a` and `c` (index 1): the neighbour above is
        // the same place, so it is refused.
        assertSame(r, RouteStore.insertUnique(r, wp("a"), 1))
        // The POI `c` would land under `c` (index 2): the neighbour below is the same.
        assertSame(r, RouteStore.insertUnique(r, wp("c"), 2))
    }

    @Test
    fun insertingADuplicateThatIsNotANeighbourIsAllowed() {
        val r = listOf(wp("a"), wp("c"))
        val next = RouteStore.insertUnique(r, wp("a"), 2)
        assertTrue(next.size == 3 && next[2].placeId == "a")
    }

    @Test
    fun movingSwapsWithTheNeighbour() {
        val r = listOf(wp("a"), wp("b"), wp("c"))
        val up = RouteStore.move(r, wp("c"), -1)
        assertTrue(up.map { it.placeId } == listOf("a", "c", "b"))
        val down = RouteStore.move(r, wp("a"), 1)
        assertTrue(down.map { it.placeId } == listOf("b", "a", "c"))
    }

    @Test
    fun movingTheFirstUpOrTheLastDownIsANoOp() {
        val r = listOf(wp("a"), wp("b"))
        assertSame(r, RouteStore.move(r, wp("a"), -1))
        assertSame(r, RouteStore.move(r, wp("b"), 1))
    }

    @Test
    fun amapPinIsNotADuplicateOfAPlacesPlace() {
        val r = listOf(wp("a"))
        val pin = Prediction(placeId = "coord:40.1,-3.5", primary = "Pinar", secondary = "")
        val next = RouteStore.appendUnique(r, pin)
        assertTrue(next.size == 2)
    }

    /** `Invertir` es la regla pura de `RouteStore`, así que la carta, el panel Ajustes y la Kove
     *  invierten la misma ruta, y la carta vacía / de una parada devuelve la **misma** lista (no hay
     *  ruta que invertir: `RouteOps.invertWp` escribe el motivo en el log y no escribe la ruta). */
    @Test
    fun invertingFlipsTheRouteAndOneStopIsNotARouteToFlip() {
        val r = listOf(wp("a"), wp("b"), wp("c"))
        assertTrue(RouteStore.invert(r).map { it.placeId } == listOf("c", "b", "a"))
        val one = listOf(wp("a"))
        assertSame(one, RouteStore.invert(one))
        val empty: List<Prediction> = emptyList()
        assertSame(empty, RouteStore.invert(empty))
    }
}
