package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OpenRally
import es.penlopjo.kovenav.core.RoadbookGen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lote 3 de T4.2: el roadbook generado desde la geometría. */
class RoadbookGenTest {
    // Cuadrado: norte, este, sur — un giro en cada esquina.
    private val square = listOf(
        40.0 to -3.0,
        40.009 to -3.0,
        40.009 to -3.009,
        40.0 to -3.009,
    )
    private val straight = listOf(40.0 to -3.0, 40.009 to -3.0, 40.018 to -3.0)

    @Test
    fun `el bearing señala norte, este, sur y oeste`() {
        assertEquals(0.0, RoadbookGen.bearing(40.0, -3.0, 41.0, -3.0), 0.001)
        assertEquals(90.0, RoadbookGen.bearing(40.0, -3.0, 40.0, -2.999), 0.001)
        assertEquals(180.0, RoadbookGen.bearing(40.0, -3.0, 39.0, -3.0), 0.001)
        assertEquals(270.0, RoadbookGen.bearing(40.0, -3.0, 40.0, -3.001), 0.001)
    }

    @Test
    fun `el giro lleva signo y en recta es cero`() {
        assertNull(RoadbookGen.turnDelta(square, 0))
        assertNull(RoadbookGen.turnDelta(square, 3))
        // el cuadrado gira a la izquierda (norte → occidente): giro negativo
        assertEquals(-90.0, RoadbookGen.turnDelta(square, 1) ?: 0.0, 0.001)
        assertEquals(0.0, RoadbookGen.turnDelta(straight, 1) ?: -1.0, 0.001)
    }

    @Test
    fun `los giros salen en las esquinas con magnitud`() {
        assertEquals(listOf(1, 2), RoadbookGen.turns(square))
        assertTrue(RoadbookGen.turns(straight).isEmpty())
    }

    @Test
    fun `una circunvalación cuadrada no es rotonda`() {
        assertTrue(RoadbookGen.roundabouts(square).isEmpty())
    }

    @Test
    fun `un bucle con cuerda corta es rotonda o horquilla`() {
        val loop = listOf(
            40.0 to -3.0,
            40.0002 to -3.0,
            40.0002 to -2.99985,
            40.00005 to -2.99985,
            40.00005 to -3.0,
        )
        val r = RoadbookGen.roundabouts(loop)
        assertEquals(1, r.size)
        assertTrue(r[0].third >= 180.0)
        assertTrue(RoadbookGen.chordM(loop, r[0].first, r[0].second) <= RoadbookGen.ROUNDABOUT_CHORD_M)
    }

    @Test
    fun `el tulipán y la nota llevan el ángulo real`() {
        assertEquals("↑", RoadbookGen.arrow(0.0))
        assertEquals("→", RoadbookGen.arrow(72.0))
        assertEquals("←", RoadbookGen.arrow(-72.0))
        assertEquals("giro a la derecha (72°)", RoadbookGen.label(72.0))
        assertEquals("giro cerrado a la izquierda (120°)", RoadbookGen.label(-120.0))
    }

    @Test
    fun `el libro deja salida, giros y meta en orden`() {
        val book = RoadbookGen.book(square)
        assertEquals(listOf("Salida", null, null, "Meta"), book.rows.map { it.name })
        assertEquals("metric", book.units)
        assertTrue(book.rows.last().distance > book.rows.first().distance)
        assertEquals(1, book.rows[1].tulip?.length ?: 0)
    }

    @Test
    fun `el GPX sale y vuelve por el parser`() {
        val book = RoadbookGen.book(square)
        val back = OpenRally.parse(RoadbookGen.gpxText(book))
        assertEquals(book.rows.map { it.distance }, back.rows.map { it.distance })
        assertEquals(book.rows.map { it.name }, back.rows.map { it.name })
        assertEquals(book.rows.map { it.tulip }, back.rows.map { it.tulip })
        assertEquals(book.rows.map { it.notes }, back.rows.map { it.notes })
        assertEquals("metric", back.units)
        assertEquals(book.total, back.total)
    }
}