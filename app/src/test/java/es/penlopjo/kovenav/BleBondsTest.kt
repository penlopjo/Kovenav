package es.penlopjo.kovenav

import es.penlopjo.kovenav.kove.BleBonds
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bonding rule that picks the bike out of the paired Bluetooth devices: a name that starts with
 * `CQKY` or `KOVE`, or contains `ThinkerRide` (the legacy Kove app name), in any case. It is the
 * pure half of `BleBonds`, tested without the Bluetooth stack: a wrong pick bonds the rider to the
 * wrong device, and the MAC that ends up in `BleClient` is the one the app dials.
 */
class BleBondsTest {

    @Test
    fun `un nombre CQKY o KOVE es la moto, con mayusculas o sin ellas`() {
        assertTrue(BleBonds.looksKove("CQKY-TBox"))
        assertTrue(BleBonds.looksKove("cqky123"))
        assertTrue(BleBonds.looksKove("KOVE 800X"))
        assertTrue(BleBonds.looksKove("kove tbox"))
    }

    @Test
    fun `ThinkerRide en cualquier parte cuenta como Kove`() {
        assertTrue(BleBonds.looksKove("ThinkerRide"))
        assertTrue(BleBonds.looksKove("my ThinkerRide device"))
        assertTrue(BleBonds.looksKove("THINKERRIDE"))
    }

    @Test
    fun `un nombre ajeno no es la moto`() {
        assertFalse(BleBonds.looksKove("WH-1000XM4"))
        assertFalse(BleBonds.looksKove("Asmax S1"))
        assertFalse(BleBonds.looksKove(""))
    }
}