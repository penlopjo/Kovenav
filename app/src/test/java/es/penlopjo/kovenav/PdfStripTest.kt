package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.PdfStrip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** La geometría del lector de roadbook en PDF: el recorte nunca se sale de la página. */
class PdfStripTest {

    /** La página del Rodibook 2021 Pro: 14399 pt de tira. */
    private val page = 14399f

    @Test
    fun `el offset se recorta entre el principio y el final de la tira`() {
        assertEquals(0f, PdfStrip.clampOffset(-40f, page, 800f), 0.001f)
        assertEquals(120f, PdfStrip.clampOffset(120f, page, 800f), 0.001f)
        assertEquals(page - 800f, PdfStrip.clampOffset(99999f, page, 800f), 0.001f)
        // ventana más alta que la página: sólo hay un offset posible
        assertEquals(0f, PdfStrip.clampOffset(500f, 600f, 800f), 0.001f)
    }

    @Test
    fun `la ventana no pinta mas puntos de tira de los que tiene`() {
        assertEquals(800f, PdfStrip.visiblePt(page, 800f), 0.001f)
        assertEquals(600f, PdfStrip.visiblePt(600f, 800f), 0.001f)
        assertEquals(0f, PdfStrip.visiblePt(0f, 800f), 0.001f)
    }

    @Test
    fun `el recto sale en los puntos del offset y con el alto de la ventana`() {
        val s = PdfStrip.slice(page, 800f, 1000f)!!
        assertEquals(1000f, s.topPt, 0.001f)
        assertEquals(800f, s.heightPt, 0.001f)
    }

    @Test
    fun `al final de la tira el recorte llega justo al pie de la pagina`() {
        val s = PdfStrip.slice(page, 800f, page)!!
        assertEquals(page - 800f, s.topPt, 0.001f)
        assertEquals(800f, s.heightPt, 0.001f)
    }

    @Test
    fun `sin pagina no hay recorte y el paso respeta los bordes`() {
        assertNull(PdfStrip.slice(0f, 800f, 0f))
        assertEquals(0f, PdfStrip.step(-800f, 100f, page, 800f), 0.001f)
        assertEquals(page - 800f, PdfStrip.step(page - 1000f, 500f, page, 800f), 0.001f)
        assertEquals(900f, PdfStrip.step(500f, 400f, page, 800f), 0.001f)
    }
}