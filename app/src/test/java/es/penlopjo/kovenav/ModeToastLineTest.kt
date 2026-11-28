package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.ModeBurstRules
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.mirror.PanelBand
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.kove.modeToast
import es.penlopjo.kovenav.kove.modeCardLines
import es.penlopjo.kovenav.kove.expireBurst
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The words of the press of `● largo`, and the gates that made them invisible on the Kove.
 *
 * Measured in the field (2026-11-23, the rider's report): **los avisos de cambio de modo del mando no
 * se muestran en la TFT, no se muestra el toast**. The phone answers with a Toast, and in the pocket
 * there is no phone; the panel painted the mode line in `paintRing`, and the line lived **after** the
 * `ringLive` gate. `ringLive` is false on the map screen with modo mapa(zoom)/mapa(paneo), so the press
 * that enters the map modes left the panel silent.
 *
 * The second report (2026-11-24, `tmp/field/2026-11-24-toast-tft`, the frames already reaching the
 * bike): *no se ven los toast de cambio de modo del mando remoto en la TFT*. The words were painted on
 * the ring canvas at the strip edge, `KoveSp.META` = 16,8 px = **1,68 mm**, over the tile column
 * (`y 133..144`, `x 18..450`, measured on `pulls/tft_service.png`). The rider read nothing.
 *
 * The third report, the same day, after the first fix (a card the band paid, TITLE + BODY, at the band
 * top): **what I see on the TFT is a fixed panel, not a toast; the announcement has to sit over the rest
 * of the elements and last a small time**. So the words are a **burst** ([ModeBurstRules]): the core
 * door gives them, the panel draws them on the top canvas layer over the band, they pay no band slot,
 * and they live a small time. One burst at a time, no ring key.
 */
class ModeToastLineTest {

    private fun modeToastOf(m: RemoteControlManager.Mode): String {
        RemoteControlManager.mode.value = m
        return RemoteControlManager.modeToast()
    }

    @Test
    fun `every mode names itself and what the keys do`() {
        val ui = modeToastOf(RemoteControlManager.Mode.UI)
        assertTrue(ui.contains("Modo UI"))
        assertTrue(ui.contains("● acciona"))

        val pan = modeToastOf(RemoteControlManager.Mode.MAP_PAN)
        assertTrue(pan.contains("Modo mapa(paneo)"))
        assertTrue(pan.contains("● nada"))

        val zoom = modeToastOf(RemoteControlManager.Mode.MAP_ZOOM)
        assertTrue(zoom.contains("Modo mapa(zoom)"))
        assertTrue(zoom.contains("centrar"))

        RemoteControlManager.mode.value = RemoteControlManager.Mode.UI
    }

    @Test
    fun `the map modes are not ring-live on the map screen`() {
        // This is the gate that killed the painted toast: on the screen that shows a map (the Kove
        // panel, `la TFT` in front), the two map modes have no ring. The painted announcement cannot
        // lean on the ring, and `mapScreenOf` is the reason.
        assertEquals(false, RemoteControlManager.ringLive(RemoteControlManager.Mode.MAP_ZOOM, RemoteUiFocus.OWNER_TFT))
        assertEquals(false, RemoteControlManager.ringLive(RemoteControlManager.Mode.MAP_ZOOM, "map"))
        assertEquals(false, RemoteControlManager.ringLive(RemoteControlManager.Mode.MAP_PAN, "map"))
        assertTrue(RemoteControlManager.ringLive(RemoteControlManager.Mode.UI, "map"))
        // On a screen with no map (the menu of `ui`), a map mode set at the last press rings on the
        // phone: the panel keeps painting the same key on its chips (see [ringLive]).
        assertTrue(RemoteControlManager.ringLive(RemoteControlManager.Mode.MAP_ZOOM, "ui"))
    }

    @Test
    fun `the burst has words for every mode and they fit the box the panel paints`() {
        // The phone answers the press with a Toast, and in the pocket there is no phone: the painted
        // Kove panel paints the same words. They come from the core door
        // (`RemoteControlManager.modeCardLines`), never from the panel layout, and the burst box is
        // capped at `KoveSize.GUIDE_CARD_W` with `KoveSpace.PAD` inside, in the rows `KoveSp.TITLE` +
        // `KoveSp.BODY` (the letters floor, 2,8 mm and 1,96 mm).
        val density = 2f
        val scale = 0.7f
        val innerPx = PanelBand.px(density, scale, KoveSize.GUIDE_CARD_W) -
            2 * PanelBand.px(density, scale, KoveSpace.PAD)
        for (m in RemoteControlManager.Mode.entries) {
            RemoteControlManager.mode.value = m
            val (title, keys) = RemoteControlManager.modeCardLines()
            assertTrue("$m names itself: $title", title.startsWith("Modo "))
            assertTrue("$m names what the round key does: $keys", keys.contains("●"))
            // Bold letters print at about 0,62 of their height, so the words must fit **one** row of the
            // box: an ellipsed mode line is the silent press the rider reads.
            val titleW = title.length * 0.62 * PanelBand.px(density, scale, KoveSp.TITLE)
            val keysW = keys.length * 0.62 * PanelBand.px(density, scale, KoveSp.BODY)
            assertTrue("the title of $m ($title, ${titleW}px) fits the burst box ($innerPx px)", titleW <= innerPx)
            assertTrue("the keys of $m ($keys, ${keysW}px) fit the burst box ($innerPx px)", keysW <= innerPx)
            // The rows are the letters floor: the 1,68 mm line the rider did not read is below the floor.
            assertTrue("the title row reads at speed", PanelBand.lettersMm(density, scale, KoveSp.TITLE) >= 1.5f)
            assertTrue("the keys row reads at speed", PanelBand.lettersMm(density, scale, KoveSp.BODY) >= 1.5f)
        }
        RemoteControlManager.mode.value = RemoteControlManager.Mode.UI
    }

    @Test
    fun `the announcement lives a small time and the band is free after it`() {
        val life = ModeBurstRules.LIFE_MS
        assertTrue("the announcement of the press is a small time (${life} ms)", life in ModeBurstRules.MIN_LIFE_MS..ModeBurstRules.MAX_LIFE_MS)
        val b = ModeBurstRules.burst("Modo mapa(zoom)", "▲▼ zoom · ● centrar+voz", 1000L)
        assertTrue("the press paints the words", ModeBurstRules.visible(b, 1000L))
        assertTrue("the words are painted at the middle of the life", ModeBurstRules.visible(b, 1000L + life / 2))
        assertFalse("the band is free at the end of the life", ModeBurstRules.visible(b, 1000L + life.toLong()))
        assertEquals(0f, ModeBurstRules.progress(b, 1000L))
        assertEquals(1f, ModeBurstRules.progress(b, 1000L + life.toLong() + 500L))
        // The fixed card the rider refused has no life: a panel that stays is a control the rider has
        // to dismiss, and the press of `● largo` has no dismiss key. The burst registers **no ring key**
        // (rule 2, one surface one key): the mode words are not in the one source of keys.
        val keyVals = RemoteUiKeys::class.java.fields.mapNotNull { f -> f.get(null) as? String }
        val (title, keys) = RemoteControlManager.modeCardLines()
        assertFalse("the mode name is not a ring key", keyVals.contains(title))
        assertFalse("the mode keys line is not a ring key", keyVals.contains(keys))
    }

    @Test
    fun `a press replaces the burst and an older expiry cannot kill the newer words`() {
        // One burst at a time: the panel posts the expiry of every press, and two presses happen in a
        // row (`● largo` cycles UI → zoom → pan), so the expiry posted by the first press arrives after
        // the words of the second. The guard in `expireBurst` is the rule: a burst that has not expired
        // stays, and the words the rider is reading are the words of the last press.
        RemoteControlManager.mode.value = RemoteControlManager.Mode.MAP_ZOOM
        val first = ModeBurstRules.burst("Modo mapa(zoom)", "▲▼ zoom · ● centrar+voz", 1000L)
        RemoteControlManager.modeBurst.value = first
        val second = ModeBurstRules.burst("Modo mapa(paneo)", "▲▼◀▶ cámara · ● nada", 1500L)
        RemoteControlManager.modeBurst.value = second
        // The expiry of the first press, posted at its own end, arrives late: the newer words stay.
        RemoteControlManager.expireBurst(1500L + ModeBurstRules.LIFE_MS - 1)
        assertEquals("Modo mapa(paneo)", RemoteControlManager.modeBurst.value?.title)
        // The end of the second life clears it, and the band is free.
        RemoteControlManager.expireBurst(1500L + ModeBurstRules.LIFE_MS)
        assertEquals(null, RemoteControlManager.modeBurst.value)
        RemoteControlManager.mode.value = RemoteControlManager.Mode.UI
    }

    @Test
    fun `the cycle of the press visits the three modes`() {
        var m = RemoteControlManager.Mode.UI
        val seen = mutableListOf(m)
        repeat(3) {
            m = RemoteControlManager.nextMode(m)
            seen.add(m)
        }
        assertEquals(
            listOf(
                RemoteControlManager.Mode.UI,
                RemoteControlManager.Mode.MAP_ZOOM,
                RemoteControlManager.Mode.MAP_PAN,
                RemoteControlManager.Mode.UI,
            ),
            seen,
        )
    }
}
