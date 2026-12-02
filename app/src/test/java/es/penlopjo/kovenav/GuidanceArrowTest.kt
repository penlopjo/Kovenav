package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.GuidanceArrow
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The glyph of the OSM router instruction, read as the TFT panel and the phone radar card read it.
 */
class GuidanceArrowTest {

    @Test
    fun `the_router_text_picks_the_glyph`() {
        assertEquals(1, GuidanceArrow.iconOfText("Gira a la izquierda en X"))
        assertEquals(2, GuidanceArrow.iconOfText("Gira a la derecha en X"))
        assertEquals(8, GuidanceArrow.iconOfText("En la rotonda, gira a la derecha en X"))
        assertEquals(7, GuidanceArrow.iconOfText("Haz un cambio de sentido en X"))
        assertEquals(11, GuidanceArrow.iconOfText("Llega a tu destino"))
        assertEquals("→", GuidanceArrow.glyphOf(2))
        assertEquals("🏁", GuidanceArrow.glyphOf(11))
    }
}
