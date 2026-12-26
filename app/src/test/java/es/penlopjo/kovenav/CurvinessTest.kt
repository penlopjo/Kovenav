package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.Curviness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Todo T3.3 «Puntuar curvas en las alternativas»: la regla **pura** de [Curviness] — grados de
 * cambio de rumbo por km, sin contar giros de cruce. La rejilla es la de [CurveAhead.resample]
 * (~20 m) y la regla de rumbo la de [CurveAhead.headingDelta]: una sola geometría para la app.
 */
class CurvinessTest {

    private val lat0 = 42.0
    private val lng0 = -3.5

    /** Puntos a lo largo de un arco de `radiusM` metros y `sweepDeg` grados: empieza en
     *  (lat0, lng0) con rumbo este y gira a la izquierda; el giro total es [sweepDeg]. */
    private fun arc(radiusM: Double, sweepDeg: Double, steps: Int): List<Pair<Double, Double>> {
        val latC = lat0 + radiusM / 111_320.0
        val out = mutableListOf<Pair<Double, Double>>()
        for (k in 0..steps) {
            val th = Math.toRadians(sweepDeg * k / steps)
            val lat = latC - radiusM * Math.cos(th) / 111_320.0
            val lng = lng0 + radiusM * Math.sin(th) / (111_320.0 * Math.cos(Math.toRadians(lat0)))
            out += lat to lng
        }
        return out
    }

    /** 10 km de línea recta al este: la puntuación es ~0. */
    @Test
    fun aStraightRoadScoresNearZero() {
        val road = listOf(lat0 to lng0, lat0 to (lng0 + 0.09))
        val score = Curviness.scoreOf(road)
        assertTrue("recta puntuó $score", score != null && score < 0.5)
    }

    /** Un giro de 90° (una esquina) **no** se cuenta: pasa el umbral de giro de cruce y la
     *  puntuación sigue ~0. */
    @Test
    fun anIsolatedCrossTurnIsNotCounted() {
        val d = 500.0 / 111_320.0
        val road = listOf(
            lat0 to lng0,
            lat0 to (lng0 + d),      // 500 m al este
            (lat0 + d) to (lng0 + d), // 500 m al norte: la esquina de 90°
        )
        val score = Curviness.scoreOf(road)
        assertTrue("esquina aislada puntuó $score", score != null && score < 1.0)
    }

    /** Dos esquinas de 90° separadas por recta: las dos pasan el umbral y ninguna se cuenta. */
    @Test
    fun twoIsolatedCrossTurnsScoreZero() {
        val d = 500.0 / 111_320.0
        val road = listOf(
            lat0 to lng0,
            lat0 to (lng0 + d),
            (lat0 + d) to (lng0 + d),
            (lat0 + d) to (lng0 + 2 * d),
        )
        val score = Curviness.scoreOf(road)
        assertTrue("dos esquinas puntuaron $score", score != null && score < 1.0)
    }

    /** Una flexión sostenida de 90° en 1 km (arco de radio ~637 m) puntuó ~90 °/km: la suma de
     *  deltas es el giro total, partido entre los km. */
    @Test
    fun aSustainedBendScoresItsTotalTurnPerKm() {
        val road = arc(636.62, 90.0, 200)
        val score = Curviness.scoreOf(road)
        assertTrue("flexión de 90°/km puntuó $score", score != null && score in 70.0..110.0)
    }

    /** La puntuación son grados **por km**: el mismo giro de 90° en el doble de camino (radio
     *  doble, ~2 km) puntuó la mitad. */
    @Test
    fun theSameTurnOverTwiceTheRoadScoresHalf() {
        val short = Curviness.scoreOf(arc(636.62, 90.0, 200))
        val long = Curviness.scoreOf(arc(1273.24, 90.0, 400))
        assertTrue("giro corto puntuó $short", short != null && short in 70.0..110.0)
        assertTrue("giro largo puntuó $long", long != null && long in 35.0..55.0)
    }

    /** Una horquilla **con radio** (180° en ~94 m) es flexión sostenida: sus deltas consecutivos
     *  se conservan y la puntuación es altísima (~1900 °/km). */
    @Test
    fun aRoundHairpinKeepsItsDegrees() {
        val score = Curviness.scoreOf(arc(30.0, 180.0, 60))
        assertTrue("horquilla puntuó $score", score != null && score > 1000.0)
    }

    /** Sin carretera que medir no hay puntuación: la regla devuelve `null` y quien llama lo dice. */
    @Test
    fun nothingToMeasureIsNull() {
        assertNull(Curviness.scoreOf(emptyList()))
        assertNull(Curviness.scoreOf(listOf(lat0 to lng0)))
        assertNull(Curviness.scoreOf(listOf(lat0 to lng0, lat0 to lng0)))
    }

    /** La rejilla manda: una carretera con el mismo giro pero puntos muy juntos o muy separados
     *  puntuó lo mismo dentro de la tolerancia (el ángulo no depende de la densidad). */
    @Test
    fun theScoreDoesNotDependOnPointDensity() {
        val dense = arc(636.62, 90.0, 400)
        val sparse = dense.filterIndexed { i, _ -> i % 8 == 0 }
        val a = Curviness.scoreOf(dense)
        val b = Curviness.scoreOf(sparse)
        assertTrue("densa $a, rala $b", a != null && b != null && kotlin.math.abs(a - b) < 10.0)
    }

    /** Los km de la fila son los km de la carretera: un segmento de 1° de latitud mide ~111 km,
     *  y con menos de dos puntos es 0 — la fila nunca pinta un km que la geometría no tiene
     *  (parte del rider 2026-12-26: el SDK leía 0 km sobre una ida y vuelta de ~300 km). */
    @Test
    fun kmOfMeasuresTheRoadAndNeverInvents() {
        assertEquals(0.0, Curviness.kmOf(emptyList()), 1e-9)
        assertEquals(0.0, Curviness.kmOf(listOf(40.0 to -4.0)), 1e-9)
        assertEquals(111.32, Curviness.kmOf(listOf(40.0 to -4.0, 41.0 to -4.0)), 0.5)
    }

    /** Sanity del helper: el arco de 90° mide ~1 km (radio 636.62 m). */
    @Test
    fun theArcHelperMeasuresWhatItClaims() {
        val road = arc(636.62, 90.0, 200)
        val km = es.penlopjo.kovenav.core.RoadPois.cumulative(road).last()
        assertEquals(1.0, km, 0.02)
    }
}