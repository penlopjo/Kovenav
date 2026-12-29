package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OpenRally
import es.penlopjo.kovenav.core.RoadbookStrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lote 2a de T4.2: las reglas puras de la tira del roadbook. */
class RoadbookStripTest {
    private fun row(d: Double, lat: Double = 0.0, lon: Double = 0.0) =
        OpenRally.Row(distance = d, lat = lat, lon = lon)

    private val rows = listOf(row(0.0), row(1.0), row(2.5), row(4.0))

    @Test
    fun `la fila actual es la última ya recorrida`() {
        assertEquals(0, RoadbookStrip.currentIndex(rows, 0.0))
        assertEquals(1, RoadbookStrip.currentIndex(rows, 1.0))
        assertEquals(2, RoadbookStrip.currentIndex(rows, 2.5))
        assertEquals(2, RoadbookStrip.currentIndex(rows, 3.9))
        assertEquals(0, RoadbookStrip.currentIndex(rows, -1.0))
    }

    @Test
    fun `la fila siguiente y el hueco que la separan`() {
        assertEquals(4.0, RoadbookStrip.nextRow(rows, 2)?.distance ?: 0.0, 0.0001)
        assertEquals(1.5, RoadbookStrip.gapToNext(rows, 2, 2.5), 0.0001)
        assertNull(RoadbookStrip.nextRow(rows, 3))
        assertEquals(0.0, RoadbookStrip.gapToNext(rows, 3, 4.0), 0.0001)
    }

    @Test
    fun `una fila sin coordenadas no permite avance por GPS`() {
        assertFalse(RoadbookStrip.hasCoords(row(0.0)))
        assertTrue(RoadbookStrip.hasCoords(row(0.0, 40.1, -3.2)))
        val sinCoords = listOf(row(0.0), row(1.0))
        assertEquals(0, RoadbookStrip.advanceByGps(sinCoords, 0, 40.0, -3.0))
        val conCoords = listOf(row(0.0, 40.0, -3.0), row(1.0, 40.001, -3.0))
        assertEquals(1, RoadbookStrip.advanceByGps(conCoords, 0, 40.0, -3.0))
    }

    @Test
    fun `el GPS avanza sólo dentro del radio de llegada`() {
        val cerca = listOf(row(0.0, 40.0, -3.0), row(1.0, 40.0005, -3.0))
        val lejos = listOf(row(0.0, 40.0, -3.0), row(1.0, 40.05, -3.0))
        assertEquals(1, RoadbookStrip.advanceByGps(cerca, 0, 40.0, -3.0))
        assertEquals(0, RoadbookStrip.advanceByGps(lejos, 0, 40.0, -3.0))
    }

    @Test
    fun `la ventana recorta la tira por los dos lados`() {
        assertEquals(listOf(2.5, 4.0), RoadbookStrip.visibleWindow(rows, 2, 5).map { it.distance })
        assertEquals(listOf(0.0, 1.0), RoadbookStrip.visibleWindow(rows, -1, 2).map { it.distance })
        assertTrue(RoadbookStrip.visibleWindow(rows, 0, 0).isEmpty())
        assertTrue(RoadbookStrip.visibleWindow(emptyList(), 0, 3).isEmpty())
    }

    @Test
    fun `la hoja marca la viñeta actual y recorta la tira`() {
        val win = RoadbookStrip.sheetWindow(rows, 2)
        assertEquals(3, win.size)
        assertEquals(1, win.indexOfFirst { it.current })
        assertEquals(1.0, win[0].row.distance, 0.0)
        assertEquals(4.0, win[2].row.distance, 0.0)
        // En los bordes la hoja se recorta, no se rellena con nada.
        assertEquals(4, RoadbookStrip.sheetWindow(rows, 0).size)
        assertEquals(2, RoadbookStrip.sheetWindow(rows, 3).size)
        assertEquals(0, RoadbookStrip.sheetWindow(emptyList(), 0).size)
    }

    fun `una nota con marca svg del tulipan no es etiqueta`() {
        val drawing = OpenRally.Row(
            distance = 0.6,
            lat = 0.0,
            lon = 0.0,
            name = null,
            markers = emptyList(),
            tulip = "<svg><img/></svg>",
            notes = "<svg><img href=\"data:x\"/></svg>",
            showCoordinates = false,
        )
        assertEquals("", RoadbookStrip.labelOf(drawing))
        val words = drawing.copy(notes = "cruza la rotonda")
        assertEquals("cruza la rotonda", RoadbookStrip.labelOf(words))
        // El export TerraPirata mete el PNG del tulipán también en notes: eso no es etiqueta.
        val pngNote = drawing.copy(notes = "data:image/png;base64,iVBORw0KGgo=")
        assertEquals("", RoadbookStrip.labelOf(pngNote))
    }

    fun `el indice efectivo suma la corrección manual y recorta`() {
        assertEquals(3, RoadbookStrip.effectiveIndex(2, 1, rows.size))
        assertEquals(0, RoadbookStrip.effectiveIndex(2, -5, rows.size))
        assertEquals(3, RoadbookStrip.effectiveIndex(2, 10, rows.size))
    }

    @Test
    fun `la firma de la tira es la lectura pintada`() {
        val book = OpenRally.Book(
            units = "metric",
            total = 4.0,
            rows = listOf(
                OpenRally.Row(0.0, 0.0, 0.0, name = "Salida"),
                OpenRally.Row(2.0, 0.0, 0.0),
                OpenRally.Row(4.0, 0.0, 0.0, notes = "Meta"),
            ),
        )
        assertEquals("1|2|0|2.0 / 4.0 Meta", RoadbookStrip.sigText(book, 2, 0))
        assertEquals("", RoadbookStrip.sigText(book.copy(rows = emptyList()), 0, 0))
    }

    @Test
    fun `la corrección manual se borra cuando el GPS alcanza la fila elegida`() {
        assertEquals(1, RoadbookStrip.resetOffsetWhenReached(2, 2, 1))
        assertEquals(0, RoadbookStrip.resetOffsetWhenReached(3, 2, 1))
        assertEquals(0, RoadbookStrip.resetOffsetWhenReached(9, 2, 1))
        assertEquals(0, RoadbookStrip.resetOffsetWhenReached(2, 2, 0))
    }

    @Test
    fun `UP y DOWN del manillar son de la hoja sólo cuando esta se pinta en la TFT`() {
        assertTrue(RoadbookStrip.sheetOwnsKeys(true, true, false))
        assertTrue(RoadbookStrip.sheetOwnsKeys(true, false, true))
        assertFalse(RoadbookStrip.sheetOwnsKeys(true, false, false))
        assertFalse(RoadbookStrip.sheetOwnsKeys(false, true, true))
    }
}