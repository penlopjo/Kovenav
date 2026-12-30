package es.penlopjo.kovenav

import android.view.View
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapSource
import es.penlopjo.kovenav.core.MapViewKind
import es.penlopjo.kovenav.core.OsmViewStore
import es.penlopjo.kovenav.core.MapSourceStore
import es.penlopjo.kovenav.core.OfflineMapsStore
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.ui.PhoneMapScreen
import es.penlopjo.kovenav.ui.PhoneOsmMap
import es.penlopjo.kovenav.ui.PhoneOsmOrtoMap
import es.penlopjo.kovenav.ui.RemoteUiScreen
import es.penlopjo.kovenav.ui.theme.KoveNavTheme

/**
 * The `setContent` of [MapPreviewActivity]: the composition wiring of the phone map, split out
 * of the activity file by hard rule 9 (one surface, one file). The callbacks are the doors the
 * activity declares (`startGuidance`, `overview`, `refreshRoadPois`, `RouteOps.*`, ...) and the
 * state flows through [KoveState], never through this layout (hard rule 3). Splitting is moving:
 * the log lines and the rider words of every callback stay word for word.
 */
internal fun MapPreviewActivity.setMapContent() {
    setContent {
        // El conmutador de cartografía (P4b) y la biblioteca (P3a) mandan el hueco `map`: Google
        // mientras el rider no escoja OSM, la carta descargada cuando lo escoja (norma dura 3:
        // las dos superficies leen los mismos Flows, y el móvil lee los suyos aquí).
        val source by MapSourceStore.source.collectAsState()
        val osmView by OsmViewStore.view.collectAsState()
        val zones by OfflineMapsStore.library.collectAsState()
        KoveNavTheme {
            // The screen that owns the controls of this composition: the ring can only
            // walk what the rider is looking at (see [RemoteUiFocus] and
            // `ui/RemoteUiCompose.kt`).
            RemoteUiScreen("map") {
            PhoneMapScreen(
                map = {
                    if (source == MapSource.Osm && osmView == MapViewKind.ORTO) {
                        // Lote 2: la ortofoto PNOA pinta el hueco del móvil; la carta mapsforge
                        // se queda guardada y vuelve al soltar la vista «Carta OSM».
                        PhoneOsmOrtoMap(modifier = Modifier.fillMaxSize())
                    } else if (source == MapSource.Osm) {
                        PhoneOsmMap(
                            modifier = Modifier.fillMaxSize(),
                            zone = zones.zones.firstOrNull()?.slug,
                        )
                    } else {
                        AndroidView(
                            factory = { navView as View },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                },
                onSearch = { text, establishments, cb ->
                    // The client is created in KoveNavApplication. If it is null the
                    // pill silently returns an empty list, so the line is recorded:
                    // this is the case where a search never reaches Places.
                    val s = KoveRuntime.search
                    if (s == null) {
                        KoveLog.add("places", "cliente Places ausente: la búsqueda '$text' no se envió")
                        cb(emptyList())
                    } else if (establishments) {
                        // A quick chip is a **category**, so it goes through
                        // `SearchNearby` in a circle around the rider, not through
                        // autocomplete: autocomplete answers by relevance to the text and
                        // returns ~10, so the gas station at 2,7 km is not in the answer
                        // when the region has a dozen prominent ones.
                        s.chipSearch(text, lastLoc, cb)
                    } else {
                        s.predictions(text, lastLoc, cb)
                    }
                },
                onPick = { p -> addToRoute(p) },
                onDetail = { p, cb ->
                    KoveRuntime.search?.placeDetail(p.placeId) { s -> cb(s) }
                },
                onRemove = { p ->
                    // `✕` de la fila: la misma puerta de `RouteOps`, así que la carta, la Kove y
                    // Ajustes vacían la ruta por una sola puerta, y la salida del stop se loga
                    // (`RouteOps.removeWp` invalida las medias de la lista de rutas).
                    RouteOps.removeWp(this, p)
                },
                // `▲`/`▼` in the card: the stop swaps with its neighbour, so the
                // rider can put a stop back in the road order (or change the
                // destination) without emptying the card. The corridor search follows
                // the new order by itself, because it is driven by the route Flow.
                onMove = { p, delta -> moveWaypoint(p, delta) },
                onClearRoute = { RouteOps.clearRoute(this) },
                onStartNav = { startGuidance() },
                onOverview = { overview() },
                onMapType = { t ->
                    applyMapType(t)
                    // The switch is named after the chip word the rider rings (`Mapa`,
                    // `Relieve`, `Foto`), so a press of `●` on the layers panel reads in
                    // the field log as press + state, not as a silent write.
                    KoveLog.add(
                        "map",
                        "capa del mapa: ${
                            when (t) {
                                GoogleMap.MAP_TYPE_TERRAIN -> "Relieve"
                                GoogleMap.MAP_TYPE_SATELLITE -> "Foto"
                                else -> "Mapa"
                            }
                        }",
                    )
                },
                onTraffic = { on ->
                    KoveState.trafficEnabled.value = on
                    prefs().edit { putBoolean(MainActivity.KEY_TRAFFIC, on) }
                    KoveLog.add("map", "capa de tráfico ${if (on) "activada" else "apagada"}")
                },
                onVoiceGuidance = { on ->
                    KoveState.voiceGuidance.value = on
                    prefs().edit { putBoolean(MainActivity.KEY_VOICE, on) }
                    KoveRuntime.nav?.applyAudioGuidance()
                    KoveLog.add("map", "voz de guía ${if (on) "encendida" else "apagada"}")
                },
                // Los knobs de routing ya no son chips de esta pantalla: el tipo de ruta es el
                // bloque de una sola opción de la forma Ajustes (ver [RouteType]), y el
                // interruptor `Alternativas` vive en ese bloque. Esta Activity sólo recompute la
                // ruta guiada cuando el Flow cambia (collector abajo).
                // El `🌙` de la carta de capas: **la puerta única** del modo noche (Todo T1.5),
                // la misma que Ajustes y la TFT. Cicla Día → Noche → Auto; el valor efectivo lo
                // deriva `NightWatcher`. El parámetro `on` ya no se usa (el control cicla, no
                // conmuta), pero la firma queda porque la pintan las dos superficies.
                onNight = { cycleNightMode(this) },
                // The camera mirror switch: the phone map and the TFT panel share one
                // camera (see [CameraMirror]). Off = two independent maps, the old
                // behaviour, which is the escape hatch when the mirror misbehaves.
                onMirrorCam = { on ->
                    KoveState.mirrorOn.value = on
                    prefs().edit { putBoolean(MainActivity.KEY_MIRROR, on) }
                    KoveLog.add("espejo", "espejo de cámara ${if (on) "activado" else "apagado"}")
                },
                // The UI mirror: the planning UI is drawn on the panel window too, so
                // the rider reads the pill, the results and the cards on the TFT.
                onTftUi = { on ->
                    KoveState.tftUiMirror.value = on
                    prefs().edit { putBoolean(MainActivity.KEY_TFT_UI, on) }
                    KoveLog.add("TFT", "espejo de UI ${if (on) "activado" else "apagado"}")
                },
                onVoice = { launchVoice() },
                // The left column: north-up, recenter on the rider, one zoom step, and
                // the stop. All of them go through the guarded map calls, the same way
                // the SDK settings do.
                onNorth = { northUp() },
                onCenter = { recenter() },
                onZoomIn = { zoom(zoomIn = true) },
                onZoomOut = { zoom(zoomIn = false) },
                onStop = { KoveRuntime.nav?.stopNavigation() },
                // The POIs of the way: ticking a category searches the corridor of
                // the route (one billable `SearchNearby` per tick), and `＋` drops the
                // POI into the route at the km where it sits, not at the end.
                onPoiCat = { key ->
                    val next = if (key in KoveRuntime.roadPoiCats.value) {
                        KoveRuntime.roadPoiCats.value - key
                    } else {
                        KoveRuntime.roadPoiCats.value + key
                    }
                    KoveRuntime.roadPoiCats.value = next
                    prefs().edit { putString(MainActivity.KEY_POI_CATS, next.joinToString(",")) }
                    KoveLog.add("pois", "categoría ${if (next.contains(key)) "activada" else "apagada"}: $key")
                    refreshRoadPois()
                },
                // The radar watch is the same kind of switch as the traffic layer and
                // the voice: the 1 Hz loop alerts on approach (1000/500/200 m), so the
                // tile only flips the switch; the radars of the corridor come from the
                // census in the APK, searched on the route polyline. The radar card, the
                // strip marks and the overlay pins are collected by the screen itself
                // (Flows), and the route card paints **no** radar.
                onRadarWatch = { on ->
                    KoveState.radarWatchOn.value = on
                    prefs().edit { putBoolean(MainActivity.KEY_RADAR_WATCH, on) }
                    KoveLog.add("radar", "vigilancia ${if (on) "on" else "off"}")
                },
                // The radar census has no button on this screen now: the Ajustes form of
                // the menu (MainActivity) is the one that refreshes the dataset. The map
                // reads the census for the radar card, the strip marks and the pins, not
                // in the card of the route.

                // `Calcular` in the card's routes block (`🛣`): the SDK is asked for the routes of
                // the stops **on the card right now**, with the 4 route types, one computation
                // at a time, every probe asked with `SHOW_ALL` so each route is **drawn in full**
                // on the map. The rows land in the card as each route answers, because the list is
                // a Flow, and the map ends on the chosen type. `RouteOps.calcVariants` is active
                // whenever the card has a stop, phone and Kove.
                onCalcVariants = { RouteOps.calcVariants("la carta") },
                // A row pressed (`card/alt::<n>`): la fila es una ruta del motor elegido, así que
                // el bloque de Ajustes pasa al tipo con el que se calculó (persistido, como el
                // bloque) y su ruta se dibuja en el mapa. La fila **no** arranca la guía:
                // `Seguir` (`onStartNav`) es la puerta, y corrida la guía arranca la ruta que la
                // fila dejó seleccionada. OFFROAD: la fila es el camino del router, y la presión
                // lo marca (`RouteOps.pickRow`), porque el camino ya está en el mapa y en el pintado.
                onPickRow = { n ->
                    RouteOps.pickRow(n, "la carta")
                    val v = KoveState.routeVariants.value.getOrNull(n)
                    if (v != null) {
                        prefs().edit {
                            putString(MainActivity.KEY_ROUTE_TYPE, v.type.key)
                        }
                    }
                },
            )
            }
        }
    }
}
