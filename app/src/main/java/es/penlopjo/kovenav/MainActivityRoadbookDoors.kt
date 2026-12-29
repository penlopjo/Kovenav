package es.penlopjo.kovenav

import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.lifecycleScope
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.PdfStripStore
import es.penlopjo.kovenav.core.RoadbookGen
import es.penlopjo.kovenav.core.RoadbookStore
import es.penlopjo.kovenav.core.RouteStore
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
        // Lote 5: un PDF de tira (Rodibook) no se parsea, se pinta: sus bytes van al store del
        // PdfRenderer del sistema y la hoja los pinta como imagen. El GPX OpenRally sigue su camino.
        val mime = contentResolver.getType(uri).orEmpty()
        if (mime == "application/pdf" || name.endsWith("pdf", ignoreCase = true)) {
            val bytes = withContext(Dispatchers.Default) {
                runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            }
            val strip = bytes?.let { PdfStripStore.load(context, it) }
            if (strip == null) {
                KoveLog.add("roadbook", "'$name' no abre como PDF: la tira no se toca")
            } else {
                // Una sola tira manda: cargar el PDF vacía la OpenRally que hubiera (y su línea lo
                // dice, norma dura 5), para que lo que se pinta sea siempre lo último cargado.
                RoadbookStore.clear(context)
                KoveLog.add(
                    "roadbook",
                    "'$name' cargado: tira en PDF de ${strip.widthPt.toInt()}x${strip.heightPt.toInt()} pt",
                )
            }
            return@launch
        }
        val book = RoadbookStore.load(context, read.second)
        if (book == null) {
            KoveLog.add("roadbook", "'$name' no es un roadbook OpenRally: la tira no se toca")
        } else {
            // Una sola tira manda: cargar el GPX vacía la tira en PDF que hubiera (su línea lo
            // dice), para que lo que se pinta sea siempre lo último cargado.
            PdfStripStore.clear(context)
            val units = if (book.units == "statute") "mi" else "km"
            KoveLog.add("roadbook", "'$name' cargado: ${book.rows.size} fila(s) · total ${book.total ?: 0.0} $units")
        }
    }
}

/** `Vaciar` (con confirmación en la sección): borra el fichero guardado y la mesa. */
internal fun MainActivity.clearRoadbookDoor() {
    RoadbookStore.clear(this)
    PdfStripStore.clear(this)
}

/** `Generar desde la ruta` (Todo T4.2, lote 3): el roadbook de rally sale de la geometría de la
 *  ruta activa ([RoadbookGen]: una fila por giro con su tulipán y su ángulo real, rotondas con
 *  cuerda corta, salida y meta). Se persiste por [RoadbookStore.load] —el texto GPX generado
 *  vuelve por el parser del lote 1, así la mesa y el fichero son la misma tira— y dice su línea
 *  de log (norma dura 5). Sin ruta cargada no hay desde dónde generar y lo dice. */
internal fun MainActivity.generateRoadbookFromRouteDoor() {
    val pts = KoveRuntime.route.value.mapNotNull { pt ->
        RouteStore.coords.value[pt.placeId]?.let { it.first to it.second }
    }
    if (pts.size < 2) {
        KoveLog.add("roadbook", "sin ruta cargada: no hay desde dónde generar la tira")
        return
    }
    val book = RoadbookGen.book(pts)
    if (RoadbookStore.load(this, RoadbookGen.gpxText(book)) == null) {
        KoveLog.add("roadbook", "el roadbook generado no volvió por el parser: la tira no se toca")
    } else {
        KoveLog.add("roadbook", "generado desde la ruta: ${book.rows.size} fila(s) · total ${book.total} km")
    }
}

/** Los `▲`/`▼` de la tira en PDF (Todo T4.2, lote 5): desplazan la ventana de la tira en puntos
 *  de página (geometría en [PdfStrip], mesa en [PdfStripStore]). Dice su línea de log con el
 *  offset nuevo (norma dura 5): el desplazamiento es un cambio de estado que el rider puede
 *  comprobar en campo. */
internal fun MainActivity.pdfShiftDoor(deltaPt: Int) {
    if (PdfStripStore.strip.value == null) return
    PdfStripStore.shift(deltaPt.toFloat())
    KoveLog.add("roadbook", "tira en PDF desplazada: ${PdfStripStore.offsetPt.value.toInt()} pt")
}

/** Los `▲`/`▼` de la tira: desplazan la fila leída respecto a la del GPS (reglas en
 *  [RoadbookStrip], mesa en [RoadbookStore]). Dice su línea de log (norma dura 5): la corrección
 *  manual es un cambio de estado que el rider tiene que poder comprobar en campo. */
internal fun MainActivity.shiftRoadbookRowDoor(delta: Int) {
    RoadbookStore.shiftManual(delta)
    val off = RoadbookStore.manualOffset.value
    KoveLog.add("roadbook", "corrección manual: ${if (off >= 0) "+" else ""}$off fila(s) sobre el GPS")
}