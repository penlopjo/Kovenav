package es.penlopjo.kovenav.mirror

import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState

/**
 * **La puerta de Android Auto, sola.** Sale de `MirrorPaintLoop.kt` por la regla dura 9 de AGENTS.md:
 * el dial, el cooldown y la caida son de la opcion, no del latido del pintado.
 *
 * **La regla que trajo la tanda del 2026-12-05** (`tmp/device/2026-12-05-auto-toggle/kk3.log`): la puerta
 * vivia solo dentro de `paintTick()`, y `startAppWindow` cierra el bucle de pintura (`stopPintadoPath` →
 * `removeCallbacks(paintLoop)`). Cuando la TFT volvio al camino ventana (15:45:18, `TCP: all servers
 * closed`), el cooldown de 30 s expiro pero **nadie volvio a dialar**: 1 `dialled` en 7459 lineas de log,
 * y la linea «el camino es ventana» escrita 0 veces — la puerta no se evaluaba nunca. La puerta ahora
 * late sola cada 5 s desde el ticker del servicio, **independiente del camino**, y el latido del pintado
 * solo consume el frame decodificado.
 *
 * El enlace ([AndroidAutoLink]) escribe sus propias caidas (gearhead ausente, servidor mudo, sesion
 * cerrada); la puerta solo observa el estado terminal, deja el cooldown y vuelve a dialar cuando el
 * camino pintado este vivo. Nunca diala en ventana/espejo: ahi no hay escritor GL y el dial seria un
 * socket desperdiciado.
 */
private var lastAutoPathWarn = 0L

/** Lo que la puerta hace cada 5 s: dialar, ver la caida, dejar el cooldown y nombrar el camino que falta. */
internal fun MirrorService.androidAutoGate() {
    val auto = androidAutoLink
    if (!KoveState.androidAuto.value) {
        // La opcion se apago (Ajustes): el enlace se suelta y el paint loop consume la carta otra vez.
        if (auto != null) {
            auto.stop()
            androidAutoLink = null
            androidAutoFramesSeen = 0L
        }
        return
    }
    // **El camino pintado es el unico con escritor GL**: en ventana/espejo no hay nada que pintar. La
    // linea nombra el camino medido (norma dura 5) y se throttlea: el movil despierto puede estar
    // horas, y una linea por latido es ruido.
    if (encoder == null || frameSource == null) {
        if (SystemClock.elapsedRealtime() - lastAutoPathWarn > 30_000L) {
            lastAutoPathWarn = SystemClock.elapsedRealtime()
            KoveLog.add(
                "android-auto",
                "el camino es $mode (sin escritor GL): Android Auto no puede pintar; el dial espera al " +
                    "camino pintado (movil dormido / bolsillo) -- la carta sigue (mapa)",
            )
        }
        return
    }
    if (auto != null && (auto.state == "failed" || auto.state == "lost")) {
        KoveLog.add(
            "android-auto",
            "Android Auto se cayo (${auto.lastError.ifEmpty { "sin detalle" }}) -- la carta sigue (mapa) · " +
                "reintento en 30 s",
        )
        auto.stop()
        androidAutoLink = null
        androidAutoFramesSeen = 0L
        androidAutoCooldownUntil = SystemClock.elapsedRealtime() + 30_000L
        return
    }
    if (auto != null) return // vivo: el latido del pintado consume sus frames
    if (SystemClock.elapsedRealtime() < androidAutoCooldownUntil) return
    // El dial: el enlace loggea cada paso (`dialled -- phone (5277)`, `primer frame decodificado`).
    androidAutoLink = AndroidAutoLink(this).also { it.start() }
}