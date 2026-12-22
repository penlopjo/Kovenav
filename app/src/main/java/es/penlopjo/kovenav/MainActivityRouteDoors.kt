package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.nav.navigate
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