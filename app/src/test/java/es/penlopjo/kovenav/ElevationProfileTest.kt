package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.ElevationProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Todo T3.1: la regla **pura** del perfil de altitud — los km acumulados son la geometría de la
 *  app ([RoadPois.km]), la gráfica se reduce a 200 puntos conservando siempre el primero y el
 *  último, el desnivel sólo cuenta cambios de 10 m o más (el umbral de ruido no acumula las
 *  ondulaciones pequeñas), y [ElevationProfile.of] no inventa datos: sin alturas o con cuentas que
 *  no casan devuelve `null`. */
class ElevationProfileTest {

    private fun sample(km: Double, m: Double) = ElevationProfile.Sample(km, m)

    @Test
    fun `cumulativeKms starts at zero and accumulates road distances`() {
        // 0,01° de latitud ≈ 1,11 km.
        val kms = ElevationProfile.cumulativeKms(listOf(40.0 to -1.0, 40.01 to -1.0))
        assertEquals(0.0, kms[0], 1e-9)
        assertEquals(1.11, kms[1], 0.01)
    }

    @Test
    fun `downsample keeps first and last under 200`() {
        val samples = (0 until 500).map { sample(it.toDouble(), it * 2.0) }
        val out = ElevationProfile.downsample(samples)
        assertEquals(200, out.size)
        assertEquals(samples.first(), out.first())
        assertEquals(samples.last(), out.last())
    }

    @Test
    fun `downsample leaves short series alone`() {
        val samples = (0 until 50).map { sample(it.toDouble(), it.toDouble()) }
        assertEquals(samples, ElevationProfile.downsample(samples))
    }

    @Test
    fun `ascentDescent counts climbs and descents of 10 m or more`() {
        // Sube 30 y baja 20: (30, 20).
        val (asc, desc) = ElevationProfile.ascentDescent(
            listOf(sample(0.0, 0.0), sample(1.0, 30.0), sample(2.0, 10.0)),
        )
        assertEquals(30.0, asc, 1e-9)
        assertEquals(20.0, desc, 1e-9)
    }

    @Test
    fun `ascentDescent ignores noise below 10 m`() {
        // Ondulación de ±5 m alrededor de 100: el ancla no se mueve y no hay desnivel espurio.
        val (asc, desc) = ElevationProfile.ascentDescent(
            listOf(100.0, 105.0, 100.0, 105.0, 100.0).mapIndexed { i, m -> sample(i.toDouble(), m) },
        )
        assertEquals(0.0, asc, 1e-9)
        assertEquals(0.0, desc, 1e-9)
    }

    @Test
    fun `of returns null with less than two points, no heights or mismatch`() {
        assertNull(ElevationProfile.of(emptyList(), null))
        assertNull(ElevationProfile.of(listOf(40.0 to -1.0), listOf(100.0)))
        assertNull(ElevationProfile.of(listOf(40.0 to -1.0, 40.01 to -1.0), null))
        assertNull(ElevationProfile.of(listOf(40.0 to -1.0, 40.01 to -1.0), listOf(100.0)))
    }

    @Test
    fun `of builds the profile with ascent, descent and samples`() {
        // Una colina: 100 → 200 → 100 m.
        val p = ElevationProfile.of(
            listOf(40.0 to -1.0, 40.005 to -1.0, 40.01 to -1.0),
            listOf(100.0, 200.0, 100.0),
        )
        assertTrue(p != null)
        assertEquals(100.0, p!!.ascentM, 1e-9)
        assertEquals(100.0, p.descentM, 1e-9)
        assertEquals(3, p.samples.size)
        assertEquals(0.0, p.samples[0].km, 1e-9)
        assertTrue(p.samples[2].km > 0.0)
    }

    @Test
    fun `of downsamples long series but keeps the real ascent`() {
        // 500 puntos con una escalera de 1 m por punto: la gráfica se reduce a 200, pero el
        // desnivel se cuenta sobre la serie completa. El umbral de 10 m cuenta la escalera en
        // saltos de 10 (anclas en 0, 10, …, 490): 490 m de subida; los últimos 9 m no pasan el
        // umbral y no cuentan.
        val coords = (0 until 500).map { i -> (40.0 + i * 0.0001) to -1.0 }
        val heights = (0 until 500).map { it * 1.0 }
        val p = ElevationProfile.of(coords, heights)!!
        assertEquals(200, p.samples.size)
        assertEquals(490.0, p.ascentM, 1e-6)
        assertEquals(0.0, p.descentM, 1e-9)
    }

    @Test fun sample_coords_keep_ends_and_bounded_size() {
        // Pedida del rider 2026-12-26: el perfil se pide al servidor sobre la forma de la ruta,
        // muestreada: extremos siempre, ni un punto repetido, tope duro.
        val coords = (0 until 500).map { i -> (40.0 + i * 0.0001) to -1.0 }
        val sampled = ElevationProfile.sampleCoords(coords, 120)
        assertEquals(120, sampled.size)
        assertEquals(coords.first(), sampled.first())
        assertEquals(coords.last(), sampled.last())
        assertEquals(120, sampled.distinct().size)
        // Más corta que el tope: se devuelve tal cual (una parada sola no se inventa nada).
        assertEquals(coords.take(5), ElevationProfile.sampleCoords(coords.take(5), 120))
    }

    /** El contexto del rider (2026-12-26): la parada se proyecta sobre la carretera y su marca es
     *  el km y la altitud interpolados de ese punto — «en qué altura está cada elemento». */
    @Test
    fun projectOntoFindsWhereAStopSitsOnTheRoad() {
        val shape = listOf(0.0 to 0.0, 0.0 to 1.0, 0.0 to 2.0)
        val samples = listOf(
            ElevationProfile.Sample(0.0, 100.0),
            ElevationProfile.Sample(111.32, 200.0),
            ElevationProfile.Sample(222.64, 300.0),
        )
        val (km, m) = ElevationProfile.projectOnto(shape, samples, 0.0 to 1.5)!!
        assertEquals(166.98, km, 1.0)
        assertEquals(250.0, m, 1.0)
        // Un punto fuera de la línea cae en el segmento más cercano, sin salirse de sus km.
        val (km2, m2) = ElevationProfile.projectOnto(shape, samples, 1.0 to 1.5)!!
        assertEquals(166.98, km2, 1.0)
        assertEquals(250.0, m2, 1.0)
    }

    @Test
    fun projectOntoNeverInventsOnMismatchedInputs() {
        assertNull(ElevationProfile.projectOnto(listOf(0.0 to 0.0), emptyList(), 0.0 to 0.0))
        assertNull(ElevationProfile.projectOnto(listOf(0.0 to 0.0, 0.0 to 1.0), emptyList(), 0.0 to 0.0))
    }
}