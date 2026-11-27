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
 * - the transparency slider of Ajustes moves the **alpha of the card fill** only, and the percent es el
 *   **cuerpo que se quita**: 0 % es la carta **opaca** (el rider lo midió en el teléfono: con el antiguo
 *   `base.alpha * (1 - t/100)` la carta era translúcida con el slider a 0, y se leía como «siempre hay
 *   transparencia»), las dos cartas de CartoDroid son posiciones del slider (día 56 %, noche 20 %), y el
 *   techo 80 deja cuerpo de carta. The ink, the hairline, the ring, the cyan of the action, the yellow of
 *   the destination and the red of the stop never fade: a panel that fades its letters is a panel the rider
 *   cannot read at 60 km/h, and a ring that fades is a ring the rider cannot follow.
 *
 * The ceiling is 80, not 100 (a card with no card is not a panel: the ring, the hairline and the
 * row the thumb presses need a body), the step is 10 (the step `●` moves on a tile), and the
 * default is 0 (the opaque card, the one the rider asked for).
 */
class PanelAlphaTest {

    /** El **byte del alfa** es la medida que el teléfono y la Kove pintan, así que la prueba compara
     *  bytes, no floats: el `Float` de Compose llega con el redondeo de 32 bits, y un byte de alfa es
     *  el paso real del slider (255 = opaco, 112 = el `#70` de CartoDroid). */
    private fun alphaByte(c: androidx.compose.ui.graphics.Color) =
        Math.round(c.alpha * 255f)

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
    fun `the slider is the body taken away, and 0 percent is the opaque card`() {
        // 0 % = opaco: el rider lo midió en el teléfono, y la mesa lo fija. El pigmento de la carta de
        // cada modo no se mueve, solo el alfa.
        assertEquals(255, alphaByte(panelFill(CardLight, 0)))
        assertEquals(255, alphaByte(panelFill(CardNight, 0)))
        assertEquals(CardNight.red, panelFill(CardNight, 0).red)
        assertEquals(CardNight.green, panelFill(CardNight, 0).green)
        assertEquals(CardNight.blue, panelFill(CardNight, 0).blue)
        // El paso y el techo: 10 % quita 25 bytes de cuerpo, y al techo (80) queda carta.
        assertEquals(230, alphaByte(panelFill(CardNight, 10)))
        assertEquals(51, alphaByte(panelFill(CardNight, KovePanelAlpha.MAX)))
        // Por encima del techo el slider no llega, y el clamp mantiene la carta como carta.
        assertEquals(51, alphaByte(panelFill(CardLight, 100)))
        assertEquals(80, KovePanelAlpha.MAX)
        assertEquals(10, KovePanelAlpha.STEP)
        assertEquals(0, KovePanelAlpha.DEFAULT)
    }

    @Test
    fun `the knob step is ten, and the ceiling wraps back to the opaque card`() {
        // `●` no arrastra: es la puerta de un paso, así que la regla del paso y del techo vive en la mesa
        // (`KovePanelAlpha.stepUp`), y el slider del móvil y el anillo de la TFT llaman a la misma puerta.
        assertEquals(10, KovePanelAlpha.stepUp(0))
        assertEquals(40, KovePanelAlpha.stepUp(30))
        assertEquals(80, KovePanelAlpha.stepUp(70))
        assertEquals(0, KovePanelAlpha.stepUp(80))
        // Con el cuerpo que `stepUp` deja, la carta pinta el byte de la mesa: 10 % quita 25, el techo 80
        // deja carta, y el 0 % es la opaca que el rider pidió.
        assertEquals(230, alphaByte(panelFill(CardLight, KovePanelAlpha.stepUp(0))))
        assertEquals(255, alphaByte(panelFill(CardLight, KovePanelAlpha.stepUp(80))))
    }

    @Test
    fun `the two CartoDroid cards are positions of the slider, not the state 0`() {
        // La carta de día `#7000` es el byte 112 (44 % de cuerpo), así que vive en 56 % de transparencia;
        // la de noche `#222222` al 80 % es el byte 204, y vive en 20. Que el slider llegue a las dos
        // posiciones exactas es lo que deja leer la carta de CartoDroid sin perder la regla del 0 % opaco.
        assertEquals(0x70, alphaByte(panelFill(CardLight, KovePanelAlpha.CRTDRD_DAY)))
        assertEquals(0xCC, alphaByte(panelFill(CardNight, KovePanelAlpha.CRTDRD_NIGHT)))
        assertEquals(56, KovePanelAlpha.CRTDRD_DAY)
        assertEquals(20, KovePanelAlpha.CRTDRD_NIGHT)
    }

    @Test
    fun `letters, hairline, ring and accents do not fade with the transparency`() {
        val keep = KoveState.panelTransparency.value
        KoveState.panelTransparency.value = KovePanelAlpha.MAX
        try {
            val pal = kovePal(true)
            // The card is the only surface the slider moves.
            assertEquals(51, alphaByte(pal.fill))
            // The letters, the separator, the ring of the handlebar and the three accents keep
            // their own body: the ring, the hairline and the row the thumb presses need it.
            assertEquals(InkNight, pal.ink)
            assertEquals(CartSeparator, pal.outline)
            assertEquals(RingNight, pal.ring)
            assertEquals(DangerRed, pal.danger)
            val panel = kovePalInt(true)
            // El byte del alfa del int es el alfa de la mesa empaquetado; se compara con tolerancia
            // de un byte, que es el redondeo del `Color.copy`.
            val got = (panel.fill shr 24) and 0xFF
            assert(Math.abs(51 - got) <= 1)
            // Con la puerta en 0, el pintado de la Kove recibe la carta opaca: dos superficies, una mesa.
            KoveState.panelTransparency.value = 0
            val opaque = kovePalInt(true).fill
            assertEquals(255, (opaque shr 24) and 0xFF)
            assertEquals(CardNight.copy(alpha = 1f).toArgb(), opaque)
        } finally {
            KoveState.panelTransparency.value = keep
        }
    }
}
