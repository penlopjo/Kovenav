package es.penlopjo.kovenav

import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.lifecycleScope
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RoadbookStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Puertas del **roadbook OpenRally** (Todo T4.2, lote 2b), divorciadas de `MainActivity.kt` por
 * la norma dura 9, igual que [MainActivityTrackDoors] y [MainActivityLibraryDoors]. Cada puerta
 * escribe su línea de log en el área `roadbook` (norma dura 5); la lectura y el parseo van en
 * [Dispatchers.Default] porque un roadbook con tulips en base64 pesa y no puede congelar la
 * pantalla del rider.
 */

/** `Cargar roadbook`: lee el fichero elegido y lo carga como tira. Un fichero que no se lee o
 *  que no lleva filas `openrally:distance` dice su línea y **no toca la tira que había**: el
 *  roadbook anterior sigue mandando hasta que uno nuevo cargue. */
internal fun MainActivity.importRoadbookUriDoor(uri: Uri) {
    val context = this
    lifecycleScope.launch {
        val read = withContext(Dispatchers.Default) {
            runCatching {
                val display = contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0 && c.moveToFirst()) c.getString(i) else null
                }
                val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                display to text
            }.getOrNull()
        }
        if (read == null || read.second.isBlank()) {
            KoveLog.add("roadbook", "no se pudo leer el fichero elegido: la tira no se toca")
            return@launch
        }
        val name = read.first?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "roadbook"
        val book = RoadbookStore.load(context, read.second)
        if (book == null) {
            KoveLog.add("roadbook", "'$name' no es un roadbook OpenRally: la tira no se toca")
        } else {
            val units = if (book.units == "statute") "mi" else "km"
            KoveLog.add("roadbook", "'$name' cargado: ${book.rows.size} fila(s) · total ${book.total ?: 0.0} $units")
        }
    }
}

/** `Vaciar` (con confirmación en la sección): borra el fichero guardado y la mesa. */
internal fun MainActivity.clearRoadbookDoor() {
    RoadbookStore.clear(this)
}

/** Los `▲`/`▼` de la tira: desplazan la fila leída respecto a la del GPS (reglas en
 *  [RoadbookStrip], mesa en [RoadbookStore]). Dice su línea de log (norma dura 5): la corrección
 *  manual es un cambio de estado que el rider tiene que poder comprobar en campo. */
internal fun MainActivity.shiftRoadbookRowDoor(delta: Int) {
    RoadbookStore.shiftManual(delta)
    val off = RoadbookStore.manualOffset.value
    KoveLog.add("roadbook", "corrección manual: ${if (off >= 0) "+" else ""}$off fila(s) sobre el GPS")
}