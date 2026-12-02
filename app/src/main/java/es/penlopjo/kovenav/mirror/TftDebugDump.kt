package es.penlopjo.kovenav.mirror

import android.content.Context
import android.graphics.Bitmap
import android.os.PowerManager
import es.penlopjo.kovenav.core.KoveLog
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.atomic.AtomicBoolean

internal class TftDebugDump(private val context: Context) {
    private val pending = AtomicBoolean(false)
    private var lastFrame = -1L

    fun capture(bitmap: Bitmap, frames: Long) {
        if (frames % 300L != 0L || frames == lastFrame || !pending.compareAndSet(false, true)) return
        var snapshot: Bitmap? = null
        try {
            val directory = checkNotNull(context.getExternalFilesDir(null)) { "directorio externo no disponible" }
            val file = File(directory, "tft_paint_debug.png")
            val copy = checkNotNull(tftTrace("KoveNav TFT debug snapshot") {
                bitmap.copy(Bitmap.Config.ARGB_8888, false)
            }) { "no se pudo copiar el frame" }
            snapshot = copy
            val interactive = context.getSystemService(PowerManager::class.java).isInteractive
            Thread({
                try {
                    tftTrace("KoveNav TFT debug PNG") {
                        FileOutputStream(file).use { check(copy.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    }
                    KoveLog.add(
                        "TFT",
                        "frame pintado volcado (debug) en ${file.name} · frames=$frames · " +
                            "pantalla del móvil ${if (interactive) "ENCENDIDA" else "APAGADA"}",
                    )
                } catch (e: Exception) {
                    KoveLog.add("TFT", "el volcado del frame pintado falló: ${e.message}")
                } finally {
                    copy.recycle()
                    pending.set(false)
                }
            }, "tft-debug-png").start()
            lastFrame = frames
            snapshot = null
        } catch (e: Exception) {
            snapshot?.recycle()
            pending.set(false)
            KoveLog.add("TFT", "la copia del frame pintado falló: ${e.message}")
        }
    }
}
