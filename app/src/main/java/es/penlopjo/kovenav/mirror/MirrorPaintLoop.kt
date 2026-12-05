package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.BuildConfig
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorPathGate
import es.penlopjo.kovenav.core.TftBitFactor
import es.penlopjo.kovenav.core.TftPreview
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * **El latido del pintado, solo.** Sale de `MirrorService.kt` por la regla dura 9 de AGENTS.md: el latido
 * es la superficie que habla con el encoder, y su lectura de campo (el factor de bits, el frame que cambia,
 * el PNG del banco) vive con ella. El bucle `Runnable` queda en el servicio, porque es el `handler` el que
 * lo re-postea; aquí vive lo que se hace en cada latido.
 *
 * **La regla que se conserva:** ~10 Hz en el **mismo hilo** del árbol de vistas, y un frame sólo cuando algo
 * cambió (la cámara se movió, la panel invalidó, las teselas llegaron). El codec se reconfigura en el mismo
 * hilo del pintado, antes de pintar, así ningún frame se pinta mientras el codec se reconfigura.
 */
internal var lastMirrorFrames = -1
internal var lastMirrorAvail = -1
internal var lastMirrorBeats = 0
private var lastAutoPathWarn = 0L
private val dumpPending = AtomicBoolean(false)

internal fun MirrorService.paintTick() = tftTrace("KoveNav TFT tick") {
    val enc = encoder
    val src = frameSource
    // **Android Auto** (opcion opt-in por rider): el paint solo existe en el camino PINTADO (el GL
    // writer se crea ahí); en el camino VENTANA (móvil despierto) el dial no viaja de más, y el log
    // dice lo que falta.
    if (KoveState.androidAuto.value && src == null) {
        if (SystemClock.elapsedRealtime() - lastAutoPathWarn > 5_000L) {
            lastAutoPathWarn = SystemClock.elapsedRealtime()
            KoveLog.add(
                "android-auto",
                "el camino es ventana (móvil despierto): no hay GL writer, la TFT deja la pantalla del móvil; " +
                    "para que Android Auto pinta hay que dormir el móvil (bolsillo) — el pintado se monta ahí",
            )
        }
        return@tftTrace
    }
    if (enc == null || src == null) return@tftTrace
    // La capa que el rider cambió (chip `Foto` / `Híbrida` / `Carretera` en el panel de la moto, o
    // la carta del teléfono) manda los bits por píxel: la foto paga 3, la carretera paga 2, y el
    // factor se lee al configurar el codec. Aquí se decide el reinicio en el **mismo hilo del
    // pintado**, antes de pintar, así ningún frame se pinta mientras el codec se reconfigura.
    val wantBits = TftBitFactor.of(KoveState.mapType.value)
    // **La mesa es por camino, y el reinicio paga las dos columnas**: el codificador que entró con la mesa del
    // espejo (3 bits, clave cada 1) tiene que venir a la mesa del pintado (2 bits, clave cada 5) en este mismo
    // reinicio. Medido el 2026-11-28 en el banco: el servicio montó el codificador con la mesa del camino de
    // entrar (espejo), el pintado entró sin consentimiento, y la línea escribió `el códec se reconfigura con 2
    // bits/píxel y clave cada 1 s` — los bits sí vinieron, la clave se quedó en la del espejo porque el bucle
    // llamaba a `restartForBitFactor(wantBits)` con la clave por defecto.
    val wantKeys = TftBitFactor.keyframesOfPath(MirrorPathGate.PINTADO)
    if (TftBitFactor.needsRestart(enc.currentBitFactor, wantBits) || enc.currentKeyframes != wantKeys) {
        tftTrace("KoveNav TFT codec restart") { enc.restartForBitFactor(wantBits, wantKeys) }
    }
    // **Android Auto** (opcion opt-in por rider): si esta ON, el TFT pinta lo que Android Auto manda
    // por el servidor 5277 (decodificado y escalado al tamano del panel). Si el enlace no descifra,
    // se loggea la caida y se cae a la carta del mapa -- nunca glass negro para el rider.
    if (KoveState.androidAuto.value) {
        val auto = androidAutoLink
        if (auto != null && auto.state != "failed" && auto.state != "lost") {
            val bmp = auto.latestFrame
            if (bmp != null && auto.framesDecoded != androidAutoFramesSeen) {
                androidAutoFramesSeen = auto.framesDecoded
                val scaled = runCatching { scaleAndroidAutoFrame(bmp) }.onFailure { e ->
                    KoveLog.add("android-auto", "no se pudo escalar el frame: ${e.message}")
                }.getOrNull()
                if (scaled != null) {
                    // La preview se copia ANTES de recircular el frame: el bolsillo no paga la copia.
                    if (TftPreview.publish(KoveState.tftPreviewOn.value, KoveState.frames.value)) {
                        runCatching { KoveState.tftPreview.value = TftPreview.copyForUi(scaled) }
                    }
                    runCatching { enc.paintFrame(scaled) }.onFailure { e ->
                        KoveLog.add("android-auto", "el frame Android Auto no llego al encoder: ${e.message}")
                    }
                    scaled.recycle()
                }
            }
            return@tftTrace
        }
        // Estado de fallo: loggea la caida una vez, deja un cooldown, y cae a la carta del mapa.
        if (auto != null) {
            KoveLog.add("android-auto", "Android Auto se cayo (${auto.lastError.ifEmpty { "sin detalle" }}) -- la carta sigue (mapa) · reintento en 30 s")
            auto.stop()
            androidAutoLink = null
            androidAutoFramesSeen = 0L
            androidAutoCooldownUntil = SystemClock.elapsedRealtime() + 30_000L
        }
        if (SystemClock.elapsedRealtime() < androidAutoCooldownUntil) {
            // Cooldown: la carta sigue; no se reintenta el dial.
        } else {
            androidAutoLink = AndroidAutoLink(this).also { it.start() }
            return@tftTrace
        }
    } else {
        if (androidAutoLink != null) {
            androidAutoLink?.stop()
            androidAutoLink = null
            androidAutoFramesSeen = 0L
        }
    }
    // A frame is made only when something changed (the camera moved, the panel invalidated, tiles
    // arrived). Nothing changed costs no bitmap, no upload, no encoder frame: the head unit keeps
    // the last picture, and the phone keeps the cycles it was spending on an unchanged screen.
    if (tftTrace("KoveNav TFT needs paint") { src.needsPaint() }) {
        // **Una** composición por latido: la copia del preview es el frame que entra al encoder,
        // no una segunda pintura. La preview nunca paga dos dibujados de panel y teselas.
        val bmp = runCatching { tftTrace("KoveNav TFT compose") { src.compose() } }.onFailure { e ->
            KoveLog.add("TFT", "no se pudo componer el cuadro: ${e.javaClass.simpleName}: ${e.message}")
        }.getOrNull()
        if (bmp != null) {
            runCatching { tftTrace("KoveNav TFT encoder input") { enc.paintFrame(bmp) } }
                .onFailure { e ->
                    KoveLog.add(
                        "TFT",
                        "el frame pintado no llegó al encoder: ${e.javaClass.simpleName}: ${e.message}",
                    )
                }
            // El preview del teléfono: con la preview cerrada el bolsillo no paga copia, y con la
            // preview abierta la copia es a media resolución y cada 10 frames (`TftPreview.publish`
            // es la regla, y la regla es el coste). Se publica **después** de pintar.
            if (TftPreview.publish(KoveState.tftPreviewOn.value, KoveState.frames.value)) {
                runCatching {
                    KoveState.tftPreview.value = tftTrace("KoveNav TFT preview copy") { TftPreview.copyForUi(bmp) }
                    KoveState.tftStatusLine.value = src.statusLine()
                }
            }
        }
    }
    // **El congelador del espejo se escribe en el log** (norma dura 5): el productor vive, la pantalla cambia,
    // y `cuadros` no sube es la puerta que la mesa midió el 2026-11-28. El latido compara el contador con el
    // del latido anterior; a los 3 s sin cuadro se escribe una vez, y la línea se borra cuando el contador vuelve.
    if (enc.mirrorPathAlive) {
        val f = enc.mirrorFrames
        val a = enc.mirrorAvailable
        // La display manda (el contador del listener sube) y el productor no pinta: el bucle está bloqueado
        // en el swap. La pantalla quieta es reposo, no fallo, y no escribe línea.
        if (a > lastMirrorAvail && f == lastMirrorFrames) {
            lastMirrorBeats += 1
            if (lastMirrorBeats == 30) {
                KoveLog.add(
                    "espejo",
                    "la display manda cuadros y el productor no pinta: se bloqueó en el swap · " +
                        "mandados $a · pintados $f · el códec sacó ${KoveState.frames.value} frames",
                )
            }
        } else if (f != lastMirrorFrames) {
            lastMirrorBeats = 0
        }
        lastMirrorFrames = f
        lastMirrorAvail = a
    } else {
        lastMirrorFrames = -1
        lastMirrorAvail = -1
        lastMirrorBeats = 0
    }
    if (BuildConfig.DEBUG && SystemClock.elapsedRealtime() - lastDump > 30_000L) {
        // The bench check: the composed frame is dumped to PNG so `tools/png-probe.py` can
        // measure the bands of the painted picture, not just the state flags of the ticker.
        // The path is the app's **external** files dir: the internal `filesDir` is not pullable
        // with adb, and the field bench is a pull.
        lastDump = SystemClock.elapsedRealtime()
        val out = getExternalFilesDir(null)?.resolve("tft_service.png")
        if (out != null && dumpPending.compareAndSet(false, true)) {
            var snapshot: android.graphics.Bitmap? = null
            try {
                val bmp = tftTrace("KoveNav TFT snapshot") { src.snapshot() }.also { snapshot = it }
                val status = src.statusLine()
                Thread({
                    try {
                        FileOutputStream(out).use { check(bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
                        KoveLog.add("pintado", "frame compuesto volcado en ${out.absolutePath} · $status")
                    } catch (e: Exception) {
                        KoveLog.add("TFT", "el volcado del frame falló: ${e.message}")
                    } finally {
                        bmp.recycle()
                        dumpPending.set(false)
                    }
                }, "tft-png").start()
                snapshot = null
            } catch (e: Exception) {
                snapshot?.recycle()
                dumpPending.set(false)
                KoveLog.add("TFT", "la copia del frame falló: ${e.message}")
            }
        }
    }
}


/** Escala el frame Android Auto al tamano del panel del Kove (600x1024). Recorta el centro para
 *  rellenar el panel: conserva el contenido (la UI completa) sin estirar a los lados. */
private fun scaleAndroidAutoFrame(bmp: Bitmap): Bitmap {
    val targetW = MirrorService.TFT_WIDTH
    val targetH = MirrorService.TFT_HEIGHT
    val scale = maxOf(targetW.toFloat() / bmp.width, targetH.toFloat() / bmp.height)
    val scaledW = (bmp.width * scale).toInt().coerceAtLeast(1)
    val scaledH = (bmp.height * scale).toInt().coerceAtLeast(1)
    val scaled = Bitmap.createScaledBitmap(bmp, scaledW, scaledH, true)
    val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val srcLeft = (scaledW - targetW) / 2
    val srcTop = (scaledH - targetH) / 2
    canvas.drawBitmap(scaled, -srcLeft.toFloat(), -srcTop.toFloat(), null)
    scaled.recycle()
    return out
}
