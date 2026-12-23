package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.CurveAhead
import org.junit.Assert.assertEquals
import org.junit.Test

/** Todo T2.6: la regla de las curvas peligrosas, **pura** (la carretera llega ya elegida por
 *  `RouteRoad.of`; aquí se da directa). Curvas, rectas, hairpins y escuinas; el remuestreo a
 *  ~20 m; y la ventana de aviso que crece con la velocidad pero nunca baja de 150 m. Los
 *  umbrales ([CurveAhead.CURVE_ANGLE_DEG], el suelo de antelación) se ajustan en campo. */
class CurveAheadTest {

    /** Camino recto al norte: [steps] tramos de ~20 m (0,00018° de latitud ≈ 20 m en el ecuador). */
    private fun straight(steps: Int): List<Pair<Double, Double>> =
        (0..steps).map { it * 0.00018 to 0.0 }

    @Test
    fun `a straight road has no curves`() {
        assertEquals(emptyList<Double>(), CurveAhead.curveStartKms(straight(25)))
    }

    @Test
    fun `resample keeps twenty meter spacing`() {
        val s = CurveAhead.resample(straight(5))
        assertEquals(6, s.size) // 0, 20, 40, 60, 80, 100 m
        assertEquals(0.0, s.first().km, 1e-9)
        for (i in 1 until s.size) {
            assertEquals(0.02, s[i].km - s[i - 1].km, 1e-9)
        }
    }

    @Test
    fun `a right angle is one curve at its kilometer`() {
        // ~200 m al norte y ~200 m al este: el giro a 90° es una curva en el km ~0,20.
        val north = straight(10)
        val road = north + (1..10).map { 10 * 0.00018 to it * 0.00018 }
        val starts = CurveAhead.curveStartKms(road)
        assertEquals(1, starts.size)
        assertEquals(0.20, starts[0], 0.005)
    }

    @Test
    fun `a hairpin is one curve, not three`() {
        // ~100 m al norte, cabeza de 20 m al este y ~100 m al sur: el cambio de 180° reparte
        // varios puntos de curva consecutivos, y son UNA curva.
        val road = straight(5) +
            listOf(5 * 0.00018 to 0.00018) +
            (4 downTo 0).map { it * 0.00018 to 0.00018 }
        assertEquals(1, CurveAhead.curveStartKms(road).size)
    }

    @Test
    fun `an s bend with two sharp corners is two curves`() {
        // ~100 m al norte, ~60 m al este, ~60 m al norte: dos escuinas separadas, dos curvas.
        val n0 = 5 * 0.00018
        val road = straight(5) +
            (1..3).map { n0 to it * 0.00018 } +
            (1..3).map { n0 + it * 0.00018 to 3 * 0.00018 }
        val starts = CurveAhead.curveStartKms(road)
        assertEquals(2, starts.size)
        assertEquals(0.10, starts[0], 0.03)
        assertEquals(0.16, starts[1], 0.03)
    }

    @Test
    fun `lookahead never goes under 150 m and grows with speed`() {
        assertEquals(150.0, CurveAhead.lookaheadM(0f), 1e-9)
        assertEquals(150.0, CurveAhead.lookaheadM(50f), 1e-9)
        assertEquals(270.0, CurveAhead.lookaheadM(90f), 1e-9)
        assertEquals(360.0, CurveAhead.lookaheadM(120f), 1e-9)
    }

    @Test
    fun `inWindow picks the curves between the rider and the lookahead`() {
        val curves = listOf(0.20, 0.50)
        assertEquals(listOf(0), CurveAhead.inWindow(curves, 0.10, 270.0)) // 0,10..0,37
        assertEquals(listOf(0, 1), CurveAhead.inWindow(curves, 0.19, 350.0)) // 0,185..0,54
        // La curva 4 m por detrás sigue en la ventana: el aviso cae cuando se llega, no antes.
        assertEquals(listOf(0), CurveAhead.inWindow(curves, 0.204, 270.0))
        assertEquals(listOf(1), CurveAhead.inWindow(curves, 0.30, 270.0)) // 0,295..0,57
        assertEquals(emptyList<Int>(), CurveAhead.inWindow(curves, 0.80, 270.0))
    }
}