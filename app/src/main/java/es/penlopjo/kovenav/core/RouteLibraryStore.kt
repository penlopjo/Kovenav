package es.penlopjo.kovenav.core

import android.content.Context
import es.penlopjo.kovenav.ui.Prediction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Todo T1.2: la **persistencia** de la biblioteca (las reglas puras viven en [RouteLibrary]).
 * El JSON vive en `filesDir/kovenav-library.json` — privado del teléfono, como la carta de
 * [RouteStore] — y se escribe **de forma atómica**: primero el temporal, después el renombre,
 * así un proceso muerto a mitad de escritura deja la biblioteca de antes, no la mitad.
 *
 * **Un fichero corrupto es una biblioteca vacía y una línea de log**, nunca un crash y nunca un
 * borrón: el fichero **no se toca**, el rider puede recuperarlo con un ordenador (la misma
 * regla que [RouteStore.load] con la carta).
 *
 * Las puertas que tocan la **carta** delegan en [RouteOps] (hard rule 6): `loadIntoCard`
 * sustituye con `replaceRoute` y el favorito se añade con la puerta de siempre; aquí sólo se
 * guardan, se leen, se renombran y se borran entradas y favoritos, y cada una dice su línea
 * (hard rule 5: una puerta sin línea no se puede comprobar en campo).
 */
object RouteLibraryStore {

    private const val FILE = "kovenav-library.json"

    private val _data = MutableStateFlow(LibraryData())

    /** La biblioteca entera: la colecciona la pantalla (`PhoneUiLibrary`) y la lista de
     *  favoritos de `PhoneUiSearch`, las dos superficies leen el mismo Flow (hard rule 3). */
    val data: StateFlow<LibraryData> = _data

    /** Carga la biblioteca del disco al arrancar la app (como [RadarStore.init]). Un fichero
     *  que no se puede leer deja la biblioteca vacía **y lo dice el log**: el rider sabe que
     *  sus rutas no están, no que la app las olvidó en silencio. */
    fun init(context: Context) {
        val file = File(context.filesDir, FILE)
        if (!file.exists()) return
        val text = runCatching { file.readText() }.getOrNull()
        if (text == null) {
            KoveLog.add("biblioteca", "no se pudo leer $FILE: la biblioteca arranca vacía (el fichero no se toca)")
            return
        }
        val loaded = RouteLibrary.decode(text)
        _data.value = loaded
        KoveLog.add(
            "biblioteca",
            "biblioteca leída: ${loaded.entries.size} ruta(s), ${loaded.favorites.size} favorito(s)",
        )
    }

    // ------------------------------------------------------------------ rutas guardadas

    /** Guarda la carta actual con el nombre [name]. **Sin ruta no hay nada que guardar** (la
     *  puerta lo dice en el log y devuelve `false`); un nombre vacío tampoco. Las paradas se
     *  guardan con sus coordenadas instantáneas, así la ruta se carga sin red. */
    fun saveCurrent(context: Context, name: String): Boolean {
        val route = KoveRuntime.route.value
        val clean = name.trim()
        if (clean.isEmpty()) {
            KoveLog.add("biblioteca", "guardar: ponle un nombre a la ruta antes de guardarla")
            return false
        }
        if (route.isEmpty()) {
            KoveLog.add("biblioteca", "guardar: la carta está vacía, no hay ruta que guardar")
            return false
        }
        val coords = RouteStore.coords.value
        val stops = route.map { p -> RouteLibrary.stopOf(p, coords[p.placeId]?.first, coords[p.placeId]?.second) }
        val now = System.currentTimeMillis()
        val existed = _data.value.entries.any { RouteLibrary.nameKey(it.name) == RouteLibrary.nameKey(clean) }
        val next = RouteLibrary.upsertEntry(
            _data.value, clean, stops, now, id = UUID.randomUUID().toString(),
        )
        persist(context, next)
        KoveLog.add(
            "biblioteca",
            if (existed) "'$clean' sustituida: ${stops.size} parada(s) guardadas"
            else "'$clean' guardada: ${stops.size} parada(s)",
        )
        return true
    }

    /** Borra la entrada [id] de la biblioteca. La **carta no se toca**: borrar una entrada
     *  guardada no borra la ruta que el rider está mirando (para eso está `Vaciar`). */
    fun delete(context: Context, id: String) {
        val entry = _data.value.entries.firstOrNull { it.id == id } ?: return
        persist(context, RouteLibrary.removeEntry(_data.value, id))
        KoveLog.add("biblioteca", "'${entry.name}' borrada de la biblioteca")
    }

    /** Renombra la entrada [id]. Un nombre ya usado **no hace nada** y el log lo dice (la regla
     *  vive en [RouteLibrary.renameEntry]). */
    fun rename(context: Context, id: String, newName: String) {
        val before = _data.value
        val next = RouteLibrary.renameEntry(before, id, newName)
        if (next === before) {
            KoveLog.add("biblioteca", "renombrar: «${newName.trim()}» ya es nombre de otra ruta guardada")
            return
        }
        persist(context, next)
        val entry = next.entries.firstOrNull { it.id == id }
        KoveLog.add("biblioteca", "renombrada a '${entry?.name ?: newName.trim()}'")
    }

    /** La entrada [id] como paradas de carta, **registrando sus coordenadas** antes de que
     *  [RouteOps.replaceRoute] escriba: la biblioteca se carga sin red y la carta necesita las
     *  coordenadas para el mapa, el GPX y la guía. Devuelve `false` si la entrada no existe. */
    fun entryPredictions(context: Context, id: String): List<Prediction>? {
        val entry = _data.value.entries.firstOrNull { it.id == id } ?: return null
        entry.stops.forEach { s ->
            if (s.lat != null && s.lng != null) RouteStore.rememberCoord(s.placeId, s.lat, s.lng)
        }
        return entry.stops.map { RouteLibrary.predictionOf(it) }
    }

    /** La puerta de `Cargar`: registra las coordenadas de la entrada y **sustituye la carta**
     *  por sus paradas con `RouteOps.replaceRoute` (hard rule 6: la biblioteca no escribe la
     *  carta por su cuenta, y si hay una guía en marcha la sustitución se niega con su línea).
     *  El log de la carta (`la carta pasa a N parada(s)`) lo escribe `replaceRoute`; aquí sólo
     *  se dice qué entrada se cargó. */
    fun loadIntoCard(context: Context, id: String): Boolean {
        val entry = _data.value.entries.firstOrNull { it.id == id }
        if (entry == null) {
            KoveLog.add("biblioteca", "cargar: la entrada ya no existe (borrada desde otra pantalla?)")
            return false
        }
        val stops = entryPredictions(context, id) ?: return false
        val ok = RouteOps.replaceRoute(context, stops, "la biblioteca")
        if (ok) KoveLog.add("biblioteca", "'${entry.name}' cargada en la carta (${stops.size} parada(s))")
        return ok
    }

    /** Exporta la entrada [id] como GPX (el mismo escritor que la carta: [GpxKml.buildGpx]).
     *  Sólo entran las paradas con coordenadas guardadas; si no las hay, el log lo dice. */
    fun exportEntryGpx(context: Context, id: String): File? {
        val entry = _data.value.entries.firstOrNull { it.id == id } ?: return null
        val pts = entry.stops.mapNotNull { s ->
            s.lat?.let { lat -> s.lng?.let { lng -> GpxKml.Point(lat, lng, s.primary) } }
        }
        if (pts.isEmpty()) {
            KoveLog.add("biblioteca", "'${entry.name}' no tiene coordenadas guardadas: no hay GPX que exportar")
            return null
        }
        val dir = File(context.getExternalFilesDir(null), "routes")
        if (!dir.exists()) dir.mkdirs()
        val now = Date()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(now)
        val file = File(dir, "kovenav-${entry.name}-$stamp.gpx")
        return try {
            file.writeText(GpxKml.buildGpx(pts, now))
            KoveLog.add("biblioteca", "GPX de '${entry.name}' escrito: ${file.absolutePath} (${pts.size} puntos)")
            file
        } catch (e: Exception) {
            KoveLog.add("biblioteca", "escribir GPX de '${entry.name}' falló: ${e.message}")
            null
        }
    }

    // ------------------------------------------------------------------ favoritos

    /** El `★` de un resultado: si ya es favorito se quita, y si no se guarda con su nombre.
     *  Devuelve si quedó como favorito (la fila pinta el `★` encendido o apagado). */
    fun toggleFavorite(context: Context, p: Prediction): Boolean {
        val current = _data.value
        val known = current.favorites.firstOrNull { it.placeId == p.placeId }
        return if (known != null) {
            persist(context, RouteLibrary.removeFavorite(current, known.name))
            KoveLog.add("biblioteca", "'${known.name}' quitada de favoritos")
            false
        } else {
            val coords = RouteStore.coords.value[p.placeId]
            val next = RouteLibrary.upsertFavorite(
                current, Favorite(p.primary, p.placeId, coords?.first, coords?.second),
            )
            persist(context, next)
            KoveLog.add("biblioteca", "'${p.primary}' guardado en favoritos")
            true
        }
    }

    /** El favorito [name] como parada de carta, registrando sus coordenadas si las traía: la
     *  fila de favoritos lo entrega a la puerta de siempre (`onAddToRoute` → `appendWp`). */
    fun favoritePrediction(name: String): Prediction? {
        val fav = _data.value.favorites.firstOrNull { RouteLibrary.nameKey(it.name) == RouteLibrary.nameKey(name) }
            ?: return null
        if (fav.lat != null && fav.lng != null) RouteStore.rememberCoord(fav.placeId, fav.lat, fav.lng)
        return Prediction(fav.placeId, fav.name, "")
    }

    /** Quita el favorito por nombre (la `✕` de la fila de favoritos). */
    fun removeFavorite(context: Context, name: String) {
        val current = _data.value
        if (current.favorites.none { RouteLibrary.nameKey(it.name) == RouteLibrary.nameKey(name) }) return
        persist(context, RouteLibrary.removeFavorite(current, name))
        KoveLog.add("biblioteca", "favorito '$name' quitado")
    }

    // ------------------------------------------------------------------ escritura atómica

    /** Escribe el temporal y renombra: un proceso muerto a mitad deja la biblioteca de antes.
     *  Si el renombre fallara (sistemas de ficheros raros), la escritura directa de reserva; si
     *  todo falla, el log lo dice y el estado en memoria queda igual (el rider ve su biblioteca
     *  en esta sesión). */
    private fun persist(context: Context, data: LibraryData) {
        _data.value = data
        val dir = context.filesDir
        val file = File(dir, FILE)
        val tmp = File(dir, "$FILE.tmp")
        val text = RouteLibrary.encode(data)
        val ok = runCatching {
            tmp.writeText(text)
            if (tmp.renameTo(file)) true else file.writeText(text).let { tmp.delete(); true }
        }.onFailure { e ->
            KoveLog.add("biblioteca", "no se pudo guardar la biblioteca: ${e.message}")
        }.isSuccess
        if (!ok) tmp.delete()
    }
}