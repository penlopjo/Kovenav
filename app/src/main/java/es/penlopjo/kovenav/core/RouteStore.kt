package es.penlopjo.kovenav.core

import android.content.Context
import androidx.core.content.edit
import es.penlopjo.kovenav.ui.Prediction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The route (waypoints in order, last = final destination) is stored in the app's own
 * private preferences as JSON, so a rider can build the route in the morning and the
 * phone process being killed by MIUI does not lose it.
 *
 * A GPX track is written on request to the app's external folder
 * (`Android/data/es.penlopjo.kovenav/files/routes/`), so the route can be opened in
 * a touring app or kept as a record of the ride. Coordinates come from
 * [RouteStore.coords] (filled by a Places `FindPlace` per waypoint).
 */
object RouteStore {

    private const val PREFS = "kovenav_route"
    private const val KEY_WAYPOINTS = "waypoints"

    /**
     * Waypoint coordinates keyed by place id, filled by Places `FetchPlace`. It is a
     * Flow because the coordinates arrive one by one after the route is built: the map
     * overlay redraws when a new one lands.
     */
    private val _coords = MutableStateFlow<Map<String, Pair<Double, Double>>>(emptyMap())
    val coords: StateFlow<Map<String, Pair<Double, Double>>> = _coords

    /** Ordered waypoint coordinates, for the map overlay and the GPX track. */
    fun pointsOf(route: List<Prediction>): List<Pair<Double, Double>> =
        route.mapNotNull { _coords.value[it.placeId] }

    /**
     * Append a picked place, **refusing two identical waypoints next to each other**: on
     * gloves a double tap on the same result is one press too many, and a duplicate stop
     * doubles the route, the corridor search and the guidance (`setDestinations` gets the
     * same place twice and the rider rides back to it). Compares the **place id**, so the
     * name is not the key (the same station picked with a different query carries the same
     * id) and a map pin (`coord:lat,lng`) never collides with a Places place.
     *
     * Returns the route **unchanged** when the new place is the last waypoint, so the
     * caller can tell it was a no-op (`next === route`).
     */
    fun appendUnique(route: List<Prediction>, p: Prediction): List<Prediction> =
        if (route.isNotEmpty() && route.last().placeId == p.placeId) route else route + p

    /** La regla del rider (2026-12-26): «Mi posición» entra **al inicio** — el rider está en el
     *  punto de salida, así que su posición es el origen de la ruta, no la última parada. El
     *  guard de duplicado lee la primera parada, espejo de [appendUnique]. */
    fun prependUnique(route: List<Prediction>, p: Prediction): List<Prediction> =
        if (route.isNotEmpty() && route.first().placeId == p.placeId) route else listOf(p) + route

    /**
     * Insert a corridor POI at [index], **refusing a duplicate of the waypoint right
     * above or below it**: `＋` on a POI that is already the neighbour of that spot in
     * the route adds nothing, so the rider does not get the same station twice in a row.
     * Returns the route unchanged when [p] duplicates a neighbour.
     */
    fun insertUnique(route: List<Prediction>, p: Prediction, index: Int): List<Prediction> {
        val i = index.coerceAtMost(route.size)
        val above = route.getOrNull(i - 1)?.placeId
        val below = route.getOrNull(i)?.placeId
        if (above == p.placeId || below == p.placeId) return route
        val next = route.toMutableList()
        next.add(i, p)
        return next
    }

    /**
     * Move one waypoint [delta] places (up = -1, down = +1) in a **swap with its
     * neighbour**: the rider reorders the stops with the thumb, no drag-and-drop, which
     * is what gloves allow. Out of range (moving the first up, the last down) returns
     * the route unchanged.
     */
    fun move(route: List<Prediction>, p: Prediction, delta: Int): List<Prediction> {
        val i = route.indexOf(p)
        val j = i + delta
        if (i < 0 || j < 0 || j > route.lastIndex) return route
        val next = route.toMutableList()
        next.removeAt(i)
        next.add(j, p)
        return next
    }

    /** `Invertir`: la ruta se da la vuelta, con la **misma** lista devuelta si no hay ruta que
     *  invertir (0/1 parada). La regla es pura, así que el `Invertir` de Ajustes, de la carta y de la
     *  Kove no puede drifitar, y la prueba JVM la afirma sin Context. */
    fun invert(route: List<Prediction>): List<Prediction> {
        if (route.size < 2) return route
        return route.reversed()
    }

    /** Todo T0.2: the old imports saved `import:file:i` ids, and the routing backend cannot
     *  resolve them (the SDK builder accepts any non-empty string, and the guidance loses the
     *  stop). An entry that saved coordinates becomes a `coord:lat,lng` pin on load; an entry
     *  without coordinates keeps its id (there is nothing to migrate to). Pure, so the JVM
     *  test walks it without a Context. */
    internal fun migratedId(placeId: String, lat: Double?, lng: Double?): String =
        if (placeId.startsWith("import:") && lat != null && lng != null) GpxKml.coordId(lat, lng) else placeId

    fun load(context: Context): List<Prediction> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_WAYPOINTS, "")
            .orEmpty()
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                val lat = if (o.has("lat")) o.getDouble("lat") else null
                val lng = if (o.has("lng")) o.getDouble("lng") else null
                val p = Prediction(
                    placeId = migratedId(o.optString("placeId"), lat, lng),
                    primary = o.optString("primary"),
                    secondary = o.optString("secondary"),
                )
                // Coordinates survive the MIUI process kill: FetchPlace caches them
                // in the saved JSON, so the map and the GPX have them after a restart.
                if (lat != null && lng != null) {
                    _coords.value = _coords.value + (p.placeId to (lat to lng))
                }
                p
            }
            list
        } catch (_: Exception) {
            KoveLog.add("route", "el almacenamiento de la ruta está corrupto: se ignora")
            emptyList()
        }
    }

    fun save(context: Context, route: List<Prediction>) {
        val arr = JSONArray()
        route.forEach { p ->
            val o = JSONObject()
                .put("placeId", p.placeId)
                .put("primary", p.primary)
                .put("secondary", p.secondary)
            val c = _coords.value[p.placeId]
            if (c != null) {
                o.put("lat", c.first)
                o.put("lng", c.second)
            }
            arr.put(o)
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit {
                putString(KEY_WAYPOINTS, arr.toString())
            }
        KoveLog.add("route", "${route.size} waypoint(s) guardados")
    }

    /** Called when a Places `FetchPlace` returns a location for one waypoint. */
    fun rememberCoord(placeId: String, lat: Double, lng: Double) {
        _coords.value = _coords.value + (placeId to (lat to lng))
    }

    /** Las coordenadas conocidas de una parada: la caché de `FetchPlace`, o el pin que lleva su
     *  `coord:lat,lng` propio. `null` si ninguna (la puerta lo dice al log, no se inventa). */
    fun coordOf(p: Prediction): Pair<Double, Double>? =
        _coords.value[p.placeId] ?: OsmRecalc.manualCoord(p.placeId)

    /** El radio dentro del cual la última parada «vuelve al inicio». */
    const val CLOSE_LOOP_M = 50.0

    /** La regla del «Cerrar ruta» (pedida del rider 2026-12-26): si la última parada es la primera
     *  otra vez (mismo punto, ±[CLOSE_LOOP_M]), la ruta ya está cerrada y la puerta no escribe. */
    fun loopClosed(route: List<Prediction>): Boolean {
        if (route.size < 2) return false
        val a = coordOf(route.first()) ?: return false
        val b = coordOf(route.last()) ?: return false
        val dLat = (a.first - b.first) * 111_320.0
        val dLng = (a.second - b.second) * 111_320.0 * kotlin.math.cos(Math.toRadians(a.first))
        return Math.sqrt(dLat * dLat + dLng * dLng) <= CLOSE_LOOP_M
    }

    /**
     * Writes the route as a GPX track (waypoints + the segment names). Only the
     * waypoints whose coordinates are known are written: a route built from the
     * autocomplete has place ids, not coordinates, until `FetchPlace` runs.
     */
    fun exportGpx(context: Context, route: List<Prediction>): File? {
        val pts = route.mapNotNull { p ->
            _coords.value[p.placeId]?.let { GpxKml.Point(lat = it.first, lon = it.second, name = p.primary) }
        }
        if (pts.isEmpty()) {
            KoveLog.add("route", "sin coordenadas: la ruta sólo tiene nombres de lugar")
            return null
        }
        val dir = File(context.getExternalFilesDir(null), "routes")
        if (!dir.exists()) dir.mkdirs()
        val now = Date()
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(now)
        val file = File(dir, "kovenav-$stamp.gpx")
        // The text is built by the pure `GpxKml.buildGpx`, so the JVM test does the round
        // trip export -> re-import and the writer and the reader cannot drift (Todo T0.1).
        val body = GpxKml.buildGpx(pts, now)
        return try {
            file.writeText(body)
            KoveLog.add("route", "GPX escrito: ${file.absolutePath} (${pts.size} puntos)")
            file
        } catch (e: Exception) {
            KoveLog.add("route", "escribir GPX falló: ${e.message}")
            null
        }
    }
}