package es.penlopjo.kovenav

import es.penlopjo.kovenav.kove.bleReconnectDelayMs
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The BLE reconnect backoff, split out of `BleClient.scheduleReconnect` into a pure formula so the
 * sequence the rider feels after a dropped link is pinned without a GATT stack: 1 s, 2 s, 4 s, 8 s
 * on the first four attempts, then capped at 16 s for as long as the bike stays out of reach.
 */
class BleReconnectTest {

    @Test
    fun `el backoff arranca en 1 s y dobla hasta 8 s`() {
        assertEquals(1000L, bleReconnectDelayMs(0))
        assertEquals(2000L, bleReconnectDelayMs(1))
        assertEquals(4000L, bleReconnectDelayMs(2))
        assertEquals(8000L, bleReconnectDelayMs(3))
    }

    @Test
    fun `desde el intento 4 el backoff se queda en 16 s`() {
        assertEquals(16000L, bleReconnectDelayMs(4))
        assertEquals(16000L, bleReconnectDelayMs(5))
        assertEquals(16000L, bleReconnectDelayMs(100))
    }
}