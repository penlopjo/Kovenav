package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap

/** Un frame decodificado listo para pintar: el bitmap y su número de publicación. */
internal data class AutoVideoFrame(val bitmap: Bitmap, val number: Long)

/**
 * Lo que el latido del pintado consume de cualquier origen de vídeo Android Auto: el estado
 * (`off`/`dialing`/`connected`/`decoding`/`failed`/`lost`), el último frame y la puerta de
 * arranque/parada. Dos orígenes viven bajo esta interfaz: la segunda pantalla de Open Headunit
 * ([AndroidAutoLink], puerto 5000) y la sesión autónoma ([AndroidAutoStandaloneLink], puerto
 * 5277). El pintado no sabe cuál hay; la puerta ([MirrorAndroidAuto.androidAutoGate]) elige.
 */
internal interface AutoVideoSource {
    val state: String
    val lastError: String
    val latestFrame: AutoVideoFrame?
    fun start()
    fun stop()
}