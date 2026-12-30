package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.TftKeepAlive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** El reenvío del cuadro mudo: el latido de la TFT reenvía el frame cuando el silencio pasa del
 *  umbral, para que la imagen de la moto no dependa de que algo cambie en el teléfono. */
class TftKeepAliveTest {

    @Test
    fun `con frame reciente no se reenvia nada`() {
        assertFalse(TftKeepAlive.due(1_000L, 1_000L + TftKeepAlive.QUIET_MS - 1L))
    }

    @Test
    fun `al cumplir el silencio se reenvia el cuadro`() {
        assertTrue(TftKeepAlive.due(1_000L, 1_000L + TftKeepAlive.QUIET_MS))
    }

    @Test
    fun `el silencio se mide desde el ultimo frame pintado, no desde el arranque`() {
        // Un frame real a los 10 s reinicia el reloj: a los 13 s no hay reenvío.
        assertFalse(TftKeepAlive.due(10_000L, 13_000L))
        assertTrue(TftKeepAlive.due(10_000L, 14_500L))
    }
}