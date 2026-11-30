package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.core.CamSnap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaintCameraMotionTest {
    private val start = CamSnap(41.0, -4.0, 16f, 350f, 45f, 2)

    @Test
    fun interpolatesPositionAndShortestHeading() {
        val target = start.copy(lat = 41.0001, lng = -4.0002, bearing = 10f)
        val middle = PaintCameraMotion.interpolate(start, target, 0.5f)
        assertEquals(41.00005, middle.lat, 1e-8)
        assertEquals(-4.0001, middle.lng, 1e-8)
        assertEquals(0f, middle.bearing, 0.001f)
        assertEquals(target.lat, PaintCameraMotion.interpolate(start, target, 2f).lat, 1e-8)
        assertTrue(PaintCameraMotion.shouldAnimate(start, target))
    }

    @Test
    fun snapsLargeDiscontinuitiesAndDoesNotAnimateStationaryCamera() {
        assertFalse(PaintCameraMotion.shouldAnimate(start, start))
        assertFalse(PaintCameraMotion.shouldAnimate(start, start.copy(lat = 42.0)))
    }

    @Test
    fun crossesDatelineByTheShortRoute() {
        val a = start.copy(lng = 179.9999)
        val b = a.copy(lng = -179.9999)
        assertTrue(PaintCameraMotion.shouldAnimate(a, b))
        assertEquals(-180.0, PaintCameraMotion.interpolate(a, b, 0.5f).lng, 1e-8)
    }
}
