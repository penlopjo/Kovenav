package es.penlopjo.kovenav.mirror

import android.content.Context
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.PowerManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.MirrorPathGate

/**
 * **El consentimiento de la captura y su proyección, solos.** Sale de `MirrorService.kt` por la regla dura
 * 9 de AGENTS.md: el token del sistema es una sola responsabilidad, y toda su lectura de campo vive aquí.
 *
 * **La regla que se conserva:** el token es **de un solo uso**.
 * `MediaProjection.createVirtualDisplay` se llama una vez por instancia, y `releaseProjection()` mata la
 * instancia. Después del primer sueño el mirroring no se reconstruye con el consentimiento guardado (el
 * crash de campo del 2026-11-22: `SecurityException: Don't re-use the resultData` en
 * `PresentationEncoder.startScreenMirror` en `ACTION_SCREEN_ON`), así que la bandera dice que el token está
 * gastado, `startEspejo` toma la rama sin consentimiento, pinta con teselas, y el log nombra la puerta: el
 * rider vuelve a aceptar la ventana de captura en la app (`Iniciar mirroring`).
 */
/** The projection, built once from the accepted consent. The service is already foreground with the
 *  `mediaProjection` type (Android 14 asks that order), so the call is legal here. The callback is
 *  the field signal of the mirror dying: the system stops the projection when the user cancels the
 *  capture, and the paint path takes the encoder back. */
internal fun MirrorService.ensureProjection(): MediaProjection? {
    projection?.let { return it }
    val d = projData ?: return null
    val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
    val p = runCatching { mgr.getMediaProjection(projCode, d) }.getOrNull() ?: return null
    projection = p
    val cb = object : MediaProjection.Callback() {
        override fun onCapturedContentResize(width: Int, height: Int) {
            if (projection !== p) return
            encoder?.resizeMirrorCapture(width, height)
                ?: KoveLog.add("espejo", "cambió la captura a ${width}x$height, pero no hay codificador")
        }

        /** Resize the existing projection; MediaProjection consent cannot create a second display. */
        internal fun PresentationEncoder.resizeMirrorCapture(captureWidth: Int, captureHeight: Int) {
            if (captureWidth <= 0 || captureHeight <= 0) {
                KoveLog.add("espejo", "tamaño de captura inválido ${captureWidth}x$captureHeight")
                return
            }
            val vd = virtualDisplay
            val producer = mirrorProducer
            if (vd == null || producer == null) {
                KoveLog.add("espejo", "captura ${captureWidth}x$captureHeight sin display o productor")
                return
            }
            val (w, h) = MirrorFrame.displayOf(captureWidth, captureHeight)
            KoveLog.add("espejo", "captura Android ${captureWidth}x$captureHeight · display solicitada ${w}x$h")
            producer.resizeCapture(w, h, vd, dpi)
        }

        override fun onStop() {
            runCatching { p.unregisterCallback(this) }
            if (projection !== p) return
            projection = null
            KoveLog.add("espejo", "la captura la paró el sistema: el espejo se apaga (el token de la captura está " +
                "gastado, el camino sigue espejo, y el códec no se para): la TFT queda sin cuadro hasta volver a " +
                "Iniciar mirroring")
            // **El camino no cambia.** Lo que se suelta es el productor y la display, no el códec: el socket de
            // vídeo queda abierto, y la Kove guarda el último cuadro. La puerta que devuelve el espejo es la
            // ventana de capturar pantalla (`Iniciar mirroring`), y la línea la nombra.
            projSpent = true
            encoder?.detachMirror()
        }
    }
    p.registerCallback(cb, handler)
    return p
}

internal fun MirrorService.releaseProjection() {
    // **Only a projection that existed spends the token.** `stopEspejoPath()` runs on the switch to
    // the paint path, and the paint path is the path the service takes when the rider never answered
    // the capture dialog: marking the token spent here closed `Iniciar mirroring` for the whole
    // session, so the mirror could never be built after a late acceptance.
    if (!MirrorPathGate.tokenSpentOnRelease(projection != null)) return
    projection?.let { runCatching { it.stop() } }
    projection = null
    // The token goes with the projection: after the release the system refuses a second display built
    // from the same consent, so the mirror path is spent until the rider re-accepts the window.
    projSpent = true
}

/** **El pintado (el móvil apagado)**: sin display, sin ventana. La app compone el frame (teselas +
 *  panel + anillo) y lo entrega al GL; es el único camino que sigue pintando con el teléfono en el
 *  bolsillo. La cola de teselas y la prefetch (`A`/`P2`) viven aquí: con la pantalla apagada, el
 *  centro de una pantalla nueva se contesta en paralelo por los datos del teléfono. */
/** Medida inicial de la pantalla; Android puede comunicar después el tamaño real de la captura. */
internal fun MirrorService.phoneMetrics(): Triple<Int, Int, Int> {
    val b = getSystemService(android.view.WindowManager::class.java).currentWindowMetrics.bounds
    return Triple(b.width(), b.height(), resources.displayMetrics.densityDpi)
}

/** **La puerta de la pantalla, en las palabras del rider.** La pantalla **no** cambia el camino: encendida el
 *  espejo vuelve a volcar cuadro, apagada el espejo se apaga (la display virtual queda en OFF) y el camino
 *  sigue espejo; en pintado los dos estados siguen pintando. La línea lleva el estado **medido** de la display
 *  y los contadores del productor, porque `Display#state` es la fuente del estado de la pantalla de la Kove. */
internal fun MirrorService.screenDoor(on: Boolean) {
    val line = if (appPanelSelected) {
        if (mode == MirrorPathGate.VENTANA) "el móvil está encendido: la ventana propia alimenta la TFT"
        else "el pintado propio alimenta la TFT"
    } else MirrorPathGate.screenLine(mode, on)
    val state = encoder?.displayStateLine().orEmpty()
    val producers = encoder?.glStatus().orEmpty()
    KoveLog.add(
        "espejo",
        "$line · camino $mode · display ${encoder?.displayId} · $state · $producers · " +
            "frames=${KoveState.frames.value}",
    )
}

/** The state of the phone screen, read by the service (the same `isInteractive` the wake
 *  receiver stamps in [KoveState.phoneAwake]). */
internal fun MirrorService.phoneIsAwake(): Boolean =
    (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
