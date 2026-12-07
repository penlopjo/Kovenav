package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveLog
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * El worker de cuadro del enlace autónomo (2026-12-07): el hilo lector del socket sólo paga
 * la copia en bloque de los planos ([androidAutoImageCopy]) y libera el buffer del decoder
 * en el acto; la conversión píxel a píxel (~45 ms en 720x1280) vivía en el hilo lector y
 * retrasaba la entrega de los frames siguientes y el ack de vídeo que pacea el servidor.
 *
 * El worker conserva **sólo el último** frame recibido: si hay una conversión en curso y
 * llega otro frame, el pendiente se sustituye. El latido del pintado (30 Hz) no puede
 * mostrarlos todos, y una cola sólo sumaría latencia, nunca la quitaría.
 */
internal class AutoFramePublisher(
    private val onBitmap: (bitmap: Bitmap, convertMillis: Long) -> Unit,
) {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "auto-frame").apply { isDaemon = true }
    }
    private val pending = AtomicReference<YuvFrameCopy?>(null)
    private val queued = AtomicBoolean(false)

    /** Stores the copy as the pending frame and schedules the worker if it is idle. */
    fun submit(copy: YuvFrameCopy) {
        pending.set(copy)
        if (queued.compareAndSet(false, true)) executor.execute { drainPending() }
    }

    /** Ends the worker: no more frames are published and any pending copy is dropped. */
    fun shutdown() {
        pending.set(null)
        executor.shutdownNow()
    }

    private fun drainPending() {
        while (true) {
            val copy = pending.getAndSet(null)
            if (copy == null) {
                // Cierre de la carrera de envíos: si alguien guardó un frame justo después de
                // leer null hay trabajo que hacer; si el CAS falla, la tarea encolada lo recoge.
                if (!queued.compareAndSet(true, false)) continue
                if (pending.get() != null) continue
                return
            }
            val start = SystemClock.elapsedRealtime()
            val bitmap = try {
                yuvToBitmap(copy)
            } catch (e: Exception) {
                // Un frame malo no puede matar al worker en silencio: la sesión seguiría
                // decodificando sin imágenes y el watchdog la caería a los 15 s.
                KoveLog.add("android-auto", "frame no convertido: ${e.javaClass.simpleName}: ${e.message}")
                continue
            }
            onBitmap(bitmap, SystemClock.elapsedRealtime() - start)
        }
    }
}