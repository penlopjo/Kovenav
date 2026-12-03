package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RideZoom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * El zoom variable de la cámara que posee la app (teléfono dormido): la misma regla que el SDK —
 * más cerca con el giro delante, más lejos rápido — con histéresis y el hold manual de las
 * teclas `▲▼`. Es matemática pura, así que los umbrales se cubren en el JVM: cada bando
 * (velocidad, distancia al giro), la histéresis, el hold y el techo/piso del zoom.
 *
 * La parte física (la cámara del panel real, la TFT en bike) es [hardware] — ver
 * `docs/tft-feed.md`.
 */
class RideZoomTest {

    @Before
    fun clearHold() = RideZoom.clearManual()

    private fun input(speed: Float, distance: Int) = RideZoom.Input(speed, distance)

    @Test
    fun normalRideLandsOnTheRidingZoom() {
        assertEquals(RideZoom.NORMAL_ZOOM, RideZoom.baseZoom(input(2f, -1)), 0.001f)
    }

    @Test
    fun fastRideZoomsOut() {
        assertEquals(RideZoom.FAST_ZOOM, RideZoom.baseZoom(input(5.1f, -1)), 0.001f)
    }

    @Test
    fun speedAtTheThresholdIsNotFast() {
        assertEquals(RideZoom.NORMAL_ZOOM, RideZoom.baseZoom(input(RideZoom.FAST_SPEED_MPS, -1)), 0.001f)
    }

    @Test
    fun nearTheTurnZoomsIn() {
        assertEquals(RideZoom.NEAR_MANEUVER_ZOOM, RideZoom.baseZoom(input(2f, 100)), 0.001f)
    }

    @Test
    fun nearTheTurnWinsOverFast() {
        assertEquals(RideZoom.NEAR_MANEUVER_ZOOM, RideZoom.baseZoom(input(8f, 100)), 0.001f)
    }

    @Test
    fun theManeuverBandEndsAtTheMetersRule() {
        assertEquals(RideZoom.NEAR_MANEUVER_ZOOM, RideZoom.baseZoom(input(2f, 0)), 0.001f)
        assertEquals(RideZoom.NEAR_MANEUVER_ZOOM, RideZoom.baseZoom(input(2f, 249)), 0.001f)
        assertEquals(RideZoom.NORMAL_ZOOM, RideZoom.baseZoom(input(2f, 250)), 0.001f)
    }

    @Test
    fun unknownDistanceIgnoresTheTurn() {
        assertEquals(RideZoom.NORMAL_ZOOM, RideZoom.baseZoom(input(2f, -1)), 0.001f)
    }

    @Test
    fun manualHoldKeepsTheCurrentZoom() {
        assertEquals(18f, RideZoom.targetZoom(18f, input(8f, 50), manualHoldActive = true), 0.001f)
    }

    @Test
    fun zoomsToTheBaseWithHysteresis() {
        assertEquals(RideZoom.FAST_ZOOM, RideZoom.targetZoom(RideZoom.NORMAL_ZOOM, input(6f, -1), false), 0.001f)
        assertEquals(RideZoom.NEAR_MANEUVER_ZOOM, RideZoom.targetZoom(RideZoom.NORMAL_ZOOM, input(2f, 50), false), 0.001f)
    }

    @Test
    fun smallDeltasHoldTheCurrentZoom() {
        // 16.2 vs normal 16.0: menos de histéresis — el panel no se mueve con una lectura ruidosa.
        assertEquals(16.2f, RideZoom.targetZoom(16.2f, input(2f, -1), false), 0.001f)
    }

    @Test
    fun theHoldAlsoClampsTheCurrentZoom() {
        assertEquals(RideZoom.MAX_ZOOM, RideZoom.targetZoom(25f, input(2f, -1), manualHoldActive = true), 0.001f)
        // Sin hold el objetivo manda: un zoom manual incorrecto vuelve al régimen normal.
        assertEquals(RideZoom.NORMAL_ZOOM, RideZoom.targetZoom(3f, input(2f, -1), manualHoldActive = false), 0.001f)
    }

    @Test
    fun manualHoldExpires() {
        RideZoom.markManual(1_000L)
        assertTrue(RideZoom.holdActive(8_999L))
        assertFalse(RideZoom.holdActive(9_000L))
        RideZoom.clearManual()
        assertFalse(RideZoom.holdActive(2_000L))
    }

    @Test
    fun regimeNamesTheReasonInWords() {
        assertEquals("manual", RideZoom.regime(input(2f, -1), true))
        assertEquals("frente al giro", RideZoom.regime(input(2f, 100), false))
        assertEquals("rápido", RideZoom.regime(input(6f, -1), false))
        assertEquals("normal", RideZoom.regime(input(2f, -1), false))
    }
}
