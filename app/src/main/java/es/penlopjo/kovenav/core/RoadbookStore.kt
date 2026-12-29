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

    /** Recupera el roadbook guardado al arrancar; un fichero que ya no parsea se ignora. */
    fun init(context: Context) {
        val text = runCatching { File(context.filesDir, FILE).readText() }.getOrNull() ?: return
        _book.value = runCatching { OpenRally.parse(text) }.getOrNull()
    }

    /** Parsea el texto; si es un roadbook lo persiste y lo publica. null si no lo es: la
     *  puerta dice la línea y no se toca lo que había. */
    fun load(context: Context, text: String): OpenRally.Book? {
        val book = runCatching { OpenRally.parse(text) }.getOrNull() ?: return null
        runCatching { File(context.filesDir, FILE).writeText(text) }
        _book.value = book
        // La línea de log la dice la puerta (con el nombre del fichero), no el store: un solo
        // cambio de estado, una sola línea (norma dura 5).
        return book
    }

    /** Vacía la tira: borra el fichero y la mesa; la puerta lo confirma antes de llegar aquí. */
    fun clear(context: Context) {
        runCatching { File(context.filesDir, FILE).delete() }
        _book.value = null
        KoveLog.add("roadbook", "la tira se vacía")
    }
}