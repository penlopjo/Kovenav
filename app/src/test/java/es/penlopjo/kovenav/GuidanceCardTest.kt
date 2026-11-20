package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.GuidanceArrow
import es.penlopjo.kovenav.core.GuidanceCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rule of the phone guidance card, read as the phone card and the top band read it.
 *
 * The app card is not a decorative panel: it is the turn card for the guided ride. The SDK TBT
 * payload and the router TBT payload are two shapes, so the rule must open the card for both, and
 * must not open a card when the TBT payload has no step.
 */
class GuidanceCardTest {

    @Test
    fun `not_running_closes_the_card`() {
        assertFalse(GuidanceCard.visible(false, "Gira a la derecha", 7, 120))
        assertFalse(GuidanceCard.visible(false, "", -1, -1))
    }

    @Test
    fun `the_router_instruction_opens_the_card_without_an_sdk_maneuver`() {
        assertTrue(GuidanceCard.visible(true, "Gira a la derecha en C-310", -1, 300))
    }

    @Test
    fun `the_sdk_maneuver_opens_the_card_with_no_text`() {
        assertTrue(GuidanceCard.visible(true, "", 7, 100))
        assertTrue(GuidanceCard.visible(true, "", -1, 0))
    }

    @Test
    fun `an_empty_tbt_payload_is_not_a_card`() {
        assertFalse(GuidanceCard.visible(true, "", -1, -1))
        assertFalse(GuidanceCard.visible(true, "   ", -1, -1))
    }

    @Test
    fun `the_router_text_picks_the_glyph_of_the_card`() {
        assertEquals(1, GuidanceArrow.iconOfText("Gira a la izquierda en X"))
        assertEquals(2, GuidanceArrow.iconOfText("Gira a la derecha en X"))
        assertEquals(8, GuidanceArrow.iconOfText("En la rotonda, gira a la derecha en X"))
        assertEquals(7, GuidanceArrow.iconOfText("Haz un cambio de sentido en X"))
        assertEquals(11, GuidanceArrow.iconOfText("Llega a tu destino"))
        assertEquals("→", GuidanceArrow.glyphOf(2))
        assertEquals("🏁", GuidanceArrow.glyphOf(11))
    }
}
