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
 *
 * **El camino no es un ajuste** (la lectura del rider del 2026-11-28, `la proyección la hace bien` sin tocar
 * las filas de `Camino de la TFT`): el camino lo da la pantalla de entrar, y lo que queda fijado es el coste
 * de cada camino (el bitfactor) y que cambiar de productor no es cambiar el códec.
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
    fun el_camino_lo_da_la_pantalla_de_entrar_y_no_un_ajuste() {
        // La lectura del rider del 2026-11-28: `la proyección la hace bien` sin tocar ninguna fila de camino,
        // y las dos tandas del 2026-11-24: `espejo` con el móvil encendido, `pintado` con el móvil apagado.
        // Con la pantalla encendida la TFT espeja; con la pantalla apagada la app pinta su cuadro.
        assertEquals(MirrorPathGate.VENTANA, MirrorPathGate.pathOfScreen(screenOn = true))
        assertEquals(MirrorPathGate.PINTADO, MirrorPathGate.pathOfScreen(screenOn = false))
        // Lo que sí es regla es que el camino que da la pantalla decide la superficie y el anillo: con la
        // pantalla encendida la superficie es la pantalla ajena, y el anillo de la Kove no se pinta sobre
        // ella; con la pantalla apagada la app pinta su cuadro y su anillo.
        assertTrue(MirrorPathGate.ringPainted(MirrorPathGate.pathOfScreen(screenOn = true)))
        assertTrue(MirrorPathGate.ringPainted(MirrorPathGate.pathOfScreen(screenOn = false)))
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

    @Test
    fun pantalla_cambia_panel_propio_sin_alterar_el_espejo_explicito() {
        assertEquals(MirrorPathGate.VENTANA, MirrorPathGate.screenTarget(true, MirrorPathGate.PINTADO, true))
        assertEquals(MirrorPathGate.PINTADO, MirrorPathGate.screenTarget(true, MirrorPathGate.VENTANA, false))
        assertEquals(MirrorPathGate.ESPEJO, MirrorPathGate.screenTarget(false, MirrorPathGate.ESPEJO, false))
        assertEquals(MirrorPathGate.ESPEJO, MirrorPathGate.screenTarget(false, MirrorPathGate.ESPEJO, true))
    }

    @Test
    fun con_android_auto_on_el_panel_es_pintado_en_los_dos_estados_de_la_pantalla() {
        // La lectura del rider del 2026-12-05: Android Auto debe funcionar con el móvil encendido y
        // apagado. El frame es un bitmap que el escritor GL pinta en los dos estados; lo que cambia es
        // el enrutado: con la opcion on el camino del panel es pintado siempre. Con la opcion off se
        // conserva el enrutado natural (la opcion no sustituye nada), y el espejo explicito no se toca.
        assertEquals(MirrorPathGate.PINTADO, MirrorPathGate.panelPathForScreen(screenOn = true, androidAutoOn = true))
        assertEquals(MirrorPathGate.PINTADO, MirrorPathGate.panelPathForScreen(screenOn = false, androidAutoOn = true))
        assertEquals(MirrorPathGate.VENTANA, MirrorPathGate.panelPathForScreen(screenOn = true, androidAutoOn = false))
        assertEquals(MirrorPathGate.PINTADO, MirrorPathGate.panelPathForScreen(screenOn = false, androidAutoOn = false))
        assertEquals(MirrorPathGate.PINTADO, MirrorPathGate.screenTarget(true, MirrorPathGate.VENTANA, true, true))
        assertEquals(MirrorPathGate.PINTADO, MirrorPathGate.screenTarget(true, MirrorPathGate.VENTANA, false, true))
        assertEquals(MirrorPathGate.ESPEJO, MirrorPathGate.screenTarget(false, MirrorPathGate.ESPEJO, true, true))
    }

    @Test
    fun la_pantalla_escribe_la_puerta_y_no_cambia_el_camino() {
        // La lectura del rider del 2026-11-28: el camino lo da la puerta de entrar, y la pantalla sólo
        // escribe lo que el camino vivo hace. Las cuatro palabras tienen que nombrar el camino actual, no
        // cambiarlo.
        val espejoOff = MirrorPathGate.screenLine(MirrorPathGate.ESPEJO, false)
        assertTrue(espejoOff.contains("el camino sigue espejo"))
        assertTrue(espejoOff.contains("el códec no se para"))
        assertTrue(MirrorPathGate.screenLine(MirrorPathGate.ESPEJO, true).contains("vuelve a volcar"))
        assertTrue(MirrorPathGate.screenLine(MirrorPathGate.PINTADO, true).contains("el camino no cambia"))
        assertTrue(MirrorPathGate.screenLine(MirrorPathGate.PINTADO, false).contains("sigue pintando"))
        assertTrue(MirrorPathGate.screenLine(MirrorPathGate.NONE, true).contains("no cambia nada"))
    }

    @Test
    fun la_puerta_del_espejo_se_abre_con_el_productor_y_no_con_la_cadena_mode() {
        // La medción del 2026-11-28 en el banco del receiver: el servicio escribió `mode = espejo` al arrancar
        // (el móvil encendido) antes de llamar a la puerta, y `startEspejo` salió por `mode == espejo`; el
        // pintado no entró nunca, y cada latido quedó en `sin productor de textura · sin escritor GL` y
        // `frames=0`. La marca de «el camino está vivo» es el productor del codificador.
        assertTrue(MirrorPathGate.mirrorDoorOpen(consentGiven = true, tokenSpent = false, mirrorPathAlive = false))
        assertFalse(MirrorPathGate.mirrorDoorOpen(consentGiven = true, tokenSpent = false, mirrorPathAlive = true))
        assertFalse(MirrorPathGate.mirrorDoorOpen(consentGiven = false, tokenSpent = false, mirrorPathAlive = false))
        assertFalse(MirrorPathGate.mirrorDoorOpen(consentGiven = true, tokenSpent = true, mirrorPathAlive = false))
    }
}
