package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.TftVisibleArea
import es.penlopjo.kovenav.core.MapOverlayLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * El área visible de la TFT contra la foto de campo del 2026-12-10 (`PantallaNoche.jpg`): con la
 * geometría que la foto muestra (cabecera pegada al techo del lienzo, pie pegado al suelo), la
 * regla debe decir «recortada» — el rider la fotografió sin verla entera.
 */
class TftVisibleAreaTest {

    @Test
    fun `las franjas ajustables conservan los valores iniciales y limitan su rango`() {
        assertEquals(TftVisibleArea.Insets(90, 101), TftVisibleArea.Insets())
        assertEquals(TftVisibleArea.Insets(0, 250), TftVisibleArea.Insets(-1, 300).normalized())
        assertEquals(111, TftVisibleArea.nextInset(101))
        assertEquals(250, TftVisibleArea.nextInset(245))
        assertEquals(0, TftVisibleArea.nextInset(250))
    }

    @Test
    fun `la banda del panel sigue los insets elegidos y las alturas medidas`() {
        val insets = TftVisibleArea.Insets(130, 160)
        assertEquals(130, MapOverlayLayout.bandTopPx(1024, false, 0, 40, insets.top))
        assertEquals(218, MapOverlayLayout.bandTopPx(1024, true, 88, 40, insets.top))
        assertEquals(864, MapOverlayLayout.bandBottomPx(1024, false, 0, 40, insets.bottom))
        assertEquals(816, MapOverlayLayout.bandBottomPx(1024, true, 48, 40, insets.bottom))
    }

    @Test
    fun `la geometría de la foto está recortada por el chrome del firmware`() {
        // La foto de las 19:22: cabecera 600x88 en (0,0) y pie 600x48 en (0,976) sobre 1024.
        assertTrue(TftVisibleArea.clipped(top = 0, height = 88, canvasHeight = 1024))
        assertTrue(TftVisibleArea.clipped(top = 976, height = 48, canvasHeight = 1024))
    }

    @Test
    fun `colgadas de los insets del chrome las dos piezas se ven enteras`() {
        val canvas = 1024
        val headerTop = TftVisibleArea.TOP_PX
        val footerTop = canvas - TftVisibleArea.BOTTOM_PX - 48
        assertFalse(TftVisibleArea.clipped(headerTop, 88, canvas))
        assertFalse(TftVisibleArea.clipped(footerTop, 48, canvas))
    }

    @Test
    fun `los insets de borde suman el recorte del firmware al borde de diseño`() {
        assertEquals(8 + TftVisibleArea.TOP_PX, TftVisibleArea.topInset(8))
        assertEquals(8 + TftVisibleArea.BOTTOM_PX, TftVisibleArea.bottomInset(8))
        assertEquals(8 + TftVisibleArea.SIDE_PX, TftVisibleArea.edgeInset(8))
    }

    @Test
    fun `una pieza que invade el chrome superior o el inferior queda recortada`() {
        assertTrue(TftVisibleArea.clipped(TftVisibleArea.TOP_PX - 1, 88, 1024))
        assertTrue(TftVisibleArea.clipped(1024 - TftVisibleArea.BOTTOM_PX - 40, 88, 1024))
    }
}