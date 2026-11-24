package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.mirror.PanelBand
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.kove.RemoteControlManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The words of the press of `● largo`, and the gate that made them invisible on the Kove.
 *
 * Measured in the field (2026-11-23, the rider's report): **los avisos de cambio de modo del mando no
 * se muestran en la TFT, no se muestra el toast**. The phone answers with a Toast, and in the pocket
 * there is no phone; the panel paints the mode line in `paintRing`, and the line lived **after** the
 * `ringLive` gate. `ringLive` is false on the map screen with modo mapa(zoom)/mapa(paneo), so the
 * press that enters the map modes left the panel silent.
 *
 * The rule this test pins: every mode has words for the rider, and the map modes are not ring-live on
 * the map screen — which is exactly why the painted line must be drawn before the gate.
 *
 * The second field report (2026-11-24, `tmp/field/2026-11-24-toast-tft`, the frames already reaching the
 * bike): *no se ven los toast de cambio de modo del mando remoto en la TFT*. The words were painted on
 * the ring canvas at the strip edge, 1.68 mm tall, over the tile column. The rider read nothing, so the
 * words moved to a **card the band pays** (`TftPanelOverlay.renderMode`, the `GUIDE_CARD_W` slot at the
 * top of the band, TITLE + BODY letters), and the canvas line is gone: a line painted outside the band
 * rule pays no slot, so the cards cannot share the band with it.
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
        // panel, `la TFT` in front), the two map modes have no ring. The panel must paint the mode
        // line before this gate, and `mapScreenOf` is the reason it cannot lean on the ring.
        assertEquals(false, RemoteControlManager.ringLive(RemoteControlManager.Mode.MAP_ZOOM, RemoteUiFocus.OWNER_TFT))
        assertEquals(false, RemoteControlManager.ringLive(RemoteControlManager.Mode.MAP_ZOOM, "map"))
        assertEquals(false, RemoteControlManager.ringLive(RemoteControlManager.Mode.MAP_PAN, "map"))
        assertTrue(RemoteControlManager.ringLive(RemoteControlManager.Mode.UI, "map"))
        // On a screen with no map (the menu of `ui`), a map mode set at the last press rings on the
        // phone: the panel keeps painting the same key on its chips (see [ringLive]).
        assertTrue(RemoteControlManager.ringLive(RemoteControlManager.Mode.MAP_ZOOM, "ui"))
    }

    @Test
    fun `the painted mode card has words for every mode and they fit the card`() {
        // The phone answers the press of `● largo` with a Toast, and in the pocket there is no phone:
        // the painted Kove panel paints the same words. They come from the core door
        // (`RemoteControlManager.modeCardLines`), never from the panel layout, and the card is the
        // `GUIDE_CARD_W` slot the band pays (230 dp, `KoveSpace.SM` padding) at `KoveSp.TITLE` + BODY.
        val density = 2f
        val scale = 0.7f
        val innerPx = PanelBand.px(density, scale, KoveSize.GUIDE_CARD_W) -
            2 * PanelBand.px(density, scale, KoveSpace.SM)
        for (m in RemoteControlManager.Mode.entries) {
            RemoteControlManager.mode.value = m
            val (title, keys) = RemoteControlManager.modeCardLines()
            assertTrue("$m names itself: $title", title.startsWith("Modo "))
            assertTrue("$m names what the round key does: $keys", keys.contains("●"))
            // Bold letters print at about 0,62 of their height, so the words must fit **one** row of the
            // card: an ellipsed mode line is the silent press the rider reads.
            val titleW = title.length * 0.62 * PanelBand.px(density, scale, KoveSp.TITLE)
            val keysW = keys.length * 0.62 * PanelBand.px(density, scale, KoveSp.BODY)
            assertTrue("the title of $m ($title, ${titleW}px) fits the card ($innerPx px)", titleW <= innerPx)
            assertTrue("the keys of $m ($keys, ${keysW}px) fit the card ($innerPx px)", keysW <= innerPx)
        }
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
