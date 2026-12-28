package es.penlopjo.kovenav

import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.lifecycleScope
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.MapTrackStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Puertas de las **tracks del mapa** (Todo Fase D, D5), divorciadas de `MainActivity.kt` por la
 * norma dura 9, igual que [MainActivityLibraryDoors]. Cada puerta es una línea sobre
 * [MapTrackStore] (las reglas viven allí, en core); las tracks **no escriben la carta** (norma
 * dura 6) y cada una dice su línea de log (norma dura 5), en el área `tracks`.
 */

/** `Importar GPX`: lee el fichero elegido en el selector del teléfono y lo importa como track.
 *  La lectura y el parseo van en [Dispatchers.Default] (un GPX grande no puede congelar la
 *  pantalla del rider); un fichero que no se lee dice su línea y no importa nada. El nombre de la
 *  track es el del fichero sin extensión (`casa.gpx` → `casa`); sin nombre legible, `track`. */
internal fun MainActivity.importTrackUriDoor(uri: Uri) {
    // El receptor se captura: dentro de los lambdas anidados (`launch` + `withContext`) el label
    // explícito se pierde y una captura es más clara que un `this@MainActivity`.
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
            KoveLog.add("tracks", "no se pudo leer el fichero elegido: la track no se importa")
        } else {
            val name = read.first?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "track"
            MapTrackStore.importText(context, name, read.second)
        }
    }
}

/** El `👁` de la fila de una track: la esconde o la vuelve a pintar en el mapa. */
internal fun MainActivity.toggleTrackVisibleDoor(id: String, visible: Boolean) {
    MapTrackStore.setVisible(this, id, visible)
}

/** El `⇅` de la fila de una track: invierte el sentido en que se pinta. */
internal fun MainActivity.toggleTrackInvertedDoor(id: String, inverted: Boolean) {
    MapTrackStore.setInverted(this, id, inverted)
}

/** Los chips de estilo de la fila: tocarlos cicla la mesa (color, grosor o transparencia), sin
 *  picker — la misma decisión que el ciclo `🌙` del modo noche. */
internal fun MainActivity.cycleTrackStyleDoor(id: String, axis: MapTrackStore.StyleAxis) {
    MapTrackStore.cycleStyle(this, id, axis)
}

/** El `✕` (con confirmación) de la fila de una track: la quita del mapa. La carta no se toca. */
internal fun MainActivity.removeTrackDoor(id: String) {
    MapTrackStore.remove(this, id)
}