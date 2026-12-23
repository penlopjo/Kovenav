package es.penlopjo.kovenav.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.MapSource
import es.penlopjo.kovenav.core.MapSourceStore
import es.penlopjo.kovenav.core.OfflineMapDownloadService
import es.penlopjo.kovenav.core.OfflineMapsStore
import es.penlopjo.kovenav.core.OfflineZones
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveType

/**
 * Todo T4.1 (P4): la sección **«Mapas offline»** de Ajustes. El rider elige una zona (las 18 del
 * catálogo medido, [OfflineZones.all]), la descarga con un botón y se la lleva el teléfono para
 * ver el mapa sin cobertura (P5 la pinta con Mapsforge). Cada zona pinta **un** botón: `Descargar`
 * si no está, `Borrar` si lo está, y la zona en marcha dice «descargando…» (la lee el
 * [OfflineMapDownloadService.activeSlug]).
 *
 * Las reglas viven en core: la biblioteca se lee de [OfflineMapsStore.library] (norma dura 3: la
 * pantalla no guarda la biblioteca, la pinta), el borrado pasa por [OfflineMapsStore.remove] y la
 * descarga por [OfflineMapDownloadService.start] (ambos registran su línea, hard rule 5). Aquí sólo
 * se pintan las filas y se registran sus claves (`ajustes/offline-…`, sólo de teléfono: la forma
 * Ajustes no se espeja y `tools/ring-keys.ps1` no escanea `ui/PhoneUi*.kt`).
 *
 * La lista es una `RemoteUiLazyColumn`: 18 filas no caben en una pantalla y un `Column` con
 * `verticalScroll` registraría claves de filas no dibujadas (el anillo mentiría, hard rule 2).
 *
 * Y el conmutador de cartografía (P4b): Google (en línea, el defecto) u OSM (Mapsforge), con su
 * aviso contextual cuando OSM no tiene ninguna zona descargada. La elección vive en
 * [MapSourceStore.source] y la escribe [MapSourceStore.set] (norma dura 3 y 5); la regla pura del
 * aviso es [MapSource.warnsNoZone].
 */
@Composable
internal fun PhoneUiSettingsOfflineMapsSection() {
    val context = LocalContext.current
    // La biblioteca se lee del store (norma dura 3); el estado «descargando…» es transitorio del
    // servicio (no se persiste: al cerrar la app, una descarga a medias no deja zona fantasma).
    val library by OfflineMapsStore.library.collectAsState()
    val downloading by OfflineMapDownloadService.activeSlug.collectAsState()
    val zones = OfflineZones.all
    val downloaded = library.zones.map { it.slug }.toSet()

    Section("Mapas offline") {
        Text(
            "Descarga la zona que vayas a usar para ver el mapa sin cobertura. Se guarda en el " +
                "teléfono y se puede borrar cuando quieras.",
            style = KoveType.meta,
        )
        // P4b: el conmutador de cartografía — Google (en línea, el defecto) u OSM descargado con
        // Mapsforge. El motor de ruteo no cambia, sólo el mapa de detrás, y las dos superficies
        // leen el mismo Flow (norma dura 3); la puerta escribe su línea por MapSourceStore.set
        // (norma dura 5). Mismo patrón que el bloque de tipo de ruta: selección de una sola
        // opción con su RemoteUiLazyColumn, la puerta sólo conoce la fila dibujada (hard rule 2).
        val mapSource by MapSourceStore.source.collectAsState()
        val sourceState = rememberLazyListState()
        Text("Cartografía de fondo", style = KoveType.cardTitle)
        RemoteUiLazyColumn(
            RemoteUiKeys.SECTION_MAP_SOURCE,
            "cartografía de fondo",
            sourceState,
            rowsOf = { RemoteUiKeys.rowsOfMapSources() },
            // La cota de altura no es opcional: la carta cuelga de la forma de Ajustes, que vive
            // dentro de un `Column(verticalScroll)` (RemoteUiScrollColumn), y una LazyColumn sin
            // cota dentro de un scroll vertical revienta en el primer medido (crash 22:39 del
            // teléfono, 2026-12-23). La misma cota que la carta de zonas de abajo.
            modifier = Modifier.heightIn(max = KoveScroll.WAYPOINTS.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            items(MapSource.entries) { source ->
                MapSourceRow(
                    source = source,
                    selected = source == mapSource,
                    onPick = { MapSourceStore.set(context, source) },
                )
            }
        }
        // Aviso contextual (P4b): OSM elegido sin zona descargada pintaría un mapa vacío. Es un
        // aviso, no una esclusa: la elección se respeta y la app nunca cambia sola (la decisión
        // última es del rider).
        if (MapSource.warnsNoZone(mapSource, downloaded.size)) {
            Text(
                "Has elegido OSM y no tienes ninguna zona descargada: el mapa saldría vacío. " +
                    "Descarga una abajo para verlo sin cobertura.",
                style = KoveType.meta,
                color = kovePalNow().warn,
            )
        }
        val listState = rememberLazyListState()
        RemoteUiLazyColumn(
            RemoteUiKeys.SECTION_OFFLINE_MAPS,
            "mapas offline",
            listState,
            rowsOf = { RemoteUiKeys.rowsOfOfflineZones(zones, downloaded) },
            modifier = Modifier.heightIn(max = KoveScroll.WAYPOINTS.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            items(zones) { zone ->
                ZoneRow(
                    zone = zone,
                    downloaded = zone.slug in downloaded,
                    isDownloading = zone.slug == downloading,
                    onDownload = {
                        // La línea de la puerta que pulsa el rider (hard rule 5); el resultado lo
                        // dicen el descargador y el store al terminar.
                        KoveLog.add("mapas offline", "descargando «${zone.name}»…")
                        OfflineMapDownloadService.start(context, zone.slug)
                    },
                    onRemove = { OfflineMapsStore.remove(context, zone.slug) },
                )
            }
        }
    }
}

/** La fila de una zona: nombre, estado y su botón único (`Descargar` o `Borrar`). Mientras se
 *  descarga, el botón se apaga y la fila dice «descargando…»; no se puede pulsar dos veces la
 *  misma zona (el servicio también lo vigila, pero la fila no debe mentir). */
@Composable
private fun ZoneRow(
    zone: OfflineZones.Zone,
    downloaded: Boolean,
    isDownloading: Boolean,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(zone.name, style = KoveType.cardTitle)
            Text(
                when {
                    isDownloading -> "descargando…"
                    downloaded -> "✓ lista en el teléfono"
                    else -> "sin descargar"
                },
                style = KoveType.meta,
            )
        }
        if (downloaded) {
            val key = RemoteUiKeys.offlineRemove(zone.slug)
            Button(
                onClick = onRemove,
                enabled = !isDownloading,
                modifier = Modifier
                    .remoteUiTarget(key, "Borrar ${zone.name}", onRemove)
                    .remoteUiRing(key, KoveShape.ACTION.dp),
            ) { Text("Borrar") }
        } else {
            val key = RemoteUiKeys.offlineDownload(zone.slug)
            Button(
                onClick = onDownload,
                enabled = !isDownloading,
                modifier = Modifier
                    .remoteUiTarget(key, "Descargar ${zone.name}", onDownload)
                    .remoteUiRing(key, KoveShape.ACTION.dp),
            ) { Text(if (isDownloading) "…" else "Descargar") }
        }
    }
}

/** Una fila del conmutador de cartografía: el label en negrita cuando es la puesta y el `✓` al
 *  lado. La exclusión vive en el Flow ([MapSourceStore.source]), no en la fila: tocar la otra la
 *  mueve, y el teléfono y el panel pintado de la TFT pintan la misma elección. */
@Composable
private fun MapSourceRow(
    source: MapSource,
    selected: Boolean,
    onPick: () -> Unit,
) {
    val key = RemoteUiKeys.mapSource(source)
    Row(
        modifier = Modifier
            .remoteUiTarget(key, source.label, onPick)
            .fillMaxWidth()
            .remoteUiRing(key, KoveShape.ACTION.dp)
            .clickable(onClick = onPick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            source.label,
            style = if (selected) KoveType.bodyBold else KoveType.body,
            modifier = Modifier.weight(1f),
        )
        Text(if (selected) "✓" else "", style = KoveType.body)
    }
}