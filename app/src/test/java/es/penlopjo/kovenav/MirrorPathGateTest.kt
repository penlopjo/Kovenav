package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MirrorPathGate
import org.junit.Assert.assertEquals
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

    @Test
    fun la_pantalla_no_cambia_el_camino() {
        // Lo que el campo midió el 2026-11-24: la pantalla mandaba el camino, y cada cambio paraba y
        // reconfiguraba el códec, así que el socket de vídeo de la Kove se cerraba y el decoder perdía el
        // stream (la lluvia de parpadeos del bolsillo, `frames=0`). El camino es el ajuste del rider.
        assertEquals(MirrorPathGate.PINTADO, MirrorPathGate.pathAfterScreen(MirrorPathGate.PINTADO, true))
        assertEquals(MirrorPathGate.PINTADO, MirrorPathGate.pathAfterScreen(MirrorPathGate.PINTADO, false))
        assertEquals(MirrorPathGate.ESPEJO, MirrorPathGate.pathAfterScreen(MirrorPathGate.ESPEJO, true))
        assertEquals(MirrorPathGate.ESPEJO, MirrorPathGate.pathAfterScreen(MirrorPathGate.ESPEJO, false))
    }

    @Test
    fun una_clave_perdida_cae_al_pintado_y_el_espejo_no_se_pone_solo() {
        // El espejo es la elección del rider, y la app no la toma por él: una prefs sin valor da el camino
        // que no pide consentimiento y no toca la pantalla del teléfono.
        assertEquals(MirrorPathGate.PINTADO, MirrorPathGate.pathOf(""))
        assertEquals(MirrorPathGate.ESPEJO, MirrorPathGate.pathOf("espejo"))
        assertEquals(MirrorPathGate.PINTADO, MirrorPathGate.pathOf("pintado"))
        // Un valor que no es camino cae al pintado.
        assertEquals(MirrorPathGate.PINTADO, MirrorPathGate.pathOf("nada"))
        assertEquals(MirrorPathGate.ESPEJO, MirrorPathGate.pathOf(MirrorPathGate.ESPEJO))
    }

    @Test
    fun el_pintado_corre_con_el_telefono_encendido_y_dormido() {
        // La superficie del encoder es la TFT virtual, y el cuadro lo escribe la app: encendido o apagado,
        // el pintado pinta igual. La única esclusa es que el camino ya esté vivo.
        assertTrue(MirrorPathGate.paintShouldRun(MirrorPathGate.PINTADO, paintPathAlive = false))
        assertFalse(MirrorPathGate.paintShouldRun(MirrorPathGate.PINTADO, paintPathAlive = true))
        assertFalse(MirrorPathGate.paintShouldRun(MirrorPathGate.ESPEJO, paintPathAlive = false))
    }

    @Test
    fun el_espejo_necesita_consentimiento_y_pantalla_encendida() {
        assertTrue(MirrorPathGate.mirrorShouldRun(MirrorPathGate.ESPEJO, true, false, true))
        assertFalse(MirrorPathGate.mirrorShouldRun(MirrorPathGate.ESPEJO, false, false, true))
        assertFalse(MirrorPathGate.mirrorShouldRun(MirrorPathGate.ESPEJO, true, true, true))
        // AUTO_MIRROR copia la pantalla: una pantalla apagada no tiene nada que copiar, y el camino
        // **sigue** siendo espejo (la app espejada deja de mandar cuadro, y la línea lo dice).
        assertFalse(MirrorPathGate.mirrorShouldRun(MirrorPathGate.ESPEJO, true, false, false))
        assertFalse(MirrorPathGate.mirrorShouldRun(MirrorPathGate.PINTADO, true, false, true))
    }

    @Test
    fun el_anillo_se_pinta_solo_en_pintado() {
        // Norma dura 2: un anillo, una superficie, una llave. El espejo es la pantalla de otra app (DMD2,
        // OsmAnd, Google Maps), y esa app gestiona su propio mando: pintar llaves propias sobre la
        // superficie ajena es el bug de `●` copiando lo que el rider no miraba.
        assertTrue(MirrorPathGate.ringPainted(MirrorPathGate.PINTADO))
        assertFalse(MirrorPathGate.ringPainted(MirrorPathGate.ESPEJO))
    }
}
