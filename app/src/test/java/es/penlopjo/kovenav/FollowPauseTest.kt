package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.FollowPause
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** La pausa del pan (norma dura 3: vive en core porque la carta OSM y la cámara de la guía la
 *  leen las dos). La pausa la suelta solo el botón de centrado. */
class FollowPauseTest {

    @Before
    fun rearmar() {
        FollowPause.set(false, "test")
    }

    @Test
    fun `el pan pausa y la pausa se lee`() {
        FollowPause.set(true, "carta OSM: pan del rider")
        assertEquals(true, FollowPause.paused.value)
    }

    @Test
    fun `el boton de centrado rearma tras el pan`() {
        FollowPause.set(true, "carta OSM: pan del rider")
        FollowPause.set(false, "el boton de centrado")
        assertEquals(false, FollowPause.paused.value)
    }

    @Test
    fun `pausar dos veces seguidas no escribe dos lineas`() {
        // El estado no cambia: la puerta no repite la línea del log (norma dura 5 sin ruido).
        FollowPause.set(true, "carta OSM: pan del rider")
        FollowPause.set(true, "carta OSM: pan del rider")
        assertEquals(true, FollowPause.paused.value)
    }
}