package es.penlopjo.kovenav

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.location.Geocoder
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.PreferenceManager
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapsInitializer
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.FollowMyLocationOptions
import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.navigation.ForceNightMode
import com.google.android.libraries.navigation.NavigationView
import com.google.android.libraries.navigation.RoadSnappedLocationProvider
import com.google.android.libraries.navigation.SpeedometerUiOptions
import com.google.android.libraries.navigation.StylingOptions
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RadarWatch
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.mirror.MapRouteOverlay
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.nav.OsmRouter
import es.penlopjo.kovenav.ui.PhoneMapScreen
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.RemoteUiScreen
import es.penlopjo.kovenav.ui.coordPin
import es.penlopjo.kovenav.ui.isManualPin
import androidx.compose.ui.graphics.toArgb
import es.penlopjo.kovenav.ui.theme.KoveNavTheme
import es.penlopjo.kovenav.ui.theme.CartBrownDark
import es.penlopjo.kovenav.ui.theme.CartYellow
import es.penlopjo.kovenav.ui.theme.TrailBrown
import es.penlopjo.kovenav.ui.theme.kovePal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * The map on the phone screen, in the same shape as Google Maps.
 *
 * It hosts the Navigation SDK's `NavigationView` (the same panel type the TFT window
 * uses), so the phone shows what Google Maps shows and not a hand-drawn preview:
 * the route **over the roads** (the SDK paints it when guidance runs), the SDK's turn
 * card, ETA card, trip progress, speedometer, speed-limit icon, recenter button, the
 * Google day/night map, the traffic layer, and the blue dot following the rider.
 *
 * The search pill, the quick chips, the results and the route card are Compose
 * overlays on top of the map (see [PhoneMapScreen]), in Google Maps' blue/gray
 * palette. The overlays hide while guiding so they never cover the SDK's cards.
 *
 * Every SDK call is guarded: the SDK throws `ApiIllegalStateException` from its own
 * state machine, and `myLocation` NPEs when no fix is known yet — both crashed this
 * app on the bike, so each step is recorded in the log, not propagated.
 *
 * The `NavigationView` lifecycle must follow the activity's exactly once each
 * (`onCreate` → `onStart` → `onResume` → `onPause` → `onStop` → `onDestroy`), like
 * [es.penlopjo.kovenav.mirror.TftWindow] does for the panel window.
 */
class MapPreviewActivity : ComponentActivity() {

    internal var navView: NavigationView? = null
    internal var mapRef: GoogleMap? = null
    internal var overlay: MapRouteOverlay? = null
    internal var lastLoc: LatLng? = null
    internal var centered = false
    internal var snappedLogged = false

    /**
     * The system bars and the display cutout (left, top, right, bottom), in pixels.
     *
     * The app is edge-to-edge by force (`targetSdk 37`), so the bars are handled by
     * hand: the inset padding on the `NavigationView` pushes the SDK's own cards
     * (turn header, ETA card, footer, recenter button) inside the safe area, and the
     * same insets are added to the map camera padding, so the blue dot and the route
     * stay inside what the rider can see, not under the notifications zone or the
     * system buttons.
     */
    internal val sysBar = Rect()

    /**
     * The position the Navigation SDK reports **on the road** (the blue dot Google
     * Maps uses). It replaces the raw GPS as the map's own position: the search bias
     * and the recenter button use it, so a rider in a side street gets results and
     * recentering from the road they are on, not from a GPS point inside a building.
     */
    internal val snappedListener = RoadSnappedLocationProvider.LocationListener { loc ->
        val ll = LatLng(loc.latitude, loc.longitude)
        lastLoc = ll
        // The same point the radar watch measures on, so the card, the camera and the
        // radar distances all agree on one position.
        KoveState.position.value = ll
        if (!snappedLogged) {
            snappedLogged = true
            KoveLog.add("map", "punto pegado a la carretera: %.5f, %.5f".format(loc.latitude, loc.longitude))
        }
        // The corridor circles are centred on the place the search ran on, so the list
        // goes stale as the ride advances: a station that was 2,7 km away is 8 km behind
        // the rider after 8 km of road. Re-searching on every fix would be a billable
        // `SearchNearby` at 1 Hz, so the door is **the coverage of the circles that were
        // paid for** ([RoadPois.researchKm]): one category covers 36 km and is re-searched
        // every 10 km, six categories cover 6 km and are re-searched every 6 km. That is
        // the point where the list on screen stops being the closest set, and the request
        // count stays proportional to the corridor, not to the kilometres ridden.
        val meNow = loc.latitude to loc.longitude
        val cats = KoveRuntime.roadPoiCats.value
        val old = poiCenter
        if (cats.isNotEmpty() && KoveRuntime.search != null && old != null && RoadPois.km(old, meNow) > RoadPois.researchKm(cats)) {
            poiCenter = meNow
            KoveLog.add("pois", "%.1f km fuera de la cobertura buscada: se repite el muestreo".format(RoadPois.km(old, meNow)))
            refreshRoadPois()
        }
    }

    /** The mic in the search pill: the dictated phrase goes to [KoveState.voiceSearch]. */
    internal val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        val q = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!q.isNullOrBlank()) {
            KoveState.voiceSearch.value = q
            KoveLog.add("voz", "dictado en el mapa: $q")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // The pins are drawn as bitmaps (see MapRouteOverlay), so no special renderer
        // is asked for: the Navigation SDK's own map renderer is left as the SDK
        // chooses it, and only the Maps SDK is initialised.
        runCatching { MapsInitializer.initialize(this) }
            .onFailure { e -> KoveLog.add("map", "MapsInitializer rechazado: ${e.message}") }

        val nv = NavigationView(this)
        navView = nv
        navStep("onCreate") { nv.onCreate(null) }
        // Edge-to-edge: the insets are read once and applied on both layers (the SDK's
        // layout and the map camera). The listener runs on the first layout and on
        // every bar change (rotation, gesture nav ↔ 3-button nav, cutout), which is
        // why the map padding is recomputed here and not baked in at inflation.
        ViewCompat.setOnApplyWindowInsetsListener(nv) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            sysBar.set(bars.left, bars.top, bars.right, bars.bottom)
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            applyMapPadding()
            insets
        }
        // The Google Maps driving UI, drawn by the SDK in the SDK's own layout: the
        // turn card, ETA, trip progress, speedometer, speed limit, recenter button and
        // the traffic cards/prompts. They are positioned by the SDK, so the Compose
        // overlays never fight them for the same spot.
        navStep("navUi") { nv.setNavigationUiEnabled(true) }
        navStep("header") { nv.setHeaderEnabled(true) }
        navStep("etaCard") { nv.setEtaCardEnabled(true) }
        // The SDK's trip progress bar is asked **off** and measured in the field: the SDK
        // keeps drawing a bar in its footer (blue `#0420D2` by day, cyan `#00BEF3` by night,
        // measured 1080x2400), so the call is a request, not a guarantee — the SDK owns the
        // footer and `StylingOptions` has no field for the bar. The app no longer paints its own
        // horizontal strip: the route line on the left is the app's progress surface, with the
        // marks ahead and the road ahead of the rider, which the SDK bar cannot carry.
        navStep("tripProgress") { nv.setTripProgressBarEnabled(false) }
        navStep("speedometer") { nv.setSpeedometerEnabled(true) }
        navStep("speedLimit") { nv.setSpeedLimitIconEnabled(true) }
        // The SDK's own recenter button is **off**: the `◎` tile of the right column is the
        // one door for centring (the thumb reaches it, and `ENTER` on the handlebar runs the
        // same `recenter()` through `CameraMirror.phoneCenter`). Measured in the field, the
        // SDK button sat in the same bottom-right corner as the column, so the rider had two
        // recentres in one corner and the tile's taps were shared with it; the 120 dp of bottom
        // padding stays, because the SDK's footer/ETA card is what the column has to clear.
        navStep("recenter") { nv.setRecenterButtonEnabled(false) }
        navStep("trafficCards") { nv.setTrafficIncidentCardsEnabled(true) }
        navStep("trafficPrompts") { nv.setTrafficPromptsEnabled(true) }
        navStep("reportIncident") { nv.setReportIncidentButtonEnabled(true) }
        // The SDK guidance UI is painted with the CRTDRD palette (see `applyGuidanceStyle`).
        applyGuidanceStyle()

        setContent {
            KoveNavTheme {
                // The screen that owns the controls of this composition: the ring can only
                // walk what the rider is looking at (see [RemoteUiFocus] and
                // `ui/RemoteUiCompose.kt`).
                RemoteUiScreen("map") {
                PhoneMapScreen(
                    map = {
                        AndroidView(
                            factory = { navView as View },
                            modifier = Modifier.fillMaxSize(),
                        )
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
                        prefs().edit().putBoolean(MainActivity.KEY_TRAFFIC, on).apply()
                        KoveLog.add("map", "capa de tráfico ${if (on) "activada" else "apagada"}")
                    },
                    onVoiceGuidance = { on ->
                        KoveState.voiceGuidance.value = on
                        prefs().edit().putBoolean(MainActivity.KEY_VOICE, on).apply()
                        KoveRuntime.nav?.applyAudioGuidance()
                        KoveLog.add("map", "voz de guía ${if (on) "encendida" else "apagada"}")
                    },
                    // Los knobs de routing ya no son chips de esta pantalla: el tipo de ruta es el
                    // bloque de una sola opción de la forma Ajustes (ver [RouteType]), y el
                    // interruptor `Alternativas` vive en ese bloque. Esta Activity sólo recompute la
                    // ruta guiada cuando el Flow cambia (collector abajo).
                    onNight = { on ->
                        KoveState.nightMode.value = on
                        prefs().edit().putBoolean(MainActivity.KEY_NIGHT, on).apply()
                        KoveLog.add("map", "paleta ${if (on) "noche" else "día"}")
                    },
                    // The camera mirror switch: the phone map and the TFT panel share one
                    // camera (see [CameraMirror]). Off = two independent maps, the old
                    // behaviour, which is the escape hatch when the mirror misbehaves.
                    onMirrorCam = { on ->
                        KoveState.mirrorOn.value = on
                        prefs().edit().putBoolean(MainActivity.KEY_MIRROR, on).apply()
                        KoveLog.add("espejo", "espejo de cámara ${if (on) "activado" else "apagado"}")
                    },
                    // The UI mirror: the planning UI is drawn on the panel window too, so
                    // the rider reads the pill, the results and the cards on the TFT.
                    onTftUi = { on ->
                        KoveState.tftUiMirror.value = on
                        prefs().edit().putBoolean(MainActivity.KEY_TFT_UI, on).apply()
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
                        prefs().edit().putString(MainActivity.KEY_POI_CATS, next.joinToString(",")).apply()
                        KoveLog.add("pois", "categoría ${if (next.contains(key)) "activada" else "apagada"}: $key")
                        refreshRoadPois()
                    },
                    onAddPoi = { poi -> insertPoiInRoute(poi) },
                    // `＋` in a result row: the stop goes **into** the route at the km it
                    // projects to, and the guided route is recomputed. `🏁` is Google Maps'
                    // `Llegar aquí`: el sitio pasa a ser el último stop y la guía arranca.
                    onAddStop = { p -> insertStopInRoute(p) },
                    onSetDestination = { p ->
                        val before = KoveRuntime.route.value.size
                        addToRoute(p)
                        if (KoveRuntime.route.value.size > before) {
                            KoveLog.add("ruta", "destino: ${p.primary}")
                            startGuidance()
                        }
                    },
                    // The radar watch is the same kind of switch as the traffic layer and
                    // the voice: the 1 Hz loop alerts on approach (1000/500/200 m), so the
                    // tile only flips the switch; the radars of the corridor come from the
                    // census in the APK, searched on the route polyline. The radar card, the
                    // strip marks and the overlay pins are collected by the screen itself
                    // (Flows), and the route card paints **no** radar.
                    onRadarWatch = { on ->
                        KoveState.radarWatchOn.value = on
                        prefs().edit().putBoolean(MainActivity.KEY_RADAR_WATCH, on).apply()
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
                            prefs().edit()
                                .putString(MainActivity.KEY_ROUTE_TYPE, v.type.key)
                                .apply()
                        }
                    },
                )
                }
            }
        }

        navView?.getMapAsync { map -> configureMap(map) }
        // The corridor of the route drives the POI list: it is searched when the route
        // changes and when a category is ticked, never on a timer.
        lifecycleScope.launch {
            combine(KoveRuntime.route, KoveRuntime.roadPoiCats) { r, c -> r to c }
                .collect { refreshRoadPois() }
        }
        // la carretera del SDK entra en el corredor: la sonda de `Calcular` publica la poligonal del
        // SDK (`publishEnvelope`) antes de guiar, y la ruta guiada la mantiene. Cuando la carta tiene
        // **una sola parada**, los `POI en la línea de ruta` se pagan alrededor de la carretera que el
        // SDK dibujó, y la línea de la izquierda puede pintar `⛽` y `📷` en el camino
        var lastRoad = 0
        lifecycleScope.launch {
            KoveState.routeEnvelope.collect { env ->
                if (env.size >= 2 && env.size != lastRoad) {
                    lastRoad = env.size
                    KoveLog.add("pois", "carretera del SDK: ${env.size} punto(s): el corredor se paga sobre ella")
                    refreshRoadPois()
                }
            }
        }
        // La guía del router (P6): la cámara va **heading-up** con el rumbo del paso, que es el
        // de la carretera proyectada (`OsmGuide.bearing`), no el del teléfono. Con la guía del
        // router el SDK no tiene ruta, así que este es el único lazo de cámara que se mueve con
        // la bici; el lazo de seguimiento del SDK no entra aquí (es `navRunning` con SDK).
        lifecycleScope.launch {
            KoveState.osmGuidance.collectLatest { g ->
                if (KoveState.osmRiding.value && g != null) KoveState.position.value?.let { osmCam(g, it.latitude, it.longitude) }
            }
        }

        // The two knobs of the Ajustes block live in the `RoutingOptions` of `setDestinations`, so
        // a change taken in the menu (the owner of the Ajustes form) must recompute the route that
        // is being guided in this map: the type and the `Alternativas` switch are collected here.
        // A press on a row of the routes list writes the **same** Flow (`previewVariant`), so the
        // mid-ride swap is this collector: the row does not start guidance and does not bill a
        // second computation of the route. With no route on screen the recomputation is a no-op
        // (`navRunning` false), and the route stays a preview on the map until `Seguir`.
        lifecycleScope.launch {
            KoveState.routeType.collect { t ->
                KoveLog.add("ruta", "tipo de ruta elegido: ${t.label}")
                if (KoveState.navRunning.value) startGuidance()
            }
        }
        lifecycleScope.launch {
            KoveState.showAltRoutes.collect { on ->
                KoveLog.add("ruta", "líneas alternativas ${if (on) "encendidas" else "apagadas"}")
                if (KoveState.navRunning.value) startGuidance()
            }
        }
        // The routes ask for the camera: `Calcular` finishes its sweep and a pressed row's probe
        // answers, and the rider has to read the route **whole** inside the visible part of the map.
        // `overview()` is the door of both states (the overlay bounds when planning, the SDK
        // `showRouteOverview` when guiding), and the padding of the camera is what makes the frame
        // the visible area: the pill, the tile column and the cards stay outside it. The first
        // value (0) is not a request: framing at app start would move the camera off the rider.
        lifecycleScope.launch {
            KoveState.routesFrame.collect { n -> if (n > 0) overview() }
        }
        // The census state is collected by the UI; launching the daily refresh here
        // covers the case where the app was started before the network came up.
        lifecycleScope.launch {
            RadarStore.census.collect { KoveLog.add("radar", it) }
        }
        // The screen of the phone keeps the virtual TFT display awake: measured in the field
        // (`pantalla TFT OFF` in the `svc` line), HyperOS duermes **every** display when the phone
        // sleeps, so the map of the panel window stops painting, the encoder publishes nothing
        // (`publicación→red sin publicación`) and the bike screen is black with the TCP link alive.
        // The flag lives in the window, so the phone stays awake while the mirror is on.
        lifecycleScope.launch {
            KoveState.mirroring.collect { on ->
                applyKeepScreenOn(on)
                KoveLog.add(
                    "espejo",
                    if (on) "la pantalla del móvil queda encendida mientras la TFT espeja (la display virtual se duermes con ella)"
                    else "la pantalla del móvil vuelve a su propio reposo",
                )
            }
        }
        KoveLog.add("map", "preview con NavigationView (UI de navegación del SDK)")
    }

    /**
     * The SDK style is imperative, so `🌙` must re-apply it: the collector runs on `STARTED`
     * (the first emission is the current mode, so it also re-applies after a process death).
     */
    /**
     * The SDK style is imperative (a `StylingOptions` applied once), so `🌙` must re-apply it:
     * the collector runs on `STARTED` and the first emission is the current mode, so the style
     * is also re-applied after a process death.
     */
    override fun onStart() {
        super.onStart()
        navStep("onStart") { navView?.onStart() }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                KoveState.nightMode.collect { applyGuidanceStyle() }
            }
        }
    }

    /**
     * The one rule that keeps the TFT map alive in the pocket: the window flag that keeps the
     * phone screen awake, applied while the mirror is running. The virtual display follows the
     * state of the phone screen, so an off phone screen means `pantalla TFT OFF` and a black bike
     * screen even when `vídeo=true`; the rider asked for the phone closed, and the answer is that
     * the phone screen stays on while the TFT is mirrored, not that the display is forced.
     */
    /**
     * The guidance UI of the SDK (turn card, route line, speedometer, trip bar) painted with
     * the CRTDRD palette: the **yellow** line of the route over the map with the **brown**
     * secondary (CRTDRD paints its navigation line `#FFFFFF00`), the card letters of the
     * palette (`pal.ink` / `pal.soft`) and CartoDroid's cyan `#00BEF3` for the maneuver icons.
     * The SDK style is **imperative** (a `StylingOptions` object applied once), so it is
     * re-applied when `🌙` flips: the inks of the card move with the mode.
     *
     * **Physical test required**: the SDK cards land on the map, so the tint has to be seen
     * riding (the route yellow at speed, the letters of the header against the card).
     */
    private fun applyGuidanceStyle() {
        val nv = navView ?: return
        val pal = kovePal(KoveState.nightMode.value)
        val yellow = CartYellow.toArgb()
        val brown = TrailBrown.toArgb()
        // Measured on the phone: `primaryNightModeThemeColor` tints the guidance card
        // **in both modes**, so the card is CRTDRD's flash yellow at day and at night. The
        // letters that read on yellow are the dark brown of `colorPrimaryDark` (10.6:1) — the
        // app's `pal.ink` (white at night) measured 1.7:1 on the yellow card, so the header
        // ink is brown in both modes. The inks of the card of the palette are for the cards
        // the app paints, not for the card the SDK paints with its theme color.
        val inkOnYellow = CartBrownDark.toArgb()
        val inkIcons = CartBrownDark.toArgb()
        // `🌙` **forces** the SDK's night mode, so the card of the SDK follows the app's
        // night flag: the card of day is painted with the theme color (yellow) and needs
        // dark brown letters, the card of night is dark and needs white. Left in AUTO, the
        // SDK card follows the time of the place, and the app's `🌙` would paint letters
        // that do not match the card the rider is looking at.
        navStep("forceNight") {
            nv.setForceNightMode(if (KoveState.nightMode.value) ForceNightMode.FORCE_NIGHT else ForceNightMode.FORCE_DAY)
        }
        navStep("styling") {
            nv.setStylingOptions(
                StylingOptions()
                    .primaryDayModeThemeColor(yellow)
                    .primaryNightModeThemeColor(yellow)
                    .secondaryDayModeThemeColor(brown)
                    .secondaryNightModeThemeColor(brown)
                    // The SDK paints the guidance header **with the theme color**, so in day mode
                    // the card is the attention yellow of CRTDRD: the letters must be the dark
                    // brown of `colorPrimaryDark` (10.6:1 on yellow; white on yellow is 1.7:1,
                    // and white letters are the SDK's default). In night mode the card is the dark
                    // panel with the yellow accent, so the letters are the card ink of the palette.
                    .headerInstructionsTextColor(inkOnYellow)
                    .headerDistanceValueTextColor(inkOnYellow)
                    .headerDistanceUnitsTextColor(inkOnYellow)
                    .headerNextStepTextColor(inkOnYellow)
                    // The maneuver arrow: brown on the yellow card of day, CartoDroid cyan on the
                    // dark card of night (the cyan is the accent of CRTDRD on dark panels).
                    .headerLargeManeuverIconColor(inkIcons)
                    .headerSmallManeuverIconColor(inkIcons)
                    .headerGuidanceRecommendedLaneColor(inkIcons),
            )
        }
        // The speedometer, painted as CartoDroid paints its HUD (`activity_gmaps.xml`: `#7000`
        // panels with `#EEE` letters, `FLASH_COLOR` yellow for what must be seen). The normal
        // plate is the card of the palette (`pal.fill` / `pal.ink`), so `🌙` moves it with the
        // cards. Over the limit the plate is CartoDroid's yellow `#FFFF00` in both modes with the
        // dark brown letters of `colorPrimaryDark`: the SDK gives white digits on a red pill, and
        // white on yellow is 1.7:1 — the over-limit number is the one the rider must read at a
        // glance (`WarnInkDay`). The parameter order is: bg day/minor, bg night/minor, text
        // day/minor, text night/minor, then the same four for the over-limit (major) severity.
        navStep("speedometerStyle") {
            nv.setSpeedometerUiOptions(
                SpeedometerUiOptions(
                    pal.fill.toArgb(), // day, normal: the day card (47 % black over the map)
                    pal.fill.toArgb(), // night, normal: the panel gray of CartoDroid
                    pal.ink.toArgb(), // day, normal: `#EEE`, the HUD letters of CRTDRD
                    pal.ink.toArgb(), // night, normal: white
                    CartYellow.toArgb(), // day, over limit: the attention yellow
                    CartYellow.toArgb(), // night, over limit: the same yellow
                    CartBrownDark.toArgb(), // day, over limit: `colorPrimaryDark` on yellow
                    CartBrownDark.toArgb(), // night, over limit: the same pair
                ),
            )
        }
    }

    private fun applyKeepScreenOn(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onResume() {
        super.onResume()
        navStep("onResume") { navView?.onResume() }
        // The flag is set by the window, so it has to be re-applied when the activity comes back.
        applyKeepScreenOn(KoveState.mirroring.value)
        // The phone screen is on and the map is in front: the phone owns the camera, and
        // adopts the framing the TFT had while the phone slept.
        CameraMirror.onPhoneResume()
        // The map is the screen the rider sees: its chips and tiles are the ring.
        RemoteUiFocus.activeOwner.value = "map"
        // `● doble` on the map: the arrow atrás closes one level of this screen. The layers
        // panel first, then the whole POI UI (the same shared Flows the TFT draws, see
        // [KoveState.escapePanels]), and at the root the map preview goes back to the menu, which
        // is the arrow the rider would tap with a finger.
        RemoteUiFocus.registerEscape("map") {
            if (KoveState.escapePanels("el mando en el mapa")) true
            else {
                KoveLog.add("mando", "escape: el mapa vuelve al menú")
                finish()
                true
            }
        }
    }

    override fun onPause() {
        navStep("onPause") { navView?.onPause() }
        super.onPause()
        // The phone sleeps (screen off, in a pocket): the panel drives its own camera, and
        // the handlebar keys act on it.
        CameraMirror.onPhonePause()
    }

    /**
     * ◀ ▶ ● ▲▼ of the QXS-001 on the map screen. The map screen is its own activity
     * ([MapPreviewActivity]), so it needs its own door: measured on the phone, the focused
     * window is the only thing that gets the media keys, and here the focused window is the
     * SDK `NavigationView` under the Compose overlay, so without this the press is answered
     * by the map (or by whatever MIUI floaty is on top) and the focus ring in
     * [RemoteUiFocus] never moves.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (RemoteControlManager.windowKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        navStep("onStop") { navView?.onStop() }
        // The map is not the visible window any more: the flag of this window stops counting, so
        // the phone can sleep. The mirror keeps running in the pocket, and the panel is the
        // window the handlebar drives (see [CameraMirror.onPhonePause]).
        // The screen the rider was looking at is covered, so its doors go out: the map cannot
        // close a panel the rider is not looking at, and its controls leave the ring, so `●`
        // cannot press a chip that is behind.
        RemoteUiFocus.unregisterEscape("map")
        RemoteUiFocus.dropOwner("map")
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        navStep("onSaveInstanceState") { navView?.onSaveInstanceState(outState) }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        navStep("onDestroy") { navView?.onDestroy() }
        // The listener belongs to the SDK's own provider: leaving it subscribed keeps
        // a dead activity in the location callbacks.
        runCatching {
            KoveRuntime.nav?.roadSnapped?.removeLocationListener(snappedListener)
        }
        // el vigilante del layout del SDK muere con la ventana: un listener sobre un `NavigationView`
        // destruido mediría cartas que ya no están en pantalla
        unwireSdkBandWatcher()
        navView = null
        mapRef = null
        overlay = null
        // The mirror cannot push a dead map: the phone map reference goes with the activity.
        CameraMirror.detachPhone()
        super.onDestroy()
    }
}
