package es.penlopjo.kovenav

import androidx.compose.ui.graphics.toArgb
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.ui.theme.CartSeparator
import es.penlopjo.kovenav.ui.theme.CardLight
import es.penlopjo.kovenav.ui.theme.CardNight
import es.penlopjo.kovenav.ui.theme.DangerRed
import es.penlopjo.kovenav.ui.theme.InkNight
import es.penlopjo.kovenav.ui.theme.KovePanelAlpha
import es.penlopjo.kovenav.ui.theme.OnDangerRed
import es.penlopjo.kovenav.ui.theme.RingNight
import es.penlopjo.kovenav.ui.theme.kovePal
import es.penlopjo.kovenav.ui.theme.kovePalInt
import es.penlopjo.kovenav.ui.theme.panelFill
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The two slots the rider asked for, pinned on the **table**, not on one layout:
 *
 * - the stop square `＋` is red with white ink, in both modes, and the painted bike screen reads
 *   the same slot (`kovePalInt` is the same table converted for the view tree), so `＋` cannot be
 *   cyan on the phone and red on the Kove;
 * - the transparency slider of Ajustes multiplies the **alpha of the card fill** only. The ink,
 *   the hairline, the ring, the cyan of the action, the yellow of the destination and the red of
 *   the stop never fade: a panel that fades its letters is a panel the rider cannot read at
 *   60 km/h, and a ring that fades is a ring the rider cannot follow.
 *
 * The ceiling is 80, not 100 (a card with no card is not a panel: the ring, the hairline and the
 * row the thumb presses need a body), the step is 10 (the step `●` moves on a tile), and the
 * default is 0 (the panel the table has).
 */
class PanelAlphaTest {

    @Test
    fun `the stop square is red, and its ink is white, in the two modes`() {
        // The red is **red-dominant**: a `#C0362C` square reads as a stop, not as the cyan of an
        // action, and the ink that sits on it is white (a dark ink on the red is not readable at
        // 60 km/h with gloves).
        listOf(false, true).forEach { night ->
            val pal = kovePal(night)
            assertEquals(1.0, pal.danger.alpha.toDouble(), 1e-6)
            assert(pal.danger.red > pal.danger.green + 0.3f)
            assert(pal.danger.red > pal.danger.blue + 0.3f)
            assertEquals(DangerRed, pal.danger)
            assertEquals(OnDangerRed, pal.onDanger)
        }
    }

    @Test
    fun `the painted bike screen gets the same stop slot as the phone`() {
        // `kovePalInt` is the same table in ints; if the panel drops the slot, the painted `＋`
        // square has no red to paint with.
        listOf(false, true).forEach { night ->
            assertEquals(DangerRed.toArgb(), kovePalInt(night).danger)
            assertEquals(OnDangerRed.toArgb(), kovePalInt(night).onDanger)
        }
    }

    @Test
    fun `the slider multiplies the alpha of the card, on the two base fills`() {
        // 0 % is the card the table has, and the multiplication keeps the base translucency of the
        // day card (CartoDroid's `#7000` is already 47 %): a fixed `255 - t` would make the day
        // card more transparent than the rider asked.
        assertEquals(CardNight, panelFill(CardNight, KovePanelAlpha.DEFAULT))
        assertEquals(CardLight, panelFill(CardLight, KovePanelAlpha.DEFAULT))
        assertEquals((CardNight.alpha * 0.5f).toDouble(), panelFill(CardNight, 50).alpha.toDouble(), 1e-3)
        assertEquals((CardNight.alpha * 0.2f).toDouble(), panelFill(CardNight, KovePanelAlpha.MAX).alpha.toDouble(), 1e-3)
        // Above the ceiling the slider cannot go, and the clamp keeps the card a card.
        assertEquals((CardLight.alpha * 0.2f).toDouble(), panelFill(CardLight, 100).alpha.toDouble(), 1e-3)
        assertEquals(80, KovePanelAlpha.MAX)
        assertEquals(10, KovePanelAlpha.STEP)
        assertEquals(0, KovePanelAlpha.DEFAULT)
    }

    @Test
    fun `letters, hairline, ring and accents do not fade with the transparency`() {
        val keep = KoveState.panelTransparency.value
        KoveState.panelTransparency.value = KovePanelAlpha.MAX
        try {
            val pal = kovePal(true)
            // The card is the only surface the slider moves.
            assertEquals((CardNight.alpha * 0.2f).toDouble(), pal.fill.alpha.toDouble(), 1e-3)
            // The letters, the separator, the ring of the handlebar and the three accents keep
            // their own body: the ring, the hairline and the row the thumb presses need it.
            assertEquals(InkNight, pal.ink)
            assertEquals(CartSeparator, pal.outline)
            assertEquals(RingNight, pal.ring)
            assertEquals(DangerRed, pal.danger)
            val panel = kovePalInt(true)
            // El byte del alfa del int es el alfa de la mesa empaquetado; se compara con tolerancia
            // de un byte, que es el redondeo del `Color.copy`.
            val want = (CardNight.alpha * 0.2f) * 255f
            val got = (panel.fill shr 24) and 0xFF
            assert(Math.abs(want - got) <= 1f)
        } finally {
            KoveState.panelTransparency.value = keep
        }
    }
}
