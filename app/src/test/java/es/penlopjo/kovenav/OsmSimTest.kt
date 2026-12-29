package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OsmSim
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** La carrera simulada por la carretera del router (banco OFFROAD sin moto). */
class OsmSimTest {

    /** Dos puntos separados 1 km: cum en km, como lo publica [RoadPois.cumulative]. */
    private val pts = listOf(0.0 to 0.0, 0.0 to 1.0)
    private val cum = listOf(0.0, 1.0)

    @Test
    fun `el punto simulado avanza interpolado y se recorta a los extremos`() {
        val mid = OsmSim.at(pts, cum, 500.0)!!
        assertEquals(0.0, mid.first, 1e-9)
        assertEquals(0.5, mid.second, 1e-9)
        val start = OsmSim.at(pts, cum, -100.0)!!
        assertEquals(0.0, start.first, 1e-9)
        assertEquals(0.0, start.second, 1e-9)
        val end = OsmSim.at(pts, cum, 99_000.0)!!
        assertEquals(0.0, end.first, 1e-9)
        assertEquals(1.0, end.second, 1e-9)
    }

    @Test
    fun `una ruta de menos de dos puntos o con cum desalineado no pinta nada`() {
        assertNull(OsmSim.at(listOf(0.0 to 0.0), listOf(0.0), 100.0))
        assertNull(OsmSim.at(pts, listOf(0.0), 100.0))
        assertNull(OsmSim.at(pts, cum, Double.NaN))
    }

    @Test
    fun `un latido a 60 km h recorre 16,67 metros y no 216`() {
        assertEquals(1000.0 / 60.0, OsmSim.advance(0.0, 60f, 1f), 1e-6)
        assertEquals(250.0, OsmSim.advance(200.0, 36f, 5f), 1e-9)
    }
}