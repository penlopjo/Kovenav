package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OsmSimState
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RouteRoad
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.nav.navigate
import es.penlopjo.kovenav.ui.PlacesSearch
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.coordPin
import es.penlopjo.kovenav.ui.isManualPin

/**
 * Puertas de ruta y de navegación de la forma del menú: añadir paradas, exportar / importar
 * GPX y arrancar la navegación guiada. Divorciadas de `MainActivity.kt` por la norma dura 9:
 * el cuerpo y las líneas de log se mueven palabra por palabra, y las puertas de una sola línea
 * (`RouteOps.removeWp`, `moveWp`, `invertWp`, `stopNavigation`, `ensureTerms`) se quedan en la
 * llamada a `PhoneUi`, que es la puerta pública.
 */

internal fun MainActivity.addToRouteDoor(p: Prediction) {
    // La misma puerta del `＋` de la carta (`RouteOps.appendWp`): el par repetido se niega
    // y la escritura se loga. `route.value = next` a secas era un escritor silencioso, y
    // el log de campo 2026-11-21 (`carta-no-abre`) midió la carta que se vaciaba stop a
    // stop sin que ninguna línea escribiera quién la vació.
    RouteOps.appendWp(this, p)
    // Coordinates are needed for the map line, the TFT overlay and the
    // GPX export: the autocomplete gives place ids, so FindPlace fills
    // them in the background; when one lands, persist it.
    KoveRuntime.search?.placeCoord(p.placeId) { _, _ ->
        RouteStore.save(this, KoveRuntime.route.value)
    }
}

internal fun MainActivity.exportGpxDoor() {
    val file = RouteStore.exportGpx(this, KoveRuntime.route.value)
    if (file != null) KoveLog.shareFile(this, file, "application/gpx+xml", "ruta KoveNav")
}

internal fun MainActivity.importRouteDoor() {
    importLauncher.launch(
        arrayOf(
            "application/gpx+xml",
            "application/vnd.google-earth.kml+xml",
            "text/xml",
            "text/plain",
            // Un router OSM (OSRM, Valhalla, GraphHopper) responde GeoJSON o
            // polyline: el rider guarda la respuesta y la importa por esta puerta.
            "application/geo+json",
            "application/json",
            // MIUI/documentui clasifica el .gpx empujado por adb (y algunos gestores) como
            // «Archivo BIN»: sin este MIME el selector pinta la fila deshabilitada y el rider
            // no puede elegir su fichero (campo 2026-12-28). El parseo mira el contenido.
            "application/octet-stream",
        ),
    )
}

internal fun MainActivity.startNavDoor(simulate: Boolean, speed: Float) {
    KoveRuntime.nav?.navigate(
        // A pin dropped on the map has no Places place id: its own
        // coordinates are the destination, so the route keeps them.
        KoveRuntime.route.value.map {
            NavDestination(
                title = it.primary,
                placeId = if (it.isManualPin()) null else it.placeId,
                latLng = it.coordPin(),
            )
        },
        simulate,
        speed,
    )
}

/** El interruptor `Simular` de la carta (norma dura 5: una línea por cambio, en palabras del
 *  rider). La carrera la pinta [es.penlopjo.kovenav.core.OsmSimWatcher]: con `Rutas solo por
 *  caminos legales` el simulador del SDK no mueve la posición y la guía OFFROAD necesita su
 *  propia carrera por la carretera del router (banco sin moto, campo 2026-12-29). */
internal fun MainActivity.simulateDoor(on: Boolean, speedKmh: Float) {
    if (on) {
        OsmSimState.start(speedKmh)
        KoveLog.add(
            "ruta",
            "Simular ON: la guía OFFROAD corre por la carretera del router a ${speedKmh.toInt()} km/h, sin mover la moto",
        )
    } else {
        OsmSimState.stop()
        KoveLog.add("ruta", "Simular OFF: la guía vuelve al GPS real")
    }
}

// ------------------------------------------------------- gasolinera en ruta (Todo T1.3)

/** **La cache de repostaje** (Todo T1.3): las llamadas a Places se facturan, así que la búsqueda
 *  se cachea por **celda** (0,1° ≈ 11 km) + tipo + radio: pulsar la puerta dos veces en la misma
 *  zona no se factura dos veces, y moverse a una celda nueva busca de nuevo. La cache vive en
 *  memoria (un viaje es corto, y una gasolinera no cambia de un día para otro). */
private val fuelSearchCache = HashMap<String, List<PlacesSearch.NearbyPoi>>()

/** Cuánto puede estar una gasolinera de la carretera para seguir estando «en ruta» (km): la
 *  perpendicular de [RoadPois.projectFull], no la distancia a vuelo de pájaro. */
private const val FUEL_OFF_KM = 1.0

/** El radio del `SearchNearby`, en km (el mismo de la fila de chips). */
private const val FUEL_RADIUS_KM = 10.0

/** La fracción de la autonomía: la búsqueda se centra en el km donde el rider va a necesitar
 *  repostar (el 60 % de la autonomía por delante del km actual). */
private const val FUEL_AHEAD_FRACTION = 0.6

/**
 * **Añadir gasolinera en ruta** (Todo T1.3): la puerta del botón de «Rutas y tracks». Busca
 * con [PlacesSearch.nearby] alrededor del km `actual + 0,6 × autonomía`, filtra por distancia a
 * la ruta ([RoadPois.projectFull]) e inserta con [RouteOps.insertStopInRoute] (norma dura 6: toda
 * escritura de ruta pasa por `RouteOps`). Las llamadas se facturan: la cache por celda no las
 * repite sola, y **no** se usa `RoadPois.refresh` (borra los POI compartidos).
 *
 * Sin track, sin lectura de autonomía o sin coordenadas, la puerta escribe **por qué** no busca
 * (norma dura 5: una puerta sin línea no se puede comprobar en campo).
 */
internal fun MainActivity.addFuelStopDoor() {
    val search = KoveRuntime.search
    if (search == null) {
        KoveLog.add("gasolinera", "la búsqueda de Places no está lista: la gasolinera no se busca")
        return
    }
    val route = KoveRuntime.route.value
    if (route.isEmpty()) {
        KoveLog.add("gasolinera", "sin track: la gasolinera se busca **en ruta**; añade paradas primero")
        return
    }
    val range = Telemetry.rangeOf(KoveState.bike.value)
    if (range == null || range <= 0.0) {
        KoveLog.add(
            "gasolinera",
            "sin lectura de autonomía: la gasolinera no se busca (la cabecera no manda `endurance`)",
        )
        return
    }
    val pts = RouteOps.routePoints()
    if (pts.size < 2) {
        KoveLog.add("gasolinera", "el track no tiene coordenadas: la gasolinera no se puede proyectar en la ruta")
        return
    }
    // El km actual sobre la ruta y el total: el mismo `RouteLine`/`RouteRoad` que la línea del
    // teléfono y la TFT (una mesa, las superficies de siempre).
    val tbt = KoveState.tbt.value
    val pos = KoveState.position.value
    val road = RouteRoad.of(pts, KoveState.routeEnvelope.value)
    val (kmNow, total) = RouteLine.progress(
        road, KoveState.navRunning.value, tbt.totalMeters, tbt.remainingMeters,
        pos?.latitude, pos?.longitude,
    )
    val kmActual = kmNow ?: 0.0
    // El km donde hace falta repostar: 60 % de la autonomía por delante del km actual, pegado al track.
    val targetKm = (kmActual + FUEL_AHEAD_FRACTION * range).coerceIn(0.0, total)
    val cum = RoadPois.cumulative(pts)
    val center = RoadPois.pointAtKm(pts, cum, targetKm)
    // La cache es por celda: la misma zona no se factura dos veces.
    val cellLat = Math.round(center.first * 10) / 10.0
    val cellLng = Math.round(center.second * 10) / 10.0
    val cacheKey = "gas_station@$cellLat@$cellLng@$FUEL_RADIUS_KM"
    val cached = fuelSearchCache[cacheKey]
    KoveLog.add(
        "gasolinera",
        "buscando gasolineras en el km ${"%.1f".format(targetKm)} " +
            "(autonomía ${"%.0f".format(range)} km, actual ${"%.1f".format(kmActual)})" +
            if (cached != null) " · cache" else "",
    )
    if (cached != null) {
        insertFuelStop(this, cached, pts, targetKm)
        return
    }
    search.nearby("gas_station", center, FUEL_RADIUS_KM) { pois ->
        fuelSearchCache[cacheKey] = pois
        insertFuelStop(this, pois, pts, targetKm)
    }
}

/** Filtra por distancia a la ruta ([RoadPois.projectFull]) e inserta la gasolinera más cercana
 *  al km objetivo. La escritura es [RouteOps.insertStopInRoute] (norma dura 6), que proyecta la
 *  parada y la deja en su posición de la carta; sus coordenadas ya se conocen (el `SearchNearby`
 *  devolvió `LOCATION`), así que se registran antes para que la carta, el mapa y el GPX las tengan. */
private fun insertFuelStop(
    activity: MainActivity,
    pois: List<PlacesSearch.NearbyPoi>,
    pts: List<Pair<Double, Double>>,
    targetKm: Double,
) {
    // Cada gasolinera se proyecta sobre la ruta: `off` es la distancia **perpendicular** a la
    // carretera (una gasolinera a 500 m de la autovía no está «en ruta»), y `km` el km de ruta en
    // el que está. La versión a vuelo de pájaro colaba gasolineras laterales (ver `projectFull`).
    val near = pois.mapNotNull { poi ->
        val (km, off, _) = RoadPois.projectFull(pts, poi.lat, poi.lng)
        if (off > FUEL_OFF_KM) null else Triple(poi, km, off)
    }
    if (near.isEmpty()) {
        KoveLog.add(
            "gasolinera",
            "ninguna gasolinera a ${RoadPois.distLabel((FUEL_OFF_KM * 1000).toInt())} de la ruta: no se añade ninguna",
        )
        return
    }
    // La más cercana al km objetivo: la búsqueda se centra ahí, y es donde hace falta repostar.
    val best = near.minByOrNull { Math.abs(it.second - targetKm) } ?: return
    val poi = best.first
    RouteStore.rememberCoord(poi.id, poi.lat, poi.lng)
    val pred = Prediction(
        placeId = poi.id,
        primary = poi.name,
        secondary = "",
        types = listOf("gas_station"),
    )
    KoveLog.add(
        "gasolinera",
        "añadiendo '${poi.name}' (km ${"%.1f".format(best.second)}, " +
            "a ${RoadPois.distLabel((best.third * 1000).toInt())} de la ruta)",
    )
    RouteOps.insertStopInRoute(activity, pred)
}