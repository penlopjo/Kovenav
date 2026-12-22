package es.penlopjo.kovenav.core

import es.penlopjo.kovenav.ui.Prediction
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Todo T1.2: **biblioteca de rutas y favoritos**. Hoy [RouteStore] guarda **una** carta; la
 * biblioteca guarda **varias rutas con nombre** (el rider guarda «Casa», «Trabajo», la vuelta de
 * siempre) y los **lugares favoritos** (la gasolinera del camino, el bar de la etapa) para
 * añadirlos a la carta sin buscarlos.
 *
 * Todo lo de este fichero es **puro** (sin Android) para que la prueba JVM camine la ida y vuelta,
 * los nombres duplicados y el fichero corrupto (`RouteLibraryTest`). La persistencia (filesDir,
 * escritura atómica, el log del fichero corrupto) vive en [RouteLibraryStore], y **toda escritura
 * de la carta pasa por `RouteOps`** (hard rule 6): la biblioteca no escribe la carta, solo la
 * lee y la entrega; `Cargar` la sustituye con `RouteOps.replaceRoute` y el `★`/el favorito se
 * añade con la puerta de siempre.
 *
 * Las reglas de nombre: **un nombre identifica la entrada** — guardar una ruta con un nombre ya
 * usado **sustituye** sus paradas y su fecha (la id se queda, así que lo que apuntaba a ella
 * sigue apuntando); renombrar a un nombre ya usado **no hace nada** (mejor dos rutas con nombres
 * claros que una fusionada por sorpresa). Lo mismo con los favoritos, que clavean por nombre.
 */

/** Una parada guardada: la clave de Places **y** sus coordenadas instantáneas, porque la
 *  biblioteca se carga sin red y la carta necesita las coordenadas para el mapa y el GPX. */
data class LibraryStop(
    val placeId: String,
    val primary: String,
    val secondary: String,
    val lat: Double? = null,
    val lng: Double? = null,
)

/** Una ruta guardada con nombre. [savedAt] es epoch millis (la fecha que lee el rider). */
data class LibraryEntry(val id: String, val name: String, val savedAt: Long, val stops: List<LibraryStop>)

/** Un lugar favorito: el nombre que el rider le puso, su clave y lo que supiera de coordenadas. */
data class Favorite(val name: String, val placeId: String, val lat: Double? = null, val lng: Double? = null)

/** La biblioteca entera: las rutas guardadas y los favoritos, en el orden en que el rider los
 *  dejó (la lista se pinta tal cual, sin reordenar). */
data class LibraryData(
    val entries: List<LibraryEntry> = emptyList(),
    val favorites: List<Favorite> = emptyList(),
)

object RouteLibrary {

    /** La parada de la carta como parada guardada, con sus coordenadas instantáneas (las que
     *  [RouteStore.coords] supiera en el momento de guardar). */
    fun stopOf(p: Prediction, lat: Double?, lng: Double?): LibraryStop =
        LibraryStop(p.placeId, p.primary, p.secondary, lat, lng)

    /** La parada guardada vuelve a la carta con **su** clave original: si traía coordenadas, la
     *  puerta que la cargue (`RouteOps.replaceRoute`) las registra; si no, `FetchPlace` las
     *  trae después, igual que un resultado de búsqueda. */
    fun predictionOf(stop: LibraryStop): Prediction =
        Prediction(placeId = stop.placeId, primary = stop.primary, secondary = stop.secondary)

    // ------------------------------------------------------------------ codificar / decodificar

    /** El JSON de la biblioteca. Escrito **siempre** completo (entradas y favoritos), así el
     *  fichero en disco se puede leer de un vistazo en el depurador del teléfono. */
    fun encode(data: LibraryData): String {
        val entries = JSONArray()
        data.entries.forEach { e ->
            val stops = JSONArray()
            e.stops.forEach { s ->
                stops.put(
                    JSONObject()
                        .put("placeId", s.placeId)
                        .put("primary", s.primary)
                        .put("secondary", s.secondary)
                        .putOpt("lat", s.lat)
                        .putOpt("lng", s.lng),
                )
            }
            entries.put(
                JSONObject()
                    .put("id", e.id)
                    .put("name", e.name)
                    .put("savedAt", e.savedAt)
                    .put("stops", stops),
            )
        }
        val favorites = JSONArray()
        data.favorites.forEach { f ->
            favorites.put(
                JSONObject()
                    .put("name", f.name)
                    .put("placeId", f.placeId)
                    .putOpt("lat", f.lat)
                    .putOpt("lng", f.lng),
            )
        }
        return JSONObject().put("entries", entries).put("favorites", favorites).toString()
    }

    /** Lee la biblioteca. **Un fichero corrupto es una biblioteca vacía**, no un crash: el log
     *  lo dice en [RouteLibraryStore] (la capa que llama), y el fichero **no se borra** — el
     *  rider puede recuperarlo con un ordenador. Lo que falte en una entrada se lee como vacío
     *  (paradas sin coordenadas, favoritos sin coordenadas): leer es generoso, escribir estricto. */
    fun decode(text: String): LibraryData {
        if (text.isBlank()) return LibraryData()
        return try {
            val root = JSONObject(text)
            val entriesArr = root.optJSONArray("entries") ?: JSONArray()
            val entries = (0 until entriesArr.length()).mapNotNull { i ->
                val o = entriesArr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id")
                val name = o.optString("name")
                if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
                val stopsArr = o.optJSONArray("stops") ?: JSONArray()
                val stops = (0 until stopsArr.length()).mapNotNull { j ->
                    val s = stopsArr.optJSONObject(j) ?: return@mapNotNull null
                    val placeId = s.optString("placeId")
                    if (placeId.isEmpty()) return@mapNotNull null
                    LibraryStop(
                        placeId = placeId,
                        primary = s.optString("primary"),
                        secondary = s.optString("secondary"),
                        lat = if (s.has("lat")) s.optDouble("lat") else null,
                        lng = if (s.has("lng")) s.optDouble("lng") else null,
                    )
                }
                LibraryEntry(id = id, name = name, savedAt = o.optLong("savedAt"), stops = stops)
            }
            val favArr = root.optJSONArray("favorites") ?: JSONArray()
            val favorites = (0 until favArr.length()).mapNotNull { i ->
                val o = favArr.optJSONObject(i) ?: return@mapNotNull null
                val name = o.optString("name")
                val placeId = o.optString("placeId")
                if (name.isEmpty() || placeId.isEmpty()) return@mapNotNull null
                Favorite(
                    name = name,
                    placeId = placeId,
                    lat = if (o.has("lat")) o.optDouble("lat") else null,
                    lng = if (o.has("lng")) o.optDouble("lng") else null,
                )
            }
            LibraryData(entries, favorites)
        } catch (_: Exception) {
            LibraryData()
        }
    }

    // ------------------------------------------------------------------ las reglas de nombre

    /** Clave de un nombre: sin espacios de los bordes y sin mayúsculas, para que «Casa»,
     *  «casa » y «CASA» sean la misma entrada (el rider teclea con guantes). */
    fun nameKey(name: String): String = name.trim().lowercase(Locale.ROOT)

    /** Guarda [stops] con el nombre [name]: si el nombre ya existe, **sustituye** sus paradas y
     *  su fecha y la entrada **se queda su id y su nombre originales** (lo que apuntaba a ella
     *  sigue apuntando, y el nombre se cambia con [renameEntry], no con una segunda guardadura);
     *  si no, se añade al final con la [id] nueva que traiga la capa que llama. */
    fun upsertEntry(data: LibraryData, name: String, stops: List<LibraryStop>, now: Long, id: String): LibraryData {
        val clean = name.trim()
        if (clean.isEmpty() || stops.isEmpty()) return data
        val key = nameKey(clean)
        val existing = data.entries.firstOrNull { nameKey(it.name) == key }
        return if (existing != null) {
            val next = data.entries.map {
                if (it.id == existing.id) it.copy(stops = stops, savedAt = now) else it
            }
            data.copy(entries = next)
        } else {
            data.copy(entries = data.entries + LibraryEntry(id = id, name = clean, savedAt = now, stops = stops))
        }
    }

    /** Borra la entrada [id]. Si no existe, la biblioteca vuelve igual (borrar dos veces no
     *  borra otra cosa). */
    fun removeEntry(data: LibraryData, id: String): LibraryData =
        data.copy(entries = data.entries.filterNot { it.id == id })

    /** Renombra la entrada [id] a [newName]. **Un nombre ya usado no hace nada** (devuelve la
     *  biblioteca igual): la id sigue en su sitio y el rider ve por qué no cambió. */
    fun renameEntry(data: LibraryData, id: String, newName: String): LibraryData {
        val clean = newName.trim()
        if (clean.isEmpty()) return data
        val target = data.entries.firstOrNull { it.id == id } ?: return data
        val key = nameKey(clean)
        if (data.entries.any { it.id != id && nameKey(it.name) == key }) return data
        return data.copy(entries = data.entries.map { if (it.id == id) it.copy(name = clean) else it })
    }

    /** Guarda el favorito [fav]: el mismo nombre **sustituye** al anterior (el rider cambia la
     *  clave de un sitio y no quiere dos favoritos con el mismo nombre). */
    fun upsertFavorite(data: LibraryData, fav: Favorite): LibraryData {
        val clean = fav.name.trim()
        if (clean.isEmpty()) return data
        val key = nameKey(clean)
        val existing = data.favorites.firstOrNull { nameKey(it.name) == key }
        val next = Favorite(clean, fav.placeId, fav.lat, fav.lng)
        return if (existing != null) {
            data.copy(favorites = data.favorites.map { if (nameKey(it.name) == key) next else it })
        } else {
            data.copy(favorites = data.favorites + next)
        }
    }

    /** Borra el favorito por nombre (la `✕` de la fila de favoritos). */
    fun removeFavorite(data: LibraryData, name: String): LibraryData {
        val key = nameKey(name)
        return data.copy(favorites = data.favorites.filterNot { nameKey(it.name) == key })
    }

    /** ¿Este resultado ya es favorito? El `★` de la fila se pinta apagado si lo es: el rider
     *  no guarda dos veces la misma gasolinera con dos nombres. Compara por **clave** (el mismo
     *  sitio buscado con dos palabras lleva la misma place id). */
    fun isFavorite(data: LibraryData, placeId: String): Boolean =
        data.favorites.any { it.placeId == placeId }

    fun entryOf(data: LibraryData, id: String): LibraryEntry? = data.entries.firstOrNull { it.id == id }
}