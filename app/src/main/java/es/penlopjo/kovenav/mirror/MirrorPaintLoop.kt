package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.BuildConfig
import es.penlopjo.kovenav.core.AndroidAutoPaintRules
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.MirrorPathGate
import es.penlopjo.kovenav.core.RemoteCursor
import es.penlopjo.kovenav.core.TftBitFactor
import es.penlopjo.kovenav.core.TftPreview
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import androidx.compose.ui.graphics.toArgb
import es.penlopjo.kovenav.ui.theme.CartWhite
import es.penlopjo.kovenav.ui.theme.RouteCasing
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
private val dumpPending = AtomicBoolean(false)

internal fun MirrorService.paintTick() = tftTrace("KoveNav TFT tick") {
    val enc = encoder
    val src = frameSource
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
    // **Android Auto** (opcion opt-in por rider): el latido solo **consume** el frame decodificado en
    // el hilo del pintado; el dial, el cooldown y la caida viven en `MirrorAndroidAuto.androidAutoGate`,
    // que late sola cada 5 s (la tanda del 2026-12-05 midio que una puerta que solo vive aqui deja el
    // re-dial huerfano cuando el camino pasa a ventana). Con la opcion on y el enlace vivo, el frame de
    // Android Auto sustituye a la carta; si el enlace cae, la carta del mapa sigue (nunca glass negro).
    val auto = androidAutoLink
    val autoFrame = auto?.latestFrame
    if (AndroidAutoPaintRules.useAuto(
            KoveState.androidAuto.value || KoveState.androidAutoStandalone.value,
            auto?.state, autoFrame != null,
        )) {
        if (auto != null && autoFrame != null) {
            val frameCount = autoFrame.number
            if (frameCount != androidAutoFramesSeen || !androidAutoDisplayed) {
                val scaled = runCatching { scaleAndroidAutoFrame(autoFrame.bitmap) }.onFailure { e ->
                    KoveLog.add("android-auto", "no se pudo escalar el frame: ${e.message}")
                }.getOrNull()
                if (scaled != null) {
                    val painted = runCatching { enc.paintFrame(scaled) }.onFailure { e ->
                        KoveLog.add("android-auto", "el frame Android Auto no llego al encoder: ${e.message}")
                    }.isSuccess
                    if (painted) {
                        androidAutoFramesSeen = frameCount
                        if (!androidAutoDisplayed) {
                            KoveLog.add("android-auto", "primer frame pintado: Android Auto sustituye al mapa")
                        }
                        androidAutoDisplayed = true
                        if (TftPreview.publish(KoveState.tftPreviewOn.value, KoveState.frames.value)) {
                            runCatching { KoveState.tftPreview.value = TftPreview.copyForUi(scaled) }
                        }
                        dumpAndroidAutoFrame(scaled)
                    }
                    scaled.recycle()
                    if (painted) return@tftTrace
                }
            } else {
                return@tftTrace
            }
        }
    }
    // A frame is made only when something changed (the camera moved, the panel invalidated, tiles
    // arrived). Nothing changed costs no bitmap, no upload, no encoder frame: the head unit keeps
    // the last picture, and the phone keeps the cycles it was spending on an unchanged screen.
    if (AndroidAutoPaintRules.paintMap(
            tftTrace("KoveNav TFT needs paint") { src.needsPaint() }, androidAutoDisplayed,
        )
    ) {
        // **Una** composición por latido: la copia del preview es el frame que entra al encoder,
        // no una segunda pintura. La preview nunca paga dos dibujados de panel y teselas.
        val bmp = runCatching { tftTrace("KoveNav TFT compose") { src.compose() } }.onFailure { e ->
            KoveLog.add("TFT", "no se pudo componer el cuadro: ${e.javaClass.simpleName}: ${e.message}")
        }.getOrNull()
        if (bmp != null) {
            val painted = runCatching { tftTrace("KoveNav TFT encoder input") { enc.paintFrame(bmp) } }
                .onFailure { e ->
                    KoveLog.add(
                        "TFT",
                        "el frame pintado no llegó al encoder: ${e.javaClass.simpleName}: ${e.message}",
                    )
                }
                .isSuccess
            if (painted && androidAutoDisplayed) {
                androidAutoDisplayed = false
                KoveLog.add("android-auto", "el mapa vuelve a la TFT")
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


/** Fits the complete secondary screen into the visible band without cropping. */
private fun scaleAndroidAutoFrame(bmp: Bitmap): Bitmap {
    val targetW = MirrorService.TFT_WIDTH
    val targetH = MirrorService.TFT_HEIGHT
    // **La franja, no el lienzo entero** (campo 2026-12-07): a sangre completa (cover), la
    // cabecera y el pie que la moto pinta encima (velocidad, rpm) tapaban el pie de Android
    // Auto. El frame encaja en la franja visible de los sliders Margen Cabecera/Pie de la carta
    // Android Auto (`KoveState.androidAutoMargins`, suyos: el espejo del teléfono tiene los
    // suyos) -- el rider mide la franja con el ojo en la moto. Con el interruptor
    // «Estirar en horizontal» (`KoveState.androidAutoStretch`) el vídeo se estira a lo ancho
    // de la franja y desaparecen las franjas laterales; apagado, encaja proporcional.
    val mode = if (KoveState.androidAutoStretch.value) MirrorFrame.STRETCH else MirrorFrame.FIT
    val e = MirrorFrame.encajeOf(mode, bmp.width, bmp.height, KoveState.androidAutoMargins.value)
    val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(RouteCasing.toArgb())
    canvas.drawBitmap(
        bmp, null,
        RectF(e.x.toFloat(), e.y.toFloat(), (e.x + e.w).toFloat(), (e.y + e.h).toFloat()),
        Paint(Paint.FILTER_BITMAP_FLAG),
    )
    if (RemoteCursor.active && RemoteCursor.available) {
        drawRemoteCursor(canvas, e, bmp.width, bmp.height)
    }
    return out
}

/** The cursor ring in panel space: bigger than one step so the rider sees where `●` will tap.
 *  The bench preview ([es.penlopjo.kovenav.debug.AutoPreviewActivity]) paints the same ring as a
 *  View over the ImageView; this is the TFT paint side of that rule (banco 2026-12-07). */
private const val CURSOR_RING_PX = 64f
private const val CURSOR_STROKE_PX = 5f
private const val CURSOR_FILL_ALPHA = 0x55 / 255f

/** Draws the AA cursor ([RemoteCursor]) over the already scaled frame: the point travels in
 *  decoded-frame coordinates (720×1280) and the ring is painted in panel coordinates (600×1024)
 *  through the same [e] the video occupies, so the ring lands on the cursor in both encajes. */
private fun drawRemoteCursor(canvas: Canvas, e: MirrorFrame.Encaje, srcW: Int, srcH: Int) {
    val cx = e.x + RemoteCursor.x * (e.w.toFloat() / srcW)
    val cy = e.y + RemoteCursor.y * (e.h.toFloat() / srcH)
    val r = CURSOR_RING_PX / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = RouteCasing.copy(alpha = CURSOR_FILL_ALPHA).toArgb()
    canvas.drawCircle(cx, cy, r, paint)
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = CURSOR_STROKE_PX
    paint.color = CartWhite.toArgb()
    canvas.drawCircle(cx, cy, r, paint)
}

private fun MirrorService.dumpAndroidAutoFrame(frame: Bitmap) {
    if (!BuildConfig.DEBUG || SystemClock.elapsedRealtime() - lastDump <= 30_000L) return
    val out = getExternalFilesDir(null)?.resolve("tft_service.png") ?: return
    if (!dumpPending.compareAndSet(false, true)) return
    lastDump = SystemClock.elapsedRealtime()
    val copy = try {
        checkNotNull(frame.copy(Bitmap.Config.ARGB_8888, false))
    } catch (e: Exception) {
        dumpPending.set(false)
        KoveLog.add("TFT", "la copia del frame de segunda pantalla fallo: ${e.message}")
        return
    }
    Thread({
        try {
            FileOutputStream(out).use { check(copy.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            KoveLog.add("pintado", "frame de segunda pantalla volcado en ${out.absolutePath}")
        } catch (e: Exception) {
            KoveLog.add("TFT", "el volcado de segunda pantalla fallo: ${e.message}")
        } finally {
            copy.recycle()
            dumpPending.set(false)
        }
    }, "tft-auto-png").start()
}
