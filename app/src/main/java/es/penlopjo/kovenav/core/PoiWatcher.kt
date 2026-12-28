package es.penlopjo.kovenav.core

import android.content.Context
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.OfflineMapLibrary.DownloadedZone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.mapsforge.core.model.Tile
import org.mapsforge.map.reader.MapFile
import java.io.File

/**
 * Todo Fase D, D3 — la búsqueda de POI **offline** que la fila de chips de la carta usa cuando la
 * cartografía es OSM (T4.1): el rider toca `⛽`/`🍽` y la respuesta sale del `.map` que ya tiene
 * descargado, **sin cobertura**. La regla pura vive en [PoiSearch] (testeable en JVM); aquí está
 * el cableado: la posición del rider ([KoveState.position]), la biblioteca de zonas
 * ([OfflineMapsStore]), el `MapFile` abierto (uno a la vez, cacheado) y la lectura de tejas
 * (`readPoiData`).
 *
 * Receta D: sin reintentos y sin inventar datos — un fallo es un estado con **línea de error** y
 * una línea de log (norma dura 5, área `mapa`), y la superficie degrada («no hay zona offline en
 * esta área»), nunca revienta. La mesa es compartida: el móvil pinta [state] (norma dura 3); la
 * TFT **no** pinta esta búsqueda (el panel no pinta los ajustes y aquí no hay dedo que toque los
 * chips), así que la firma no entra en `PanelLayers`.
 */
object PoiWatcher {

    /** Lo que pinta la superficie: ocupado, la categoría en vigor, los resultados, o el error. */
    data class State(
        val busy: Boolean = false,
        val cat: PoiSearch.Cat? = null,
        val results: List<PoiSearch.Found> = emptyList(),
        val error: String? = null,
    ) {
        /** La superficie está en pantalla: buscando, con resultados, o con un error que explicar. */
        val visible: Boolean get() = busy || results.isNotEmpty() || error != null
    }

    val state = MutableStateFlow(State())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var appContext: Context? = null

    /** El `.map` dejado abierto (uno a la vez): reabrir un fichero de 145 MB en cada toque es
     *  derrochar; si la posición sale de la zona, se cierra y se abre la que toca. */
    private var open: Pair<String, MapFile>? = null

    /** La puerta de la fila de chips: [chipLabel] es la palabra del chip (`Gasolinera`, `Comida`).
     *  En el mapa OSM esto **es** la búsqueda; en Google la pantalla no nos llama (la fila de
     *  chips responde con Places, see `DebouncedSearch` en `ui/PhoneSearchSurfaces.kt`). */
    fun search(chipLabel: String) {
        val cat = catOf(chipLabel)
        if (cat == null) {
            state.value = State(error = "'$chipLabel' no es búsqueda offline (⛽ 🍴 🏨)")
            KoveLog.add("mapa", "poi: '$chipLabel' no es búsqueda offline (solo ⛽ 🍴 🏨)")
            return
        }
        job?.cancel()
        state.value = State(busy = true, cat = cat)
        job = scope.launch {
            val pos = KoveState.position.value
            if (pos == null) { fail(cat, "no hay posición todavía"); return@launch }
            val zone = zoneFor(pos)
            if (zone == null) { fail(cat, "no hay zona offline en esta área"); return@launch }
            val file = openFile(zone)
            if (file == null) { fail(cat, "no se pudo abrir el .map de '${zone.slug}'"); return@launch }
            val found = PoiSearch.nearby(readPois(file, pos), pos.latitude, pos.longitude, cat = cat)
            state.value = State(cat = cat, results = found)
            KoveLog.add("mapa", "poi: ${found.size} ${cat.label.lowercase()} en ${PoiSearch.RADIUS_M / 1000} km ('${zone.slug}')")
        }
    }

    /** El cierre de la fila de chips (`✕`, la escalera de escape): la superficie sale y el estado
     *  con ella, para que el próximo chip no herede una lista vieja. */
    fun clear() {
        job?.cancel()
        state.value = State()
    }

    /** Arranque desde la aplicación: el contexto se guarda como en [RadarWatch] (el watcher vive
     *  tanto como el proceso, y la biblioteca de zonas necesita el `filesDir`). */
    fun start(context: Context) {
        appContext = context.applicationContext
    }

    private fun fail(cat: PoiSearch.Cat, why: String) {
        state.value = State(cat = cat, error = why)
        KoveLog.add("mapa", "poi: $why")
    }

    /** La palabra del chip a categoría: `Gasolinera` → FUEL; `Comida`/`Café` → FOOD;
     *  `Hotel` → LODGING. El resto de chips (Taller, Super, Cargador, Parada, Farmacia, Parking)
     *  no está en las tres de D3: `null`, y la superficie lo dice, no inventa. */
    private fun catOf(chipLabel: String): PoiSearch.Cat? = when {
        chipLabel.contains("gasolinera", true) -> PoiSearch.Cat.FUEL
        chipLabel.contains("comida", true) ||
            chipLabel.contains("café", true) || chipLabel.contains("cafe", true) -> PoiSearch.Cat.FOOD
        chipLabel.contains("hotel", true) || chipLabel.contains("hostal", true) -> PoiSearch.Cat.LODGING
        else -> null
    }

    /** La zona descargada cuyo `.map` cubre la posición; el fichero abierto queda cacheado. Sin
     *  biblioteca o sin cobertura, `null`: la superficie lo pinta, no se cae a Places a escondidas
     *  (el rider eligió la cartografía OSM). */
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

    /** Las POI de las tejas del mapa deslizante, crudas: las categorías y el radio los juzga
     *  [PoiSearch] (una sola mesa para las dos superficies y para el test). */
    private fun readPois(file: MapFile, pos: LatLng): List<PoiSearch.Raw> {
        val out = ArrayList<PoiSearch.Raw>()
        for (t in PoiSearch.tilesAround(pos.latitude, pos.longitude)) {
            val res = runCatching {
                file.readPoiData(Tile(t.x, t.y, t.zoom.toByte(), 256))
            }.getOrNull() ?: continue
            for (p in res.pois) {
                val tags = p.tags.map { it.key to it.value }
                out += PoiSearch.Raw(p.position.latitude, p.position.longitude, tags.toMap()["name"].orEmpty(), tags)
            }
        }
        return out
    }
}