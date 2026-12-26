package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Las reglas de parada del rider 2026-12-26: puras y en core (norma dura 3). */
class RouteStoreLoopTest {

    @Test fun prepend_puts_the_rider_position_first() {
        // El rider está en el punto de salida: su posición es el origen, no la última parada.
        val a = Prediction("coord:41.65000,-4.78000", "Carretera de Valladolid", "")
        val b = Prediction("coord:41.90000,-4.90000", "Valladolid", "")
        val me = Prediction("coord:40.41678,-3.70379", "Mi posición", "")
        val next = RouteStore.prependUnique(listOf(a, b), me)
        assertEquals("coord:40.41678,-3.70379", next.first().placeId)
        assertEquals(3, next.size)
        // Duplicado: si ya es la primera parada, no se añade.
        assertEquals(next, RouteStore.prependUnique(next, me))
    }

    @Test fun loop_closed_when_last_stop_returns_to_first() {
        val a = Prediction("coord:41.65000,-4.78000", "Inicio", "")
        val b = Prediction("place:b", "Medio", "")
        val back = Prediction("coord:41.650001,-4.780000", "Inicio (vuelta al inicio)", "")
        RouteStore.rememberCoord(a.placeId, 41.65, -4.78)
        RouteStore.rememberCoord(b.placeId, 41.90, -4.90)
        RouteStore.rememberCoord(back.placeId, 41.650001, -4.78)
        assertFalse(RouteStore.loopClosed(listOf(a, b)))
        assertTrue(RouteStore.loopClosed(listOf(a, b, back)))
        // Una parada sola no es un círculo cerrado: no hay último que comparar.
        assertFalse(RouteStore.loopClosed(listOf(a)))
    }
}