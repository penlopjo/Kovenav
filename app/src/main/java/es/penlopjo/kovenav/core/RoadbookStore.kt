package es.penlopjo.kovenav.core

import android.content.Context
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * T4.2 lote 2b: el store del roadbook, la única puerta a la tira.
 *
 * Persiste el texto del GPX byte a byte en `filesDir` (el parser puede evolucionar sin
 * perder el fichero del rider) y publica el [OpenRally.Book] parseado en un único Flow:
 * el panel del móvil y la tira de la TFT pintan la misma mesa (norma dura 3). Las
 * puertas dicen su línea de log en el área `roadbook` (norma dura 5).
 */
object RoadbookStore {
    private const val FILE = "kovenav-roadbook.gpx"

    private val _book = MutableStateFlow<OpenRally.Book?>(null)
    val book: StateFlow<OpenRally.Book?> = _book

    /** Fila que el GPS ha dejado detrás (reglas en [RoadbookStrip]): la pintan el panel del
     *  móvil y la tira de la TFT (norma dura 3: una mesa, dos superficies). */
    private val _gpsIndex = MutableStateFlow(0)
    val gpsIndex: StateFlow<Int> = _gpsIndex

    /** Corrección manual del rider sobre la fila del GPS, en filas; [RoadbookStrip.effectiveIndex]
     *  las suma y las recorta. */
    private val _manualOffset = MutableStateFlow(0)
    val manualOffset: StateFlow<Int> = _manualOffset

    /** Fila del GPS en el momento en que empezó la corrección manual: cuando el GPS alcanza
     *  `manualBase + manualOffset` la corrección se borra sola (el rider volvió a la verdad). */
    private var manualBase = 0

    /** Publica la mesa y reinicia el avance: cargar o vaciar la tira vuelve la fila a cero. */
    fun publish(book: OpenRally.Book?) {
        _book.value = book
        _gpsIndex.value = 0
        _manualOffset.value = 0
        manualBase = 0
    }

    /** Un punto del GPS (el punto azul del SDK, vía [RoadbookWatcher]): avanza la fila del GPS
     *  mientras la siguiente tenga coordenadas y quede dentro del radio de llegada, y borra la
     *  corrección manual cuando el GPS alcanza la fila que el rider eligió. */
    fun feedPosition(lat: Double, lon: Double) {
        val book = _book.value ?: return
        var i = _gpsIndex.value
        while (true) {
            val n = RoadbookStrip.advanceByGps(book.rows, i, lat, lon)
            if (n == i) break
            i = n
        }
        if (i == _gpsIndex.value) return
        _gpsIndex.value = i
        if (_manualOffset.value != 0 &&
            RoadbookStrip.resetOffsetWhenReached(i, manualBase, _manualOffset.value) == 0
        ) {
            _manualOffset.value = 0
            manualBase = i
        }
    }

    /** El `▲`/`▼` de la tira: desplaza la fila leída respecto a la del GPS. La primera fila del
     *  desplazamiento fija la base contra la que el GPS borrará la corrección. */
    fun shiftManual(delta: Int) {
        val book = _book.value ?: return
        if (_manualOffset.value == 0) manualBase = _gpsIndex.value
        val span = (book.rows.size - 1).coerceAtLeast(0)
        _manualOffset.value = (_manualOffset.value + delta).coerceIn(-span, span)
    }

    /** Recupera el roadbook guardado al arrancar; un fichero que ya no parsea se ignora. */
    fun init(context: Context) {
        val text = runCatching { File(context.filesDir, FILE).readText() }.getOrNull() ?: return
        publish(runCatching { OpenRally.parse(text) }.getOrNull())
    }

    /** Parsea el texto; si es un roadbook lo persiste y lo publica. null si no lo es: la
     *  puerta dice la línea y no se toca lo que había. */
    fun load(context: Context, text: String): OpenRally.Book? {
        val book = runCatching { OpenRally.parse(text) }.getOrNull() ?: return null
        runCatching { File(context.filesDir, FILE).writeText(text) }
        publish(book)
        // La línea de log la dice la puerta (con el nombre del fichero), no el store: un solo
        // cambio de estado, una sola línea (norma dura 5).
        return book
    }

    /** Vacía la tira: borra el fichero y la mesa; la puerta lo confirma antes de llegar aquí. */
    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE).delete() }
        publish(null)
        KoveLog.add("roadbook", "la tira se vacía")
    }
}