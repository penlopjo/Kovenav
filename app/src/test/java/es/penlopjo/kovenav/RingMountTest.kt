package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RingMount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The mount rule of the ring (rule 2, one surface one key one ring; rule 3, the rule lives in core).
 *
 * The field reading of 2026-11-24 (`tmp/field/2026-11-24-burst-no-ui-ring`, the rider read *no se
 * marcan los iconos activos en modo UI* with the frames already reaching the bike) is the reason this
 * rule is in core and not in a layout: the paint path keeps the panel view tree **without a window**
 * (see `TftPaintPanel`), so `isAttachedToWindow` is false for every control the panel draws. The ring
 * gates (`syncRing`, `paintRing`, the section window gates) read `isAttachedToWindow` as their first
 * condition, so the panel unregistered every key
 * (`mando: modo UI: pantalla de la moto no registra controles en pantalla`, log line 789) and painted
 * no ring. The bench measured it pixel by pixel: `tmp/field/2026-11-24-burst-bench/pulls/tft_ring_frame.png`
 * had **zero** yellow ring pixels with `ringLive=true`, foco `+` and `ringAll` holding `+`.
 *
 * The rule is one sentence: a control is on the ring when its tree is mounted — a window, **or** the
 * mounted paint tree — **and** the control is drawn. `●` presses a chip the rider can see, and the ring
 * is painted on a chip the rider can see.
 */
class RingMountTest {

    @Test
    fun `the phone window answers for the ring`() {
        // `TftWindow` and the phone's map screen: the control lives in a window, so the window answers.
        assertTrue(RingMount.mounted(attached = true, treeLive = false, visible = true))
    }

    @Test
    fun `the mounted paint tree answers for the ring without a window`() {
        // The `TftPaintPanel` tree: no window, `isAttachedToWindow` false, the mount flag true. The
        // key of the zoom tile is registered, and the ring is painted on its measured rect.
        assertTrue(RingMount.mounted(attached = false, treeLive = true, visible = true))
    }

    @Test
    fun `a tree that is not mounted is not on the ring`() {
        // The closed panel: `TftPaintPanel.close()` takes the flag off, and `RemoteUiScreen.close()`
        // drops the owner, so `●` cannot press a chip of a screen that is not there.
        assertFalse(RingMount.mounted(attached = false, treeLive = false, visible = true))
    }

    @Test
    fun `a control that is not drawn is not on the ring`() {
        // A `GONE` container draws nothing of what is inside it, so a row of a closed card is not on
        // the bike screen, and the ring that was on it goes out with the container.
        assertFalse(RingMount.mounted(attached = true, treeLive = false, visible = false))
        assertFalse(RingMount.mounted(attached = false, treeLive = true, visible = false))
    }

    @Test
    fun `the two legal answers are the only ones and the rule is one call`() {
        // No third way: the truth table of the mount rule is the whole table, so a layout cannot
        // invent a fourth condition that the two surfaces cannot share.
        val table = listOf(
            Triple(true, true, true) to true,
            Triple(true, true, false) to false,
            Triple(true, false, true) to true,
            Triple(true, false, false) to false,
            Triple(false, true, true) to true,
            Triple(false, true, false) to false,
            Triple(false, false, true) to false,
            Triple(false, false, false) to false,
        )
        table.forEach { (in_, out) ->
            assertEquals("esperado $out para $in_", out, RingMount.mounted(in_.first, in_.second, in_.third))
        }
    }
}
