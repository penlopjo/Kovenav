package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.Geo
import es.penlopjo.kovenav.core.RoadbookGen
import es.penlopjo.kovenav.core.TrackGuide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lote G1 de §3.2: la guía turn-by-turn sacada del track, sin convertirlo en ruta. */
class TrackGuideTest {

    private val straight = listOf(
        41.0 to 0.0,
        41.0045 to 0.0,
        41.0090 to 0.0,
    )

    /** Una L: unakm al norte y vuelta a este; el giro está en el punto 1. */
    private val lShape = listOf(
        41.0 to 0.0,
        41.0090 to 0.0,
        41.0090 to 0.0090,
    )

    @Test
    fun `un track recto no trae giro y la guía queda en silencio`() {
        assertNull(TrackGuide.step(straight, 41.002, 0.0))
    }

    @Test
    fun `la L dice el giro que viene con sus metros a lo largo del track`() {
        val step = TrackGuide.step(lShape, 41.002, 0.0) ?: return assertEquals(0, 1)
        assertEquals(1, step.turnIndex)
        // La distancia se mide del punto más cercano del track al giro: con un track denso (el
        // caso real) el error es un tramo; con estos tres puntos, el tramo entero.
        val expected = Geo.meters(41.0, 0.0, 41.0090, 0.0)
        assertEquals(expected, step.meters, 5.0)
        val delta = RoadbookGen.turnDelta(lShape, 1) ?: return assertEquals(0, 1)
        assertEquals(RoadbookGen.arrow(delta), step.arrow)
        assertEquals(RoadbookGen.label(delta), step.label)
        assertEquals(0, step.passed)
    }

    @Test
    fun `el punto más cercano manda y los metros se descuentan`() {
        val (from, m) = TrackGuide.nearest(lShape, 41.0088, 0.0002)
        assertEquals(1, from)
        assertTrue(m < 60.0)
        // Desde el punto 1 (justo el giro) no viene giro: la L ya lo hizo.
        assertNull(TrackGuide.nextTurn(lShape, 1))
    }

    @Test
    fun `los cumulativos suman los metros por tramos`() {
        val prefix = TrackGuide.prefix(lShape)
        assertEquals(0.0, prefix[0], 0.0001)
        val leg = Geo.meters(41.0, 0.0, 41.0090, 0.0) + Geo.meters(41.0090, 0.0, 41.0090, 0.0090)
        assertEquals(leg, prefix[2], 0.5)
    }
}