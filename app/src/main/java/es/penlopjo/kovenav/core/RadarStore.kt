package es.penlopjo.kovenav.core

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.ceil

/** One fixed speed camera as OSM maps it. */
data class Radar(
    val id: Long,
    val lat: Double,
    val lng: Double,
    /** `maxspeed`, or `ref` on the urban cameras mapped as `ref` only ("SEM … ref 51"). */
    val limitKmh: Int?,
    /** `direction` in degrees (the bearing the camera looks at). Null = OSM does not say. */
    val bearing: Int?,
    /** `note` / `description`: the DGT style text Spanish mappers write. */
    val label: String,
)

/** A radar **placed on the route**: where it falls on the line, and whether it faces us. */
data class RadarOnRoute(
    val radar: Radar,
    /** Kilometres of route at the point closest to the camera. */
    val kmAlong: Double,
    /** How far off the polyline it sits (the camera is beside the road, not on it). */
    val offKm: Double,
    /** The camera looks at the rider (its bearing within 100° of the road's bearing). */
    val facing: Boolean,
)

/**
 * The radar database: a **local spatial dataset**, refreshed in background, searched
 * with the route's polyline.
 *
 * The census is OSM's `highway=speed_camera` nodes. It ships in the APK
 * (`assets/radars-es.tsv`, ~3.100 radars, 170 KB, built by `tools/gen-radars.mjs`), so
 * a ride **never** touches the network: the corridor search is an in-memory scan of the
 * route's bounding box plus a projection on the polyline. The rider is on a bike, in the
 * middle of a road, on a phone that loses data — which is exactly where the radars are.
 *
 * Overpass is the **updater**, not the query engine:
 *
 * - [refreshDaily] runs the national bbox query once a day on launch and writes
 *   `files/radars/osm-cache.tsv`. A bbox query is the indexed, fast form: ~1 min for
 *   3.100 nodes, and one request a day is polite.
 * - [fetchChunks] (polyline `around` queries) runs only when the route falls **outside**
 *   the bundled coverage, where there is no dataset to scan. Overpass queues a polyline
 *   `around` for ~1 minute per chunk, so chunks are capped, cached per chunk on disk,
 *   and logged as slow.
 *
 * Three traps measured against the live API, kept here so they are not re-learned:
 * - `node(w)[tag](bbox)` returns **0** radars: `(w)` restricts to nodes that are
 *   members of a way, and speed cameras are stand-alone nodes. Plain `node[tag]`
 *   returns 3.154 in Spain. That is the bug that made this app believe OSM has no
 *   radars.
 * - Spain tags radars as `highway=speed_camera`, **not** `enforcement=max_speed`
 *   (that one is Germany/UK/France), so both tags are queried.
 * - Overpass answers **406 Not Acceptable** to a POST with no `User-Agent`.
 */
object RadarStore {

    /** Dataset state: count, age, where it came from. It is shown where it answers a
     *  question about the dataset -- the Ajustes form of the menu, and the card of the
     *  radars of the corridor -- never in the panel de capas, which is the switchboard
     *  of the map and paints no census. */
    private val _census = MutableStateFlow("radares: censo sin cargar")
    val census: StateFlow<String> = _census

    private const val PREFS = "kovenav_radars"
    private const val KEY_LAST = "last_update"
    private const val ASSET = "radars-es.tsv"
    private const val CACHE = "radars/osm-cache.tsv"
    private const val OVERPASS = "https://overpass-api.de/api/interpreter"
    private const val UA = "KoveNav/1.0 (radar census · es.penlopjo.kovenav)"

    /** The bbox the bundled census covers (Spain): latMin, lonMin, latMax, lonMax. */
    private val COVERAGE = doubleArrayOf(35.9, -9.8, 43.9, 3.9)

    /** The route's bounding box is grown by this corridor margin, in km. */
    private const val MARGIN_KM = 6.0
    /** Farther off the line than this, the camera is not on the road the rider will take. A
     *  speed camera is a roadside object: 50 m is the shoulder, a service road 1 km away is not
     *  the road being ridden, and a radar mark 1 km off trains the rider to ignore the line. */
    private const val MAX_OFF_KM = 0.05
    /** Polyline points per `around` chunk, overlapping by one so no boundary is lost. */
    private const val CHUNK_POINTS = 25
    /** Chunks per ride: Overpass queues ~1 min per polyline `around`, so this is the cap. */
    private const val MAX_CHUNKS = 12

    /** The bbox query that refreshes the Spanish census (the same one `tools/gen-radars.mjs` uses). */
    private val NATIONAL_QUERY =
        "[out:json][timeout:120];" +
            "node[\"highway\"=\"speed_camera\"](36.0,-9.5,43.8,3.6);out;" +
            "node[\"enforcement\"=\"max_speed\"](36.0,-9.5,43.8,3.6);out;"

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "kove-radars").apply { isDaemon = true }
    }
    private val updating = AtomicBoolean(false)

    /** Radars in memory: loaded from the cache file, falling back to the bundled asset. */
    private var dataset: List<Radar> = emptyList()
    private var loadedFrom = ""
    private var loadedDate = ""

    /** Loads the dataset at launch, so the first corridor search is instant. */
    fun init(context: Context) {
        io.execute { ensureLoaded(context) }
    }

    /**
     * The daily background refresh, fired on launch: one bbox query, at most one per
     * day, never on the ride. [force] is the button of the Ajustes form of the menu (the
     *  owner `main`): the rider asks Overpass again now, instead of waiting for the day
     *  the app already downloaded it on launch. */
    fun refreshDaily(context: Context, force: Boolean = false) {
        if (!updating.compareAndSet(false, true)) {
            KoveLog.add("radar", "el censo ya se está descargando")
            return
        }
        io.execute {
            val today = today()
            val prefs = prefs(context)
            if (!force && prefs.getString(KEY_LAST, "") == today) {
                updating.set(false)
                return@execute
            }
            val json = overpass(NATIONAL_QUERY)
            if (json == null) {
                KoveLog.add("radar", "el censo no se ha descargado: Overpass no respondió (el de el APK sigue vigente)")
                updating.set(false)
                return@execute
            }
            val list = parseOverpass(json)
            if (list.isEmpty()) {
                KoveLog.add("radar", "Overpass ha devuelto 0 radares (límite de peso del servidor): se conserva el censo actual")
                updating.set(false)
                return@execute
            }
            val file = cacheFile(context)
            file.parentFile?.mkdirs()
            val ok = runCatching { file.writeText(toTsv(list)) }
            if (ok.isFailure) {
                KoveLog.add("radar", "escribir el censo en fichero falló: ${ok.exceptionOrNull()?.message}")
            }
            prefs.edit { putString(KEY_LAST, today) }
            dataset = list
            loadedFrom = "Overpass"
            loadedDate = today
            _census.value = "radares: ${list.size} · censo de hoy (Overpass)"
            KoveLog.add("radar", "censo actualizado: ${list.size} radares desde Overpass")
            updating.set(false)
        }
    }

    /**
     * The radars of the **route corridor**: scan the dataset in the route's bounding
     * box, project every candidate on the polyline, keep the ones on the road, order by
     * the km they fall at.
     *
     * Outside [COVERAGE] there is no dataset to scan, so the corridor is fetched from
     * Overpass in chunks.
     */
    fun refresh(context: Context, points: List<Pair<Double, Double>>, cb: (List<RadarOnRoute>) -> Unit) {
        io.execute {
            val out = if (points.size < 2) {
                emptyList()
            } else if (covered(points)) {
                place(points, ensureLoaded(context))
            } else {
                place(points, fetchChunks(context, points))
            }
            cb(out)
        }
    }

    /** `internal` so the corridor can be checked on the JVM against the bundled census. */
    internal fun place(points: List<Pair<Double, Double>>, all: List<Radar>): List<RadarOnRoute> {
        val box = boxOf(points)
        val margin = MARGIN_KM / 111.0
        val near = all.filter {
            it.lat >= box[0] - margin && it.lat <= box[2] + margin &&
                it.lng >= box[1] - margin && it.lng <= box[3] + margin
        }
        val placed = near.mapNotNull { r ->
            val (km, off, segBearing) = RoadPois.projectFull(points, r.lat, r.lng)
            if (off > MAX_OFF_KM) return@mapNotNull null
            RadarOnRoute(r, km, off, faces(r.bearing, segBearing))
        }.sortedBy { it.kmAlong }
        KoveLog.add(
            "radar",
            "${placed.size} radares en el corredor · ${near.size} candidatos · censo ${all.size} ($loadedFrom ${if (loadedDate.isEmpty()) "sin actualizar" else loadedDate})",
        )
        return placed
    }

    /**
     * The bearing OSM gives the camera vs. the bearing of the road the rider runs.
     *
     * `internal` so the window can be checked on the JVM: the `direction` tag is the one
     * field a rider cannot verify on the road, and 100° is what decides whether a camera
     * pointing away alerts. Measured on the bundled census: 1.622 of 3.154 Spanish radars
     * have a bearing, so this branch runs on half the data.
     */
    internal fun faces(bearing: Int?, segBearing: Double): Boolean {
        if (bearing == null) return true
        val d = ((bearing - segBearing + 540.0) % 360.0) - 180.0
        return abs(d) <= 100.0
    }

    /** The route's bounding box: `latMin, lonMin, latMax, lonMax`. */
    private fun boxOf(points: List<Pair<Double, Double>>): DoubleArray {
        val lats = points.map { it.first }
        val lngs = points.map { it.second }
        return doubleArrayOf(lats.min(), lngs.min(), lats.max(), lngs.max())
    }

    /** True when the whole route (with its corridor margin) is inside the bundled census. */
    private fun covered(points: List<Pair<Double, Double>>): Boolean {
        val b = boxOf(points)
        val m = MARGIN_KM / 111.0
        return b[0] >= COVERAGE[0] - m && b[2] <= COVERAGE[2] + m &&
            b[1] >= COVERAGE[1] - m && b[3] <= COVERAGE[3] + m
    }

    /**
     * The corridor fetched in chunks of [CHUNK_POINTS] polyline points, overlapping by
     * one. Each chunk is cached in `files/radars/chunk-<hash>.tsv`, so re-searching the
     * same route (a restart after the MIUI kill) costs no requests.
     */
    private fun fetchChunks(context: Context, points: List<Pair<Double, Double>>): List<Radar> {
        val pts = simplify(points)
        val chunks = mutableListOf<List<Pair<Double, Double>>>()
        var i = 0
        while (i < pts.size - 1 && chunks.size < MAX_CHUNKS) {
            chunks.add(pts.subList(i, minOf(i + CHUNK_POINTS, pts.size)))
            i += CHUNK_POINTS - 1
        }
        val out = mutableListOf<Radar>()
        chunks.forEach { ch ->
            val key = ch.joinToString(",") { "${it.first},${it.second}" }
            val file = File(File(context.getExternalFilesDir(null), "radars"), "chunk-${key.hashCode()}.tsv")
            if (file.exists()) {
                out.addAll(parseTsv(file.readText()))
                return@forEach
            }
            val geom = geom(ch)
            val q = "[out:json][timeout:25];" +
                "(node[\"highway\"=\"speed_camera\"](around:400,$geom);" +
                "node[\"enforcement\"=\"max_speed\"](around:400,$geom););out;"
            val json = overpass(q)
            if (json == null) {
                KoveLog.add("radar", "chunk sin respuesta de Overpass (cola / rate limit): se usa lo que haya")
                return@forEach
            }
            val got = parseOverpass(json)
            runCatching {
                file.parentFile?.mkdirs()
                file.writeText(toTsv(got))
            }
            out.addAll(got)
            KoveLog.add("radar", "chunk de ${ch.size} puntos: ${got.size} radares (Overpass, puede tardar ~1 min)")
        }
        return out.distinctBy { it.id }
    }

    /** One point every [step] so Overpass gets a light polyline, as the JS examples do. */
    private fun simplify(points: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
        if (points.size <= CHUNK_POINTS) return points
        val step = maxOf(1, ceil(points.size / (MAX_CHUNKS * (CHUNK_POINTS - 1).toDouble())).toInt())
        return (points.filterIndexed { i, _ -> i % step == 0 } + points.last()).distinctBy { it }
    }

    /** Overpass wants the polyline as comma-separated `lat,lng` pairs (odd argument count).
     *
     *  `Locale.US`: `"%.5f"` sigue el locale del teléfono, y en un móvil español escribe
     *  `40,00000,-3,00000`, que Overpass no lee → el censo de radares no se refresca nunca en el
     *  móvil del rider, y el log sólo dice `chunk sin respuesta de Overpass (cola / rate limit)`, que
     *  suena a cola del servidor y no a un formato roto. La polilínea es una cadena de protocolo, no
     *  una palabra que el rider lee, así que se escribe con puntos. `internal` para que
     *  `RadarCorridorTest` fije la cadena con el locale del móvil puesto en `es`. */
    internal fun geom(pts: List<Pair<Double, Double>>): String =
        pts.joinToString(",") { "%.5f,%.5f".format(Locale.US, it.first, it.second) }

    /** POST to the Overpass interpreter. `null` when the server refuses / the network is off. */
    private fun overpass(query: String): String? = runCatching {
        val conn = URL(OVERPASS).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15_000
        conn.readTimeout = 150_000
        conn.doOutput = true
        // Overpass answers 406 to a POST with no User-Agent (measured), so it is a header.
        conn.setRequestProperty("User-Agent", UA)
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        conn.setRequestProperty("Accept-Encoding", "gzip")
        conn.outputStream.use { it.write(("data=" + URLEncoder.encode(query, "UTF-8")).toByteArray()) }
        val raw = conn.inputStream
        val stream = if (conn.contentEncoding == "gzip") GZIPInputStream(raw) else raw
        stream.bufferedReader().readText()
    }.getOrElse { e ->
        KoveLog.add("radar", "Overpass rechazó la query: ${e.message}")
        null
    }

    private fun parseOverpass(json: String): List<Radar> = runCatching {
        val arr = JSONObject(json).optJSONArray("elements") ?: JSONArray()
        val out = mutableListOf<Radar>()
        for (i in 0 until arr.length()) {
            val e = arr.getJSONObject(i)
            if (e.optString("type") != "node") continue
            val tags = e.optJSONObject("tags") ?: continue
            val lat = e.optDouble("lat", Double.NaN)
            val lng = e.optDouble("lon", Double.NaN)
            if (lat.isNaN() || lng.isNaN()) continue
            val label = tags.optString("note")
                .ifBlank { tags.optString("description") }
                .ifBlank { tags.optString("name") }
                .replace(Regex("\\s+"), " ").trim().take(70)
            out.add(
                Radar(
                    id = e.optLong("id"),
                    lat = lat,
                    lng = lng,
                    limitKmh = limitOf(tags),
                    bearing = tags.optString("direction").toIntOrNull(),
                    label = label,
                ),
            )
        }
        out
    }.getOrElse { e ->
        KoveLog.add("radar", "el JSON de Overpass no se ha podido leer: ${e.message}")
        emptyList()
    }

    /** `maxspeed` is the limit; on urban cameras the limit is in `ref` ("SEM … ref 51"). */
    private fun limitOf(tags: JSONObject): Int? {
        val raw = tags.optString("maxspeed").ifBlank { tags.optString("ref") }
        val n = raw.replace(Regex("[^0-9]"), "").toIntOrNull()
        return if (n != null && n in 20..199) n else null
    }

    private fun ensureLoaded(context: Context): List<Radar> {
        if (dataset.isNotEmpty()) return dataset
        val cached = loadCache(context)
        dataset = cached ?: loadAsset(context)
        loadedFrom = if (cached != null) "caché Overpass" else "APK"
        loadedDate = prefs(context).getString(KEY_LAST, "") ?: ""
        _census.value = "radares: ${dataset.size} · censo ${if (loadedDate.isEmpty()) "sin actualizar" else loadedDate} ($loadedFrom)"
        KoveLog.add("radar", "censo cargado del $loadedFrom: ${dataset.size} radares")
        return dataset
    }

    private fun loadCache(context: Context): List<Radar>? {
        val f = cacheFile(context)
        if (!f.exists()) return null
        return runCatching { parseTsv(f.readText()) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun loadAsset(context: Context): List<Radar> =
        runCatching { parseTsv(context.assets.open(ASSET).reader().readText()) }
            .getOrElse { e ->
                KoveLog.add("radar", "el censo empaquetado no está: ${e.message}")
                emptyList()
            }

    private fun cacheFile(context: Context) = File(context.getExternalFilesDir(null), CACHE)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun toTsv(list: List<Radar>): String = buildString {
        list.forEach { r ->
            append(r.id); append('\t'); append(r.lat); append('\t'); append(r.lng)
            append('\t'); append(r.limitKmh ?: ""); append('\t'); append(r.bearing ?: "")
            append('\t'); append(r.label.replace(Regex("[\t\n]"), " ")); append('\n')
        }
    }

    /** `internal`: the census file format is what the app ships and what Overpass writes. */
    internal fun parseTsv(text: String): List<Radar> = text.lineSequence()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { line ->
            val c = line.split("\t")
            val id = c.getOrNull(0)?.toLongOrNull() ?: return@map null
            val lat = c.getOrNull(1)?.toDoubleOrNull() ?: return@map null
            val lng = c.getOrNull(2)?.toDoubleOrNull() ?: return@map null
            Radar(
                id, lat, lng,
                c.getOrNull(3)?.toIntOrNull(),
                c.getOrNull(4)?.toIntOrNull(),
                c.getOrNull(5).orEmpty(),
            )
        }
        .filterNotNull()
        .toList()

    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
}
