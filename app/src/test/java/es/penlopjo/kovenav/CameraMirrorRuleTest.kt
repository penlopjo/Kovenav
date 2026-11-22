package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.CameraMirror
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The camera rule of the two screens, in the words the field reads.
 *
 * The field log of 2026-11-22 (21:58, hotspot CQKY_82a8c83a3) measured the black Kove screen: the
 * `espejo de cámara` chip had been turned off at 20:12 and the preference carried it to the next
 * session; `publishPanel` returned at the `mirrorOn` gate, `panelCam` stayed null, the paint path had
 * no camera, the tile engine never asked (`pantalla 0 · z 0 · conexiones 0 · última tesela ninguna`),
 * and the encoder sent 334 KB of panel painted over a black map.
 *
 * `mirrorOn` is the escape hatch of two independent maps, so it gates **the exchange between the
 * screens**. It cannot gate the panel camera, because the painted bike screen has no other camera: the
 * panel paints the rider, and the tile engine needs the camera to know which tiles to ask.
 */
class CameraMirrorRuleTest {

    @Test
    fun `the panel pushes the phone only when the mirror is on and the panel owns`() {
        assertTrue(CameraMirror.panelPushesPhone(true, CameraMirror.OWNER_PANEL))
    }

    @Test
    fun `the copier never pushes back`() {
        assertFalse(CameraMirror.panelPushesPhone(true, CameraMirror.OWNER_PHONE))
    }

    @Test
    fun `with the mirror camera off the phone keeps its own map`() {
        assertFalse(CameraMirror.panelPushesPhone(false, CameraMirror.OWNER_PANEL))
        assertFalse(CameraMirror.panelPushesPhone(false, CameraMirror.OWNER_PHONE))
    }
}
