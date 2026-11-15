package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The slot `＋` on a **search result** takes in the route. The rule the activity composes
 * out of three pure functions (`RoadPois.project`, `RoadPois.cumulative`,
 * `RouteStore.insertUnique`): the stop is inserted **at the km of the corridor it projects
 * to**, not at the end of the ride, so a station 40 km into a 250 km route lands between
 * the two waypoints that bracket km 40.
 *
 * The corridor here is four stops on the parallel 40º N, 1º of longitude apart
 * (~83 km each): the insertion index is the first waypoint whose cumulative km is **past**
 * the stop's km, so
 *
 * - a station between stop 2 and stop 3 goes **before** stop 3;
 * - a station past the last waypoint **is** the destination (the index is the list size);
 * - a station just after the rider is the **second** stop, never the destination.
 *
 * A station whose coordinates are unknown cannot be projected at all, and the activity
 * appends it at the end and names the case in the log: this test is the positioned case.
 */
class StopInsertionTest {

    private fun wp(id: String) = Prediction(placeId = id, primary = id, secondary = "")

    /** A map-style pin: the synthetic `coord:lat,lng` id, so it has coordinates on its own. */
    private fun pin(name: String, lat: Double, lng: Double) =
        Prediction(placeId = "coord:$lat,$lng", primary = name, secondary = "")

    private val pts = listOf(40.0 to -3.0, 40.0 to -2.0, 40.0 to -1.0, 40.0 to 0.0)

    /** The rule of the activity, in one line: the index the stop is inserted at. */
    private fun slotOf(lat: Double, lng: Double): Int {
        val (kmAlong, _) = RoadPois.project(pts, lat, lng)
        val cum = RoadPois.cumulative(pts)
        return cum.indexOfFirst { it > kmAlong }.takeIf { it >= 0 } ?: pts.size
    }

    @Test
    fun aStationBetweenTwoStopsIsInsertedBeforeTheOneThatFollowsIt() {
        // -1.5º is ~125 km into the corridor: between stop 2 (83 km) and stop 3 (166 km).
        val idx = slotOf(40.0, -1.5)
        assertEquals(2, idx)
        val r = listOf(wp("a"), wp("b"), wp("c"), wp("d"))
        val next = RouteStore.insertUnique(r, pin("parada", 40.0, -1.5), idx)
        assertEquals(5, next.size)
        assertEquals("parada", next[2].primary)
        // The destination stays the destination: the stop did not jump to the end.
        assertEquals("d", next.last().primary)
    }

    @Test
    fun aStationPastTheLastStopIsTheDestination() {
        val idx = slotOf(40.0, 1.0)
        assertEquals(pts.size, idx)
        val r = listOf(wp("a"), wp("b"), wp("c"), wp("d"))
        val next = RouteStore.insertUnique(r, pin("parada", 40.0, 1.0), idx)
        assertEquals("parada", next.last().primary)
    }

    @Test
    fun aStationJustAfterTheRiderIsTheSecondStop() {
        val idx = slotOf(40.0, -2.98)
        assertEquals(1, idx)
        val r = listOf(wp("a"), wp("b"), wp("c"), wp("d"))
        val next = RouteStore.insertUnique(r, pin("parada", 40.0, -2.98), idx)
        assertEquals("parada", next[1].primary)
    }
}
