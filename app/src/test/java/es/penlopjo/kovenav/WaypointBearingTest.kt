package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.WaypointBearing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Todo T2.1: la regla del rumbo a la siguiente parada (parte pura). El cableado Android (las
 *  paradas de `RouteOps.routePoints`, la posición de `KoveState.position` y el rumbo de
 *  `RideFix.bearingDeg`) se ve en campo; aquí se fija la regla: la primera por delante en orden de
 *  ruta, las alcanzadas/detrás no son el objetivo, y la flecha se pliega en 0/360. */
class WaypointBearingTest {

    private val pos = 40.0 to 0.0

    @Test
    fun `the next stop is the first one ahead in route order, not the closest`() {
        // Rider hacia el norte: la parada 0 está al sur (detrás, se salta), la 1 al norte (objetivo).
        val stops = listOf(39.9 to 0.0, 40.1 to 0.0, 40.2 to 0.0)
        val next = WaypointBearing.next(stops, pos, course = 0.0)
        assertEquals(1, next?.index)
        assertEquals(0.0, next?.bearingDeg!!, 1e-6)
        assertEquals(0.0, next?.arrowDeg!!, 1e-6) // en frente
    }

    @Test
    fun `a reached stop is no longer the target`() {
        // La parada 0 está justo donde el rider (dentro de los 30 m): el objetivo es la 1.
        val stops = listOf(40.0 to 0.0, 40.1 to 0.0)
        assertEquals(1, WaypointBearing.next(stops, pos, course = 0.0)?.index)
    }

    @Test
    fun `the target changes as the rider passes a stop`() {
        val stops = listOf(40.05 to 0.0, 40.15 to 0.0)
        // Rider al sur de las dos: el objetivo es la 0.
        assertEquals(0, WaypointBearing.next(stops, 40.0 to 0.0, course = 0.0)?.index)
        // Rider entre las dos: la 0 quedó detrás, el objetivo es la 1.
        assertEquals(1, WaypointBearing.next(stops, 40.10 to 0.0, course = 0.0)?.index)
    }

    @Test
    fun `a stop behind or no route at all pay no target`() {
        assertNull(WaypointBearing.next(listOf(39.9 to 0.0), pos, course = 0.0)) // al sur
        assertNull(WaypointBearing.next(emptyList(), pos, course = 0.0))         // sin paradas
    }

    @Test
    fun `the relative arrow folds at 0 and 360`() {
        val north = 40.1 to 0.0 // bearing 0° desde (40, 0)
        // Rider con rumbo 350°: una parada de bearing 0° está 10° a la derecha (flecha +10, no -350).
        assertEquals(10.0, WaypointBearing.next(listOf(north), pos, course = 350.0)?.arrowDeg!!, 1e-6)
        // Rider con rumbo 10°: la misma parada está 10° a la izquierda (flecha -10).
        assertEquals(-10.0, WaypointBearing.next(listOf(north), pos, course = 10.0)?.arrowDeg!!, 1e-6)
        // Rider hacia el sur (180°): la parada del norte está detrás (flecha ±180, no por delante).
        assertNull(WaypointBearing.next(listOf(north), pos, course = 180.0))
        // Un rumbo fuera de [0, 360) se normaliza: 370° es 10°, y la parada queda a -10° (izquierda).
        assertEquals(-10.0, WaypointBearing.next(listOf(north), pos, course = 370.0)?.arrowDeg!!, 1e-6)
    }
}