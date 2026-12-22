package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RouteLibraryStore
import es.penlopjo.kovenav.ui.Prediction

/**
 * Puertas de la **biblioteca de rutas y favoritos** (Todo T1.2), divorciadas de `MainActivity.kt`
 * por la norma dura 9, igual que [MainActivityRouteDoors]. Cada puerta es una línea sobre
 * [RouteLibraryStore] (las reglas viven allí, en core): la biblioteca no escribe la carta por su
 * cuenta — `Cargar` pasa por `RouteOps.replaceRoute` (hard rule 6) — y cada una dice su línea de
 * log (hard rule 5), en las palabras que lee el rider.
 */

/** `Guardar la actual`: la carta con el nombre escrito. Sin ruta o sin nombre, el store lo dice
 *  en el log y no guarda. Devuelve si guardó de verdad (la pantalla limpia el campo solo si
 *  guardó: un nombre que no se guardó no se borra de la pantalla del rider). */
internal fun MainActivity.saveRouteDoor(name: String): Boolean {
    return RouteLibraryStore.saveCurrent(this, name)
}

/** `Cargar` en una fila de la biblioteca: sustituye la carta por la entrada (las coordenadas se
 *  registran antes, para que la carta funcione sin red). */
internal fun MainActivity.loadRouteDoor(id: String) {
    RouteLibraryStore.loadIntoCard(this, id)
}

/** `✕` (con confirmación) en una fila: borra la entrada de la biblioteca. La carta no se toca. */
internal fun MainActivity.deleteRouteDoor(id: String) {
    RouteLibraryStore.delete(this, id)
}

/** `Renombrar` en una fila: el nombre nuevo. Un nombre ya usado no hace nada y el log lo dice. */
internal fun MainActivity.renameRouteDoor(id: String, newName: String) {
    RouteLibraryStore.rename(this, id, newName)
}

/** `GPX` en una fila: exporta la entrada y abre la hoja para compartirla, la misma puerta que
 *  la exportación de la carta ([MainActivity.exportGpxDoor]). */
internal fun MainActivity.exportEntryGpxDoor(id: String) {
    val file = RouteLibraryStore.exportEntryGpx(this, id)
    if (file != null) KoveLog.shareFile(this, file, "application/gpx+xml", "ruta KoveNav")
}

/** El `★` de la fila de un resultado: lo guarda o lo quita de favoritos. El estado que ve la
 *  fila lo da [RouteLibraryStore.data] (hard rule 3), no el valor de retorno. */
internal fun MainActivity.toggleFavoriteDoor(p: Prediction) {
    RouteLibraryStore.toggleFavorite(this, p)
}

/** Pulsar el nombre de un favorito: lo añade a la carta por la puerta de siempre
 *  ([MainActivity.addToRouteDoor] → `RouteOps.appendWp`, hard rule 6), con sus coordenadas
 *  registradas antes para que funcione sin red. */
internal fun MainActivity.useFavoriteDoor(name: String) {
    val p = RouteLibraryStore.favoritePrediction(name) ?: return
    addToRouteDoor(p)
}

/** La `✕` de la fila de un favorito: lo quita de la biblioteca. */
internal fun MainActivity.removeFavoriteDoor(name: String) {
    RouteLibraryStore.removeFavorite(this, name)
}