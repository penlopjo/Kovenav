package es.penlopjo.kovenav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OfflineMapsStore
import es.penlopjo.kovenav.ui.theme.KoveSp
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.layer.cache.InMemoryTileCache
import org.mapsforge.map.layer.renderer.TileRendererLayer
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes

/**
 * La carta del móvil con la cartografía descargada (P5a): el mismo `.map` que pinta la TFT, en la
 * ventana del teléfono, cuando el rider escoge «OSM (Mapsforge)» en Ajustes. El motor no cambia y
 * el conmutador tampoco: esta puerta sólo cambia **qué** pinta el hueco `map` de [PhoneMapScreen],
 * nunca cómo se dibuja la carta (norma dura 3: la regla vive en `MapSourceStore`/`OfflineMapsStore`
 * y las dos superficies leen los mismos Flows).
 *
 * A diferencia de la TFT (`mirror/TftOsmMap.kt`) aquí **sí** hay ventana: el `MapView` de Mapsforge
 * se hospeda en un `AndroidView` y su `LayerManager` trabaja solo. El seguimiento es el mismo punto
 * que pegó a la carretera la guía (`KoveState.position`), en norte arriba y z15 fijo por ahora: los
 * botones del raíl (norte, centrar, zoom) siguen siendo las puertas de la `GoogleMap`, y llevarlos a
 * esta carta es un paso aparte, no este.
 *
 * La lección del spike (`ffbfa55`) viaja aquí: la `GraphicFactory` se crea **siempre** con un context
 * real de la aplicación; comprobar `INSTANCE == null` no basta porque nace con context nulo y revienta
 * en `getCacheDir()` al primer uso.
 */
@Composable
internal fun PhoneOsmMap(modifier: Modifier = Modifier, zone: String?) {
    if (zone == null) {
        // Sin zona no hay carta que pintar: la palabra suave vive aquí y el aviso contextual ya lo
        // dio Ajustes al conmutar (`MapSource.warnsNoZone`). Una sola línea por zona (norma dura 5).
        LaunchedEffect(zone) {
            KoveLog.add(
                "mapa",
                "escogiste OSM y no has descargado ninguna zona: la carta del móvil se queda sin mapa",
            )
        }
        Box(modifier = modifier.background(kovePalNow().screen), contentAlignment = Alignment.Center) {
            Text("Descarga una zona en Ajustes → Mapas offline", color = kovePalNow().soft)
        }
        return
    }
    val position by KoveState.position.collectAsState()
    var mapView by remember { mutableStateOf<MapView?>(null) }
    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                AndroidGraphicFactory.createInstance(ctx.applicationContext)
                val store = OfflineMapsStore.mapFile(ctx, zone)
                MapView(ctx).apply {
                    val layer = TileRendererLayer(
                        InMemoryTileCache(TILE_CACHE_TILES),
                        MapFile(store),
                        model.mapViewPosition,
                        AndroidGraphicFactory.INSTANCE,
                    )
                    layer.setXmlRenderTheme(MapsforgeThemes.OSMARENDER)
                    addLayer(layer)
                    model.mapViewPosition.setZoomLevel(ZOOM)
                    mapView = this
                }
            },
            onRelease = { it.destroy() },
        )
        // La atribución ODbL (P6) cuelga de la carta que la lleva: la misma palabra que «Atribuciones»
        // en Ajustes, en la fuente meta y la tinta suave de la tabla (norma dura 1, sin literales).
        Text(
            "© OpenStreetMap contributors · BBBike · mapsforge",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .background(kovePalNow().fill),
            fontSize = KoveSp.META.sp,
            color = kovePalNow().soft,
        )
    }
    // El seguimiento: cada punto pegado a la carretera manda el centro; el `LayerManager` del
    // `MapView` repinta solo al cambiar la posición (no hace falta un repaint manual).
    LaunchedEffect(position, zone) {
        val p = position ?: return@LaunchedEffect
        mapView?.model?.mapViewPosition?.setCenter(org.mapsforge.core.model.LatLong(p.latitude, p.longitude))
    }
    // La puerta del rider, en sus palabras: qué zona pinta esta carta. Dentro del cuerpo del
    // efecto, nunca envolviéndolo (la lección del guard de la norma dura 5).
    LaunchedEffect(zone) {
        KoveLog.add("mapa", "carta OSM del móvil: $zone (norte arriba, z$ZOOM)")
    }
}

/** Teselas vivas de la carta del móvil: la ventana del teléfono las paga, no el lienzo de la TFT. */
private const val TILE_CACHE_TILES = 200

/** Zoom de partida: ciudad y alrededores, el mismo que usa el banco de la TFT. */
private const val ZOOM: Byte = 15