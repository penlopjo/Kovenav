package es.penlopjo.kovenav.core

import android.content.Context
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.OfflineMapLibrary.DownloadedZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.mapsforge.core.model.Tile
import org.mapsforge.map.reader.MapFile

/**
 * Búsqueda de pistas offroad sobre la zona `.map` descargada (rider 2026-12-30). Mismo patrón
 * que [PoiWatcher] (receta D): un job en IO, sin reintentos, un fallo es un estado con línea de
 * error y una línea de log, y la superficie degrada («no hay zona offline en esta área»), nunca
 * revienta. La mesa es compartida (norma dura 3): el móvil pinta [state]; la TFT no tiene dedos
 * para esta búsqueda y no la pinta.
 */
object OffroadWatcher {

    /** Lo que pinta la superficie: ocupado, los candidatos, o el error que explicar. */
    data class State(
        val busy: Boolean = false,
        val results: List<OffroadSearch.Found> = emptyList(),
        val error: String? = null,
    ) {
        val visible: Boolean get() = busy || results.isNotEmpty() || error != null
    }

    val state = MutableStateFlow(State())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var appContext: Context? = null

    /** El `.map` dejado abierto (uno a la vez): la misma caché que [PoiWatcher] comparte de
     *  hecho — si la posición sale de la zona, se cierra y se abre la que toca. */
    private var open: Pair<String, MapFile>? = null

    /** La puerta del rider: buscar pistas en [radiusM] metros alrededor de su posición. El
     *  cableado (chip «Offroad» en «Rutas y tracks») la llama con el radio de la fila. */
    fun search(radiusM: Double = PoiSearch.RADIUS_M) {
        job?.cancel()
        state.value = State(busy = true)
        job = scope.launch {
            val pos = KoveState.position.value
            if (pos == null) {
                fail("no hay posición todavía")
                return@launch
            }
            val zone = zoneFor(pos)
            if (zone == null) {
                fail("no hay zona offline en esta área")
                return@launch
            }
            val file = openFile(zone)
            if (file == null) {
                fail("no se pudo abrir el .map de '${zone.slug}'")
                return@launch
            }
            val ways = readWays(file, pos, radiusM)
            val tracks = OffroadSearch.stitch(ways)
            val found = OffroadSearch.nearby(pos.latitude, pos.longitude, radiusM, tracks)
            state.value = State(results = found)
            KoveLog.add(
                "mapa",
                "offroad: ${found.size} pista(s) en ${radiusM / 1000} km ('${zone.slug}')",
            )
        }
    }

    /** La escalera de escape (`✕`): la superficie sale y el estado se limpia. */
    fun clear() {
        job?.cancel()
        state.value = State()
    }

    fun start(ctx: Context) {
        appContext = ctx.applicationContext
    }

    private fun fail(msg: String) {
        state.value = State(error = msg)
        KoveLog.add("mapa", "offroad: $msg")
    }

    private fun zoneFor(pos: LatLng): DownloadedZone? {
        open?.let { (slug, file) ->
            if (contains(file.boundingBox(), pos)) {
                return OfflineMapsStore.library.value.zones.firstOrNull { it.slug == slug }
            }
        }
        closeOpen()
        for (zone in OfflineMapsStore.library.value.zones) {
            val file = openFile(zone) ?: continue
            if (contains(file.boundingBox(), pos)) {
                open = zone.slug to file
                return zone
            }
            runCatching { file.close() }
        }
        return null
    }

    private fun openFile(zone: DownloadedZone): MapFile? {
        val ctx = appContext ?: return null
        val store = OfflineMapsStore.mapFile(ctx, zone.slug)
        if (!store.exists()) return null
        return runCatching { MapFile(store) }.getOrNull()
    }

    private fun closeOpen() {
        runCatching { open?.second?.close() }
        open = null
    }

    private fun contains(bb: org.mapsforge.core.model.BoundingBox, pos: LatLng): Boolean =
        pos.latitude in bb.minLatitude..bb.maxLatitude &&
            pos.longitude in bb.minLongitude..bb.maxLongitude

    /** Las ways de las tejas del mapa deslizante, crudas: el filtro de tags, el cosido y el
     *  radio los juzga [OffroadSearch] (una sola mesa, y la regla se testea en JVM). */
    private fun readWays(file: MapFile, pos: LatLng, radiusM: Double): List<OffroadSearch.RawWay> {
        val out = ArrayList<OffroadSearch.RawWay>()
        for (t in PoiSearch.tilesAround(pos.latitude, pos.longitude, radiusM)) {
            val res = runCatching {
                file.readPoiData(Tile(t.x, t.y, t.zoom.toByte(), 256))
            }.getOrNull() ?: continue
            for (w in res.ways) {
                if (!OffroadSearch.isOffroad(w.tags.map { it.key to it.value })) continue
                val pts = ArrayList<DoubleArray>()
                for (seg in w.latLongs) for (p in seg) pts += doubleArrayOf(p.latitude, p.longitude)
                if (pts.size >= 2) out += OffroadSearch.RawWay(pts, w.tags.map { it.key to it.value })
            }
        }
        return out
    }
}