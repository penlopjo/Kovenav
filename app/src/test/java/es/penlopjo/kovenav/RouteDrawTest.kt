package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RouteDraw
import es.penlopjo.kovenav.core.RouteDrawAction
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertEquals
import org.junit.Test

class RouteDrawTest {

    @Test
    fun `the route keeps the points that have coordinates, in order`() {
        val a = Prediction("p1", "A", "km 0")
        val b = Prediction("p2", "B", "km 5")
        val c = Prediction("p3", "C", "km 10")
        val coords = mapOf(
            "p1" to (40.0 to -3.0),
            "p2" to (40.01 to -2.99),
            "p3" to (40.02 to -2.98),
        )
        val plan = RouteDraw.plan(listOf(a, b, c), coords)
        assertEquals(RouteDrawAction.DRAW, plan.action)
        assertEquals(listOf(40.0 to -3.0, 40.01 to -2.99, 40.02 to -2.98), plan.points)
        assertEquals(listOf("A", "B", "C"), plan.names)
    }

    @Test
    fun `a stop without coordinates is not painted, and a route fully unknown clears the map`() {
        val a = Prediction("p1", "A", "km 0")
        val b = Prediction("p2", "B", "km 5")
        val plan = RouteDraw.plan(listOf(a, b), mapOf("p2" to (40.01 to -2.99)))
        assertEquals(RouteDrawAction.DRAW, plan.action)
        assertEquals(listOf(40.01 to -2.99), plan.points)

        val empty = RouteDraw.plan(listOf(a, b), emptyMap())
        assertEquals(RouteDrawAction.CLEAR, empty.action)
        assertEquals(emptyList<Pair<Double, Double>>(), empty.points)
    }

    @Test
    fun `the route card emptied asks for clear, not for an empty draw`() {
        val plan = RouteDraw.plan(emptyList(), mapOf("p1" to (40.0 to -3.0)))
        assertEquals(RouteDrawAction.CLEAR, plan.action)
        assertEquals(emptyList<String>(), plan.names)
    }
}
