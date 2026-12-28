package es.penlopjo.kovenav.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Todo Fase D, D5 — el gestor GPX multi-fichero: las **capas de carta** que conviven con la ruta
 * activa. [KoveState.routeEnvelope] es la carretera (la del SDK o la importada para guiar); una
 * **track** es una línea GPX que el rider quiere *ver* — la vuelta de siempre, la etapa de
 * mañana, la track de comparación — con su estilo y sus dos interruptores (visible, dirección).
 *
 * Todo lo de este fichero es **puro** (sin Android, con el `org.json` real de las pruebas) para
 * que `MapTracksTest` camine las reglas sin carta ni red. La persistencia (filesDir, escritura
 * atómica, el log del fichero corrupto) vive en [MapTrackStore] — la misma receta que
 * [RouteLibraryStore]; el **dibujo** (móvil y TFT con la misma mesa) vive en `ui/TrackStyles.kt`
 * y las dos superficies, que leen el **mismo** Flow (norma dura 3).
 *
 * Las reglas de nombre son las de la biblioteca ([RouteLibrary.nameKey]): **un nombre
 * identifica la track** — importar una track con un nombre ya usado **sustituye** sus puntos y
 * su estilo y la track **se queda su id** (lo que apuntaba a ella sigue apuntando).
 */

/** El color de una track: **token** de la mesa de `ui/theme/Color.kt`, nunca un literal (norma
 *  dura 1). La resolución token → `Color` vive en un único sitio (`ui/TrackStyles.kt`) y la leen
 *  el overlay del móvil y la pintura de la TFT, que no pueden derivar. */
enum class TrackColor {
    /** El amarillo de la carretera (`RouteYellow`): la track se lee como carretera. */
    ROAD,

    /** El cian de acento (`CartCyan`): la track destaca sobre la carta. */
    ACCENT,

    /** El rojo de peligro (`DangerRed`): la track es una alerta (un cierre, un peligro). */
    ALERT,

    /** La tinta (`CartWhite`/`InkDay` según el modo): la track en el color del texto. */
    INK,

    /** La tierra (`CartBrown`): la track en el color de la carta. */
    EARTH,
}

/** El grosor de una track: **token** de la mesa de `KoveStroke` (`KoveDesign.kt`), no un número
 *  local. `ROAD` es el grosor de la línea de ruta; `THIN` y `BOLD` escalan desde él. */
enum class TrackWidth {
    THIN,
    ROAD,
    BOLD,
}

/** La transparencia de una track, en pasos (la misma filosofía que la transparencia de las cartas:
 *  unos pasos contables, no una escala continua). [percent] es el porcentaje que lee el rider. */
enum class TrackAlpha(val percent: Int) {
    SOLID(100),
    SOFT(70),
    GHOST(40),
}

/** Las palabras que lee el rider para el color (norma dura 5): la línea de log del store y el chip
 *  de la fila leen esta misma mesa, así el token (`ROAD`) nunca llega a los ojos del rider. Un
 *  único sitio: la mesa no se deriva entre el log y la UI. */
fun colorWord(c: TrackColor): String = when (c) {
    TrackColor.ROAD -> "amarilla de carretera"
    TrackColor.ACCENT -> "cian de acento"
    TrackColor.ALERT -> "roja de alerta"
    TrackColor.INK -> "tinta clara"
    TrackColor.EARTH -> "tierra"
}

/** Las palabras que lee el rider para el grosor: el chip de la fila y la línea de log. */
fun widthWord(w: TrackWidth): String = when (w) {
    TrackWidth.THIN -> "fina"
    TrackWidth.ROAD -> "mediana"
    TrackWidth.BOLD -> "gruesa"
}

/** El estilo de una track: color, grosor y transparencia, todos token (norma dura 1). */
data class TrackStyle(
    val color: TrackColor = TrackColor.ROAD,
    val width: TrackWidth = TrackWidth.ROAD,
    val alpha: TrackAlpha = TrackAlpha.SOLID,
)

/** Una track pintada: los puntos de un fichero GPX con su estilo y sus interruptores. Los puntos
 *  son pares `(lat, lng)` — la forma que responden `RouteStore.pointsOf` y `OsmRoute.points`, no
 *  `LatLng` (el modelo es puro y el test lo camina sin Android). */
data class MapTrack(
    val id: String,
    val name: String,
    val points: List<Pair<Double, Double>>,
    val visible: Boolean = true,
    val inverted: Boolean = false,
    val style: TrackStyle = TrackStyle(),
)

object MapTracks {

    /** Las tracks que el rider ve: las visibles, en el orden en que las dejó (la lista se pinta
     *  tal cual, sin reordenar — la misma regla que la biblioteca). */
    fun visible(tracks: List<MapTrack>): List<MapTrack> = tracks.filter { it.visible }

    /** Los puntos **dibujados** de una track: los suyos, invertidos si el rider la invirtió.
     *  Invertir da la vuelta a la línea (el final pasa a ser el principio); en un lazo cerrado el
     *  dibujo no cambia, pero la dirección de recorrido sí (el turn-by-turn desde track, futuro,
     *  la leerá así). */
    fun drawnPoints(track: MapTrack): List<Pair<Double, Double>> =
        if (track.inverted) track.points.asReversed() else track.points

    /** El envolvente de las tracks visibles (para encuadrar la carta): `null` si no hay ninguna
     *  visible o ninguna con puntos. El orden de los puntos no importa (mínimos y máximos), así
     *  que una track invertida da el mismo envolvente. */
    data class Bounds(val minLat: Double, val minLng: Double, val maxLat: Double, val maxLng: Double)

    fun bounds(tracks: List<MapTrack>): Bounds? {
        var minLat = Double.MAX_VALUE
        var minLng = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var maxLng = -Double.MAX_VALUE
        var any = false
        for (t in visible(tracks)) {
            for ((lat, lng) in t.points) {
                any = true
                if (lat < minLat) minLat = lat
                if (lat > maxLat) maxLat = lat
                if (lng < minLng) minLng = lng
                if (lng > maxLng) maxLng = lng
            }
        }
        if (!any) return null
        return Bounds(minLat, minLng, maxLat, maxLng)
    }

    // ------------------------------------------------------------------ los interruptores y el estilo

    /** La track con la visibilidad [visible] (el interruptor 👁 de la fila). */
    fun withVisible(track: MapTrack, visible: Boolean): MapTrack = track.copy(visible = visible)

    /** La track con la dirección al revés (el interruptor ⇅ de la fila). */
    fun withInverted(track: MapTrack, inverted: Boolean): MapTrack = track.copy(inverted = inverted)

    /** La track con el estilo [style] (el selector de estilo de la fila). */
    fun withStyle(track: MapTrack, style: TrackStyle): MapTrack = track.copy(style = style)

    /** El siguiente color del ciclo (ROAD → ACCENT → ALERT → INK → EARTH → ROAD): tocar el chip
     *  de color recorre la mesa, no abre un picker. */
    fun cycleColor(track: MapTrack): MapTrack {
        val all = TrackColor.entries
        val next = all[(track.style.color.ordinal + 1) % all.size]
        return withStyle(track, track.style.copy(color = next))
    }

    /** El siguiente grosor del ciclo (THIN → ROAD → BOLD → THIN). */
    fun cycleWidth(track: MapTrack): MapTrack {
        val all = TrackWidth.entries
        val next = all[(track.style.width.ordinal + 1) % all.size]
        return withStyle(track, track.style.copy(width = next))
    }

    /** La siguiente transparencia del ciclo (SOLID → SOFT → GHOST → SOLID). */
    fun cycleAlpha(track: MapTrack): MapTrack {
        val all = TrackAlpha.entries
        val next = all[(track.style.alpha.ordinal + 1) % all.size]
        return withStyle(track, track.style.copy(alpha = next))
    }

    // ------------------------------------------------------------------ la lista

    /** Añade [track] a la lista: si el nombre ya existe (comparado con [RouteLibrary.nameKey],
     *  la misma mesa que la biblioteca), **sustituye** sus puntos y su estilo y la track **se
     *  queda su id y su nombre originales** — lo que apuntaba a ella sigue apuntando, y el nombre
     *  se cambia renombrando, no con una segunda importación. Si no, se añade al final. */
    fun add(tracks: List<MapTrack>, track: MapTrack): List<MapTrack> {
        val key = RouteLibrary.nameKey(track.name)
        val i = tracks.indexOfFirst { RouteLibrary.nameKey(it.name) == key }
        if (i < 0) return tracks + track
        return tracks.toMutableList().also { it[i] = track.copy(id = tracks[i].id, name = tracks[i].name) }
    }

    /** Quita la track de [id]; si no está, la lista vuelve igual (quitar dos veces no dice nada). */
    fun remove(tracks: List<MapTrack>, id: String): List<MapTrack> = tracks.filterNot { it.id == id }

    // ------------------------------------------------------------------ codificar / decodificar

    /** El JSON de las tracks. Escrito **siempre** completo (todas las tracks, con su estilo y sus
     *  interruptores), así el fichero en disco se puede leer de un vistazo en el depurador del
     *  teléfono. Los puntos son pares `[lat, lng]` (el orden de la línea es el de recorrido). */
    fun encode(tracks: List<MapTrack>): String {
        val arr = JSONArray()
        tracks.forEach { t ->
            val pts = JSONArray()
            t.points.forEach { (lat, lng) -> pts.put(JSONArray().put(lat).put(lng)) }
            arr.put(
                JSONObject()
                    .put("id", t.id)
                    .put("name", t.name)
                    .put("visible", t.visible)
                    .put("inverted", t.inverted)
                    .put(
                        "style",
                        JSONObject()
                            .put("color", t.style.color.name)
                            .put("width", t.style.width.name)
                            .put("alpha", t.style.alpha.percent),
                    )
                    .put("points", pts),
            )
        }
        return JSONObject().put("tracks", arr).toString()
    }

    /** Lee las tracks. **Un fichero corrupto es una lista vacía**, no un crash: el log lo dice en
     *  [MapTrackStore] (la capa que llama) y el fichero **no se borra** — la misma regla que
     *  [RouteLibrary.decode]. Lo que falte se lee como vacío o como defecto (track sin estilo →
     *  estilo por defecto; token desconocido → defecto): leer es generoso, escribir estricto. */
    fun decode(text: String): List<MapTrack> {
        if (text.isBlank()) return emptyList()
        return try {
            val root = JSONObject(text)
            val arr = root.optJSONArray("tracks") ?: JSONArray()
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id")
                val name = o.optString("name")
                if (id.isEmpty() || name.isEmpty()) return@mapNotNull null
                val styleObj = o.optJSONObject("style")
                val ptsArr = o.optJSONArray("points") ?: JSONArray()
                val points = (0 until ptsArr.length()).mapNotNull { j ->
                    val pair = ptsArr.optJSONArray(j) ?: return@mapNotNull null
                    if (pair.length() < 2) return@mapNotNull null
                    (pair.optDouble(0) to pair.optDouble(1))
                }
                MapTrack(
                    id = id,
                    name = name,
                    points = points,
                    visible = o.optBoolean("visible", true),
                    inverted = o.optBoolean("inverted", false),
                    style = TrackStyle(
                        color = styleObj?.optString("color")
                            ?.let { n -> TrackColor.entries.firstOrNull { it.name == n } } ?: TrackColor.ROAD,
                        width = styleObj?.optString("width")
                            ?.let { n -> TrackWidth.entries.firstOrNull { it.name == n } } ?: TrackWidth.ROAD,
                        alpha = styleObj?.optInt("alpha", 100)
                            ?.let { p -> TrackAlpha.entries.firstOrNull { it.percent == p } } ?: TrackAlpha.SOLID,
                    ),
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}