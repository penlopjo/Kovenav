package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorPathGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel

/**
 * **Las dos puertas del camino, solas.** Sale de `MirrorService.kt` por la regla dura 9 de AGENTS.md:
 * el servicio queda con su ciclo de vida, sus sockets y su latido, y las puertas del cuadro (qué productor
 * escribe la superficie del códec) viven aquí.
 *
 * **La regla que trajo la tanda del 2026-11-28:** el códec, el bucle de bombeo y el socket de vídeo se montan
 * **una sola vez** (`PresentationEncoder.ensureCodec`), y cambiar de camino es cambiar el **productor**:
 * - `startEspejo` monta el productor de textura ([MirrorTextureProducer]) sobre la display virtual del
 *   `AUTO_MIRROR` del **aspect del teléfono**, y la mesa `MirrorFrame.encajeOf` encaja el cuadro en la panel.
 * - `startPintado` monta el escritor GL ([GlFrameWriter]) y la app compone su cuadro Kove (teselas + cartas +
 *   anillo), con el móvil encendido o dormido.
 *
 * Lo que está prohibido es `encoder.stop()` al cambiar de puerta: el campo lo midió como la lluvia de
 * parpadeos del bolsillo (`Mirror: encoder stopped` + `modo pintado` en cada `ACTION_SCREEN_ON`,
 * `frames=0 bytes=0KB`), porque cerrar el códec cierra el stream que la Kove está decodificando.
 *
 * La conexión normal usa ventana propia con el móvil encendido y pintado al dormir. El espejo de
 * pantalla es una puerta separada.
 *
 * doc: `docs/tft-feed.md`.
 */

/** **El espejo (el móvil encendido)**: `MediaProjection` + una display virtual con
 *  `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`, que es **la pantalla del teléfono** volcada en la superficie de la
 *  display, y el productor de textura que la encaja en la panel por el viewport de la mesa. No hay ventana de
 *  la app: al mover el mapa del teléfono, la TFT se mueve, y la app **no** pide teselas. Requiere la
 *  aceptación del usuario (la ventana del sistema al Iniciar mirroring); sin esa aceptación el log lo dice y
 *  la app sigue pintando con teselas.
 *
 *  Al pasar se cierra la vía pintada (panel, cola de teselas, GPS del panel, loop de pintura) y se suelta el
 *  productor: **el códec no se para**, y si quedó con el factor del pintado se reconfigura una sola vez en
 *  esta puerta (`TftBitFactor.MIRROR`), sin cerrar el socket de vídeo. */
internal fun MirrorService.startEspejo() {
    // **La puerta se abre con el productor, no con la cadena `mode`** (`MirrorPathGate.mirrorDoorOpen`): el
    // servicio escribe `mode = espejo` al arrancar (la pantalla encendida da el camino), y si la puerta sale por
    // la cadena, el pintado no entra nunca. Medido el 2026-11-28 en el banco del receiver: `camino espejo: el
    // móvil está encendido` y luego `sin productor de textura · sin escritor GL` con `frames=0` en cada latido.
    // El orden de la puerta es `MirrorPathGate.mirrorDoorOpen` (productor → consentimiento → token), y la
    // cadena `mode` nombra el cuadro que ve la Kove, nunca el arranque.
    if (encoder?.mirrorPathAlive == true) return
    // **The guard goes before the teardown.** Without the consent the mirror cannot exist, and closing the
    // paint path + starting it again on every `ACTION_SCREEN_ON` meant `encoder.stop()` + `startAppPaint()`:
    // the reconfigure closed the video socket of the TFT, the decoder lost the stream, and the bike screen
    // flashed the panel and went black. The field measured the wake/sleep churn of the pocket (the screen
    // wakes on notifications), and `Mirror: encoder stopped` + `modo pintado` appeared in the log with the
    // phone in the pocket. With no consent, the paint path stays alive; the log line is the door, written once.
    // **Sin consentimiento el pintado tiene que arrancar de verdad.** The field measured twice (2026-11-24)
    // that this branch wrote `mode = "pintado"` as its log marker and returned: the paint path opens with
    // `if (mode == "pintado") return`, so the marker closed the very door the log promised, and the beat
    // stayed at `frames=0 … sin escritor GL · estado:sin ventana display=-1` while the head unit sat on
    // `Starting full screen nav...`. The marker is the mode string, the path is the frame source: the mode
    // cannot block a start, only a living path can.
    if (projData == null) {
        if (mode != MirrorPathGate.PINTADO) {
            mode = MirrorPathGate.PINTADO
            KoveState.tftPath.value = MirrorPathGate.PINTADO
            KoveLog.add(
                "espejo",
                "el espejo necesita la aceptación del móvil (la ventana de capturar pantalla al Iniciar " +
                    "mirroring): sin ella la app pinta con teselas y la pantalla del móvil no se espeja",
            )
        }
        startPintado()
        return
    }
    // The token of the capture is spent (the projection was released with the last sleep), so the mirror
    // cannot come back: the paint path stays, and the log says the door the rider has to open.
    if (projSpent) {
        if (mode != MirrorPathGate.PINTADO) {
            mode = MirrorPathGate.PINTADO
            KoveState.tftPath.value = MirrorPathGate.PINTADO
            KoveLog.add(
                "espejo",
                "el token de la captura está gastado (el espejo crea una sola display por token): al despertar " +
                    "el móvil sigue el pintado con teselas, y la pantalla del móvil se espeja volviendo a " +
                    "Iniciar mirroring con la ventana de capturar pantalla",
            )
        }
        startPintado()
        return
    }
    stopAppWindow()
    stopPintadoPath()
    val enc = encoder ?: return
    val p = ensureProjection()
    if (p == null) {
        mode = MirrorPathGate.PINTADO
        KoveState.tftPath.value = MirrorPathGate.PINTADO
        KoveLog.add(
            "espejo",
            "el espejo no se pudo construir con la aceptación guardada: la app sigue pintando con teselas",
        )
        startPintado()
        return
    }
    // **The display is guarded in the door.** `createVirtualDisplay` throws `SecurityException` on a
    // projection that already made a display, and that crash killed the service on the field (the uncaught
    // throw in main). The throw is caught, the consent is marked spent, and the paint path takes the encoder
    // back with a log line the rider reads.
    val line = runCatching { enc.startScreenMirror(p) }.getOrElse {
        projSpent = true
        KoveLog.add(
            "espejo",
            "la display del espejo no se pudo crear (${it::class.java.simpleName}: ${it.message}): " +
                "se intenta el pintado con teselas; vuelve a Iniciar mirroring para aceptar la captura",
        )
        null
    }
    if (line == null) {
        mode = MirrorPathGate.PINTADO
        KoveState.tftPath.value = MirrorPathGate.PINTADO
        startPintado()
        return
    }
    mode = MirrorPathGate.ESPEJO
    KoveState.tftPath.value = MirrorPathGate.ESPEJO
    KoveRuntime.tftDisplay = enc.display
    KoveState.tftDisplayId.value = enc.displayId
    KoveState.tftWindow.value = "espejo de la pantalla del móvil"
    enc.requestSyncFrame()
    KoveLog.add("svc", "modo espejo: $line · la app no pide teselas · ${enc.displayStateLine()}")
}

/** **El pintado (el móvil encendido o dormido)**: sin display, sin ventana. La app compone el frame (teselas +
 *  panel + anillo) y lo entrega al GL; es el único camino que sigue pintando con el teléfono en el bolsillo, y
 *  el único que pinta el anillo de la Kove (norma dura 2: en el espejo la pantalla es de otra app, y esa app
 *  manda su propio mando). La cola de teselas y la prefetch (`A`/`P2`) viven aquí: `A` entra con el pintado
 *  vivo, no con la pantalla dormida (`TftMapFetch`). */
internal fun MirrorService.startPintado() {
    // The guard is the **path**, not the mode string: `mode` can be `pintado` as the no-consent log marker
    // with no frame source, and the path has to be built (the field bug of 2026-11-24).
    if (!MirrorPathGate.paintStartAllowed(mode, frameSource != null)) return
    stopAppWindow()
    mode = MirrorPathGate.PINTADO
    KoveState.tftPath.value = MirrorPathGate.PINTADO
    stopEspejoPath()
    val enc = encoder ?: return
    enc.startAppPaint()
    if (!enc.paintPathAlive) {
        KoveLog.add("TFT", "el pintado no pudo abrir el codificador: la TFT no recibe cuadros")
        return
    }
    KoveRuntime.tftDisplay = null
    KoveState.tftDisplayId.value = -1
    val child = CoroutineScope(scope.coroutineContext + Job(scope.coroutineContext[Job]))
    paintScope = child
    val p = TftPaintPanel(this, child)
    KoveRuntime.panel = p
    CameraMirror.attachPanel(p)
    paintPanel = p
    val ms = TftMapSource(this, MirrorService.TFT_WIDTH, MirrorService.TFT_HEIGHT)
    mapSource = ms
    frameSource = TftFrameSource(p.panel, ms, MirrorService.TFT_WIDTH, MirrorService.TFT_HEIGHT)
    // A handlebar press must not wait for the next tick: the step kicks the paint loop, so the camera that
    // the press produced is painted on the spot.
    p.onCamera = {
        frameSource?.markStep()
        handler.removeCallbacks(paintLoop)
        handler.post(paintLoop)
    }
    // The framing the paint path needs: seed it from the rider, so the tile engine has a camera to ask from
    // the first frame (the field read `pantalla 0 · z 0 · conexiones 0` with no camera).
    p.seedCamera()
    handler.removeCallbacks(paintLoop)
    handler.postDelayed(paintLoop, MirrorService.PAINT_INTERVAL_MS)
    startGpsFeed()
    KoveLog.add(
        "svc",
        "modo pintado: la app pinta el frame · ${enc.glStatus()} · panel ${p.describe()} · " +
            "pintando a ${1000 / MirrorService.PAINT_INTERVAL_MS} fps",
    )
}

/** Close the mirror path: the projection first (the system capture belongs to the service), then the display
 *  and the texture producer. **The codec is not stopped**: `encoder?.stop()` was the churn that closed the
 *  video socket of the Kove on every screen wake/sleep (the field measured `Mirror: encoder stopped` +
 *  `modo pintado` in the pocket, and the head unit re-locked on the next stream), so the codec, the pump and
 *  the socket stay alive and only the producer goes. */
internal fun MirrorService.stopEspejoPath() {
    releaseProjection()
    encoder?.detachMirror()
    KoveRuntime.tftDisplay = null
    KoveState.tftDisplayId.value = -1
    KoveState.tftWindow.value = "sin ventana"
}

/** Close the paint path: the loop, the tile workers (each closes its own socket), the GPS feed of the panel,
 *  the view tree, and the GL writer. **The codec stays**: the next producer mounts on the same surface, and
 *  the socket of the video never closes. */
internal fun MirrorService.stopPintadoPath() {
    handler.removeCallbacks(paintLoop)
    androidAutoDisplayed = false
    stopGpsFeed()
    mapSource?.stopFetching()
    mapSource = null
    frameSource = null
    paintPanel?.close()
    paintPanel = null
    paintScope?.cancel()
    paintScope = null
    encoder?.detachPaint()
}
