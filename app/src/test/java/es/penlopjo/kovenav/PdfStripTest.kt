package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.PdfStrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** La geometría del lector de roadbook en PDF: el recorte nunca se sale de la tira. */
class PdfStripTest {

    @Test
    fun `el offset se recorta entre el principio y el final de la tira`() {
        assertEquals(0, PdfStrip.clampOffset(-40, 29998, 800))
        assertEquals(120, PdfStrip.clampOffset(120, 29998, 800))
        assertEquals(29198, PdfStrip.clampOffset(99999, 29998, 800))
        // ventana más alta que la tira: sólo hay un offset posible
        assertEquals(0, PdfStrip.clampOffset(500, 600, 800))
    }

    @Test
    fun `la ventana no pinta mas pixeles de tira de los que tiene`() {
        assertEquals(800, PdfStrip.visiblePx(29998, 800))
        assertEquals(600, PdfStrip.visiblePx(600, 800))
        assertEquals(1, PdfStrip.visiblePx(0, 800))
    }

    @Test
    fun `el recto sale proporcional a los pixeles de tira`() {
        // página 14399 pt con tira de 29998 px: 0.48 pt por píxel
        val s = PdfStrip.slice(14399f, 29998, 800, 1000)!!
        assertEquals(1000 * (14399f / 29998f), s.topPt, 0.01f)
        assertEquals(800 * (14399f / 29998f), s.heightPt, 0.01f)
    }

    @Test
    fun `al final de la tira el recorte llega justo al pie de la pagina`() {
        val page = 14399f
        val strip = 29998
        val s = PdfStrip.slice(page, strip, 800, strip)!!
        val expectedTop = 29198 * (page / strip)
        assertEquals(expectedTop, s.topPt, 0.01f)
        assertEquals(page - expectedTop, s.heightPt, 0.01f)
    }

    @Test
    fun `sin tira no hay recorte y el paso respeta los bordes`() {
        assertNull(PdfStrip.slice(14399f, 0, 800, 0))
        assertEquals(0, PdfStrip.step(-800, 100, 29998, 800))
        assertEquals(29198, PdfStrip.step(29000, 500, 29998, 800))
        assertEquals(900, PdfStrip.step(500, 400, 29998, 800))
    }
}