package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap

/** Un frame decodificado listo para pintar: el bitmap y su número de publicación. */
internal data class AutoVideoFrame(val bitmap: Bitmap, val number: Long)

/**
 * Banco de depuración (solo lo lee `debug/AutoPreviewActivity`, que vive en el source set de
 * debug): el enlace autónomo deja aquí el último frame decodificado **haya o no pintado a dónde**.
 * La TFT es la puerta normal de ese frame, pero en la mesa no hay TFT y el frame no tiene a dónde
 * ir; este tap es la puerta del teléfono. El enlace también queda referenciado para que la
 * activity muestre su estado (`dialing`/`connected`/`failed`) y su último error; la referencia se
 * sobrescribe en cada arranque y **no se limpia en la parada**, para que la activity siga
 * mostrando la pantalla donde se quedó al fallar.
 */
/** Prefix of the failure reason when the rider left Android Auto from its launcher ("Salir"). */
internal const val AUTO_RIDER_EXIT = "Android Auto cerrado desde su lanzador"

internal object AutoPreviewTap {
    @Volatile var link: AutoVideoSource? = null
    @Volatile var frame: AutoVideoFrame? = null
}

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

    /**
     * Puerta táctil de experimento (diagnóstico del mando, 2026-12-07): un toque en
     * coordenadas del frame decodificado. Las DPAD llegan al servidor y el contenido no
     * las navega, así que el camino táctil del mismo `InputReport` es el siguiente
     * candidato. Solo lo sostiene [AndroidAutoStandaloneLink]; los demás orígenes
     * devuelven false y quien llama escribe el miss.
     */
    fun touch(x: Int, y: Int): Boolean = false

    /**
     * Puerta de tecla de experimento (diagnóstico del mando, 2026-12-07): una tecla con
     * `disp_channel_id` variable (campo 2 del informe). La tecla del mando real viaja con 0 y
     * gearhead la inyecta en el display 0; esta puerta prueba si otro canal la enruta al
     * display virtual del contenido. Solo lo sostiene [AndroidAutoStandaloneLink].
     */
    fun key(keycode: Int, dispChannelId: Int): Boolean = false
}