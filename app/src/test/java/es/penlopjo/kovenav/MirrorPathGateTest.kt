package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MirrorPathGate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The door between the two mirror paths (field: `2026-11-24-wifi-app-join` and
 * `2026-11-24-tft-starting-nav`).
 *
 * The bike screen stayed on `Starting full screen nav...` with the link fully alive: BLE paired, three
 * TFT ports listening, `control handshake done`, `TFT opened the video port`, and every beat wrote
 * `frames=0 … sin escritor GL` + `estado:sin ventana display=-1`. `startEspejo` with no capture consent
 * used `mode = "pintado"` as its "log once" marker, and `startPintado` opens with
 * `if (mode == "pintado") return`: the marker closed the door of the path the log promised the rider
 * (sin consentimiento la app pinta con teselas), so no GL writer, no panel, no paint loop, and the head
 * unit never received a byte.
 */
class MirrorPathGateTest {

    @Test
    fun the_mode_marker_alone_never_blocks_the_paint_path() {
        // The field bug: the no-consent branch wrote mode = pintado, returned, and the SCREEN_OFF door
        // answered with the same marker. The path must start.
        assertTrue(MirrorPathGate.paintStartAllowed(MirrorPathGate.PINTADO, paintPathAlive = false))
        assertTrue(MirrorPathGate.paintStartAllowed(MirrorPathGate.ESPEJO, paintPathAlive = false))
        assertTrue(MirrorPathGate.paintStartAllowed(MirrorPathGate.NONE, paintPathAlive = false))
    }

    @Test
    fun a_alive_paint_path_is_not_restarted_on_every_screen_beat() {
        // The pocket churn measured on 2026-11-22: a codec stop + configure on every ACTION_SCREEN_ON
        // closes the TFT video socket, so the path stays alive when it is genuinely running.
        assertFalse(MirrorPathGate.paintStartAllowed(MirrorPathGate.PINTADO, paintPathAlive = true))
    }

    @Test
    fun the_mirror_needs_the_capture_consent() {
        assertFalse(MirrorPathGate.mirrorStartAllowed(consentGiven = false, tokenSpent = false))
        assertFalse(MirrorPathGate.mirrorStartAllowed(consentGiven = true, tokenSpent = true))
        assertTrue(MirrorPathGate.mirrorStartAllowed(consentGiven = true, tokenSpent = false))
    }

    @Test
    fun releasing_no_projection_does_not_spend_the_token() {
        // Auto-mirroring starts the service with no consent: releasing the (absent) projection must not
        // mark the token spent, or Iniciar mirroring can never open the mirror in the same session.
        assertFalse(MirrorPathGate.tokenSpentOnRelease(projectionAlive = false))
        assertTrue(MirrorPathGate.tokenSpentOnRelease(projectionAlive = true))
    }

    @Test
    fun a_late_consent_opens_the_mirror_through_the_running_service() {
        // startMirror returns at its own door when the sockets are open, so the accepted consent must
        // open the mirror path from the start that carries it.
        assertTrue(MirrorPathGate.openMirrorOnConsent(consentJustArrived = true, socketsAlive = true))
        assertFalse(MirrorPathGate.openMirrorOnConsent(consentJustArrived = false, socketsAlive = true))
        assertFalse(MirrorPathGate.openMirrorOnConsent(consentJustArrived = true, socketsAlive = false))
    }
}
