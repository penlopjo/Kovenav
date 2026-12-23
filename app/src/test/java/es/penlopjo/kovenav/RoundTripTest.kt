package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.GpxKml
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.RoundTrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/** Todo T3.2 «Rutas circulares»: la geometría **pura** — el radio sale de `km / 1,3` y la
 *  circunferencia, [RoundTrip.pointAt] invierte la regla de medida de la app
 *  ([RoadPois.km]/[RoadPois.bearing]), los tres puntos son el origen y un triángulo
 *  equilátero de lado `R·√3` en los dos sentidos, y [RoundTrip.fit] acepta dentro del ±15 %,
 *  reescala el radio fuera de él y se rinde sin abusar del servidor público. */
class RoundTripTest {

    private val origin = 40.0 to -3.0

    @Test
    fun `radius comes from km over the road factor and the circle`() {
        // 13 km de camino → 10 km de circunferencia → R = 10 / 2π.
        assertEquals(10.0 / (2.0 * Math.PI), RoundTrip.radiusKm(13.0), 1e-9)
    }

    @Test
    fun `pointAt inverts the app ruler`() {
        val p = RoundTrip.pointAt(origin, 90.0, 5.0)
        assertEquals(5.0, RoadPois.km(origin, p), 1e-3)
        assertEquals(90.0, RoadPois.bearing(origin, p), 0.5)
        val n = RoundTrip.pointAt(origin, 0.0, 2.0)
        assertEquals(2.0, RoadPois.km(origin, n), 1e-3)
        assertEquals(0.0, RoadPois.bearing(origin, n), 0.5)
    }

    @Test
    fun `the first point is the origin and the three form an equilateral triangle`() {
        val pts = RoundTrip.points(origin, 30.0, clockwise = true)
        assertEquals(3, pts.size)
        assertEquals(0.0, RoadPois.km(origin, pts[0]), 1e-12)
        val side = RoundTrip.radiusKm(30.0) * sqrt(3.0) // cuerda de 120° = 2R·sin(60°) = R·√3
        assertEquals(side, RoadPois.km(pts[0], pts[1]), 0.05)
        assertEquals(side, RoadPois.km(pts[1], pts[2]), 0.05)
        assertEquals(side, RoadPois.km(pts[0], pts[2]), 0.05)
    }

    @Test
    fun `the two directions mirror and differ`() {
        val cw = RoundTrip.points(origin, 30.0, clockwise = true)
        val ccw = RoundTrip.points(origin, 30.0, clockwise = false)
        // Los dos parten del origen...
        assertEquals(0.0, RoadPois.km(origin, cw[0]), 1e-12)
        assertEquals(0.0, RoadPois.km(origin, ccw[0]), 1e-12)
        // ...y van a lados distintos del eje de salida.
        assertTrue("los dos sentidos deben dar puntos distintos", RoadPois.km(cw[1], ccw[1]) > 1.0)
    }

    @Test
    fun `a custom radius overrides km`() {
        val pts = RoundTrip.points(origin, 30.0, clockwise = true, radiusKm = 2.0)
        assertEquals(2.0 * sqrt(3.0), RoadPois.km(pts[0], pts[1]), 0.05)
    }

    @Test
    fun `fit accepts within tolerance and retries outside it`() {
        val r = RoundTrip.radiusKm(100.0)
        assertEquals(RoundTrip.Fit.Ok, RoundTrip.fit(100.0, 100.0, 1, r))
        // Dentro del ±15 % (el borde exacto cae dentro en doble: 1,15 − 1 = 0,14999…).
        assertEquals(RoundTrip.Fit.Ok, RoundTrip.fit(115.0, 100.0, 1, r))
        assertEquals(RoundTrip.Fit.Ok, RoundTrip.fit(85.5, 100.0, 1, r))
        // Fuera: el radio nuevo es el actual dividido por la ratio medida.
        val ratio = 116.0 / 100.0
        val retry = RoundTrip.fit(116.0, 100.0, 1, r) as RoundTrip.Fit.Retry
        assertEquals(r / ratio, retry.radiusKm, 1e-9)
    }

    @Test
    fun `fit gives up after MAX_TRIES or without km`() {
        val r = RoundTrip.radiusKm(100.0)
        assertEquals(RoundTrip.Fit.GiveUp, RoundTrip.fit(116.0, 100.0, RoundTrip.MAX_TRIES, r))
        assertEquals(RoundTrip.Fit.GiveUp, RoundTrip.fit(100.0, 0.0, 1, r))
        assertEquals(RoundTrip.Fit.GiveUp, RoundTrip.fit(100.0, 100.0, 1, 0.0))
        assertEquals(RoundTrip.Fit.GiveUp, RoundTrip.fit(0.0, 100.0, 1, r))
    }

    @Test
    fun `pinsOf names the loop Salida - Punto - Punto - Salida`() {
        val pts = RoundTrip.points(origin, 30.0, clockwise = true)
        val pins = RoundTrip.pinsOf(pts + origin)
        assertEquals(4, pins.size)
        assertEquals(GpxKml.coordId(origin.first, origin.second), pins[0].placeId)
        assertEquals("Salida", pins[0].primary)
        assertEquals("Punto 1", pins[1].primary)
        assertEquals("Punto 2", pins[2].primary)
        assertEquals("Salida", pins[3].primary)
        // La vuelta cierra sobre la misma clave: el SDK recibe origen → … → origen.
        assertEquals(pins[0].placeId, pins[3].placeId)
    }
}