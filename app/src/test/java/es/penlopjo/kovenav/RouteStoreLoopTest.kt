package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** La regla del «Cerrar ruta» (pedida del rider 2026-12-26): pura y en core (norma dura 3). */
class RouteStoreLoopTest {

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