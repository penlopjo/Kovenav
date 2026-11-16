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
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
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
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RadarWatch
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.mirror.MapRouteOverlay
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.ui.PhoneMapScreen
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.RemoteUiScreen
import es.penlopjo.kovenav.ui.coordPin
import es.penlopjo.kovenav.ui.isManualPin
import es.penlopjo.kovenav.ui.theme.KoveNavTheme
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

    private var navView: NavigationView? = null
    private var mapRef: GoogleMap? = null
    private var overlay: MapRouteOverlay? = null
    private var lastLoc: LatLng? = null
    private var centered = false
    private var snappedLogged = false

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
    private val sysBar = Rect()

    /**
     * The position the Navigation SDK reports **on the road** (the blue dot Google
     * Maps uses). It replaces the raw GPS as the map's own position: the search bias
     * and the recenter button use it, so a rider in a side street gets results and
     * recentering from the road they are on, not from a GPS point inside a building.
     */
    private val snappedListener = RoadSnappedLocationProvider.LocationListener { loc ->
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
    private val voiceLauncher = registerForActivityResult(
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
        navStep("tripProgress") { nv.setTripProgressBarEnabled(true) }
        navStep("speedometer") { nv.setSpeedometerEnabled(true) }
        navStep("speedLimit") { nv.setSpeedLimitIconEnabled(true) }
        navStep("recenter") { nv.setRecenterButtonEnabled(true) }
        navStep("trafficCards") { nv.setTrafficIncidentCardsEnabled(true) }
        navStep("trafficPrompts") { nv.setTrafficPromptsEnabled(true) }
        navStep("reportIncident") { nv.setReportIncidentButtonEnabled(true) }
        // The Google Maps speedometer: a white circle with black digits, and Google
        // red when the rider is over the limit (the SDK's MAJOR alert severity). In
        // the night map it is the dark pill with white digits, same red for over.
        // The parameter order is: bg day/minor, bg night/minor, text day/minor, text
        // night/minor, then the same four for the over-limit (major) severity.
        navStep("speedometerStyle") {
            nv.setSpeedometerUiOptions(
                SpeedometerUiOptions(
                    0xFFFFFFFF.toInt(), // day, normal: white
                    0xFF303134.toInt(), // night, normal: dark pill
                    0xFF202124.toInt(), // day, normal: near-black digits
                    0xFFE8EAED.toInt(), // night, normal: white digits
                    0xFFEA4335.toInt(), // day, over limit: Google red
                    0xFFC5221F.toInt(), // night, over limit: darker red
                    0xFFFFFFFF.toInt(), // day, over limit: white digits
                    0xFFFFFFFF.toInt(), // night, over limit: white digits
                ),
            )
        }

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
                        val next = KoveRuntime.route.value - p
                        KoveRuntime.route.value = next
                        RouteStore.save(this, next)
                        // A stop removed changes the trip: the km/minutes in the variants list
                        // were measured on the old waypoints, so the list goes with them.
                        KoveRuntime.nav?.invalidateVariants()
                    },
                    // `▲`/`▼` in the card: the stop swaps with its neighbour, so the
                    // rider can put a stop back in the road order (or change the
                    // destination) without emptying the card. The corridor search follows
                    // the new order by itself, because it is driven by the route Flow.
                    onMove = { p, delta -> moveWaypoint(p, delta) },
                    onClearRoute = {
                        KoveRuntime.route.value = emptyList()
                        RouteStore.save(this, emptyList())
                        KoveRuntime.nav?.invalidateVariants()
                    },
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
                    // The routing chips are applied on the `RoutingOptions` of
                    // `setDestinations`, so a change recomputes the route that is being
                    // guided (and is a no-op with no route on screen).
                    onMoto = { on ->
                        KoveState.motoRouting.value = on
                        prefs().edit().putBoolean(MainActivity.KEY_MOTO, on).apply()
                        KoveLog.add("map", "routing ${if (on) "moto (TWO_WHEELER)" else "coche (DRIVING)"}")
                        startGuidance()
                    },
                    onNoHighways = { on ->
                        KoveState.avoidHighways.value = on
                        prefs().edit().putBoolean(MainActivity.KEY_NO_HIGHWAYS, on).apply()
                        KoveLog.add("map", "autovías ${if (on) "evitadas" else "permitidas"}")
                        startGuidance()
                    },
                    onNoTolls = { on ->
                        KoveState.avoidTolls.value = on
                        prefs().edit().putBoolean(MainActivity.KEY_NO_TOLL, on).apply()
                        KoveLog.add("map", "peajes ${if (on) "evitados" else "permitidos"}")
                        startGuidance()
                    },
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
                    // chip only flips the switch; the radars of the corridor come from the
                    // census in the APK, searched on the route polyline. The card, the list
                    // and the census line are collected by the screen itself (Flows).
                    onRadarWatch = { on ->
                        KoveState.radarWatchOn.value = on
                        prefs().edit().putBoolean(MainActivity.KEY_RADAR_WATCH, on).apply()
                        KoveLog.add("radar", "vigilancia ${if (on) "on" else "off"}")
                    },
                    onUpdateCensus = {
                        RadarStore.refreshDaily(this, force = true)
                        KoveLog.add("radar", "pedido de censo: Overpass en background")
                    },
                    // `Calcular` in the card / the layers panel: the SDK is asked for the
                    // routes of the stops **on the card right now**, with the three knobs,
                    // one computation at a time. The rows land in the card and in the layers
                    // panel as each route answers, because the list is a Flow.
                    onCalcVariants = { KoveRuntime.nav?.sweepVariants(destinationsOf(KoveRuntime.route.value)) },
                    // A row pressed: the chips move to the knobs that route was computed with
                    // (persisted, as the chips are), and the trip is re-routed with them.
                    onPickVariant = { v ->
                        prefs().edit()
                            .putBoolean(MainActivity.KEY_MOTO, v.flags.twoWheeler)
                            .putBoolean(MainActivity.KEY_NO_HIGHWAYS, v.flags.avoidHighways)
                            .putBoolean(MainActivity.KEY_NO_TOLL, v.flags.avoidTolls)
                            .apply()
                        KoveRuntime.nav?.applyVariant(v)
                    },
                    // The SDK's own switch: `SHOW_ALL` paints Google Maps' gray alternate
                    // lines on the map. It lives in the `RoutingOptions` of
                    // `setDestinations`, so a route that is being guided is recomputed for
                    // the switch to take effect (a no-op with no route on screen).
                    onShowAlt = { on ->
                        KoveState.showAltRoutes.value = on
                        prefs().edit().putBoolean(MainActivity.KEY_SHOW_ALT, on).apply()
                        KoveLog.add("ruta", "líneas alternativas ${if (on) "encendidas" else "apagadas"}")
                        if (KoveState.navRunning.value) startGuidance()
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
        // The census state is collected by the UI; launching the daily refresh here
        // covers the case where the app was started before the network came up.
        lifecycleScope.launch {
            RadarStore.census.collect { KoveLog.add("radar", it) }
        }
        KoveLog.add("map", "preview con NavigationView (UI de navegación del SDK)")
    }

    /** The corridor search with the current route and the ticked categories. */
    private fun refreshRoadPois() {
        val cats = KoveRuntime.roadPoiCats.value
        val search = KoveRuntime.search
        val pts = routePoints()
        // The radar tick is answered by the census, not by Places: the corridor is the
        // same polyline, so the radar list follows the route in the same beat.
        if (cats.contains("radar")) {
            RadarStore.refresh(this, pts) { list ->
                KoveRuntime.radars.value = list
                RadarWatch.setRoute(pts, list)
            }
        } else {
            KoveRuntime.radars.value = emptyList()
            RadarWatch.setRoute(pts, emptyList())
        }
        if (cats.filter { it != "radar" }.isEmpty() || search == null) {
            KoveRuntime.roadPois.value = emptyList()
            return
        }
        // The circles are centred on the rider's own position, which is what makes the
        // closest POI part of the answer. With no route the rider is the whole corridor,
        // and the list is `cerca de mí` (Google Maps), not an empty card.
        val me = lastLoc?.let { it.latitude to it.longitude }
        poiCenter = me
        RoadPois.refresh(pts, cats, me, search) { list -> KoveRuntime.roadPois.value = list }
    }

    /** The centre the last corridor search was run on. */
    private var poiCenter: Pair<Double, Double>? = null

    /** The route as ordered `(lat,lng)` pairs. A waypoint whose coordinate is still
     *  unknown cannot take part in the corridor, so it is skipped: the corridor is then
     *  the line the map overlay draws, which is what the rider sees. */
    private fun routePoints(): List<Pair<Double, Double>> =
        KoveRuntime.route.value.mapNotNull { p -> RouteStore.coords.value[p.placeId] }

    /**
     * A POI of the corridor is inserted at the km it sits at, between the waypoints that
     * bracket it, so `＋` on a gas station at km 40 makes it stop 2 of 4, not the last.
     * The insertion index is read on the points with known coordinates; a waypoint whose
     * coordinate is missing moves the index by one, which is the price of a route that
     * is only half resolved after a process kill.
     */
    private fun insertPoiInRoute(poi: RoadPoi) {
        val r = KoveRuntime.route.value
        val pts = routePoints()
        RouteStore.rememberCoord(poi.placeId, poi.lat, poi.lng)
        val p = Prediction(
            placeId = poi.placeId,
            primary = "${poi.icon} ${poi.name}",
            // The two numbers the rider read in the POI row, kept in the waypoint: how far
            // it is from them, and the km of the route where `＋` has dropped it.
            secondary = "${RoadPois.distLabel(poi.distRiderM)} a mí · km ${"%.1f".format(poi.kmAlong)} del camino",
        )
        if (pts.isEmpty()) {
            val next = RouteStore.appendUnique(r, p)
            if (next === r) {
                KoveLog.add("pois", "POI repetido: '${poi.name}' ya es el último, no se añade")
                return
            }
            KoveRuntime.route.value = next
            RouteStore.save(this, next)
            KoveRuntime.nav?.invalidateVariants()
            KoveLog.add("pois", "POI añadido al final (la ruta no tiene coordenadas): ${poi.name}")
            return
        }
        val cum = RoadPois.cumulative(pts)
        val idx = cum.indexOfFirst { it > poi.kmAlong }.takeIf { it >= 0 } ?: r.size
        val next = RouteStore.insertUnique(r, p, idx)
        if (next === r) {
            KoveLog.add(
                "pois",
                "POI repetido: '${poi.name}' ya está en el km ${"%.1f".format(poi.kmAlong)}, no se añade",
            )
            return
        }
        KoveRuntime.route.value = next
        RouteStore.save(this, next)
        KoveRuntime.nav?.invalidateVariants()
        KoveLog.add("pois", "POI en el km ${"%.1f".format(poi.kmAlong)} → posición ${idx + 1}: ${poi.name}")
    }

    /**
     * `＋` on a **search result**: the stop goes **into** the route at the km it projects to
     * on the corridor, the same rule as `＋` on a corridor POI ([insertPoiInRoute]), and the
     * guided route is recomputed (`startGuidance`): a stop in the middle of a ride only
     * exists for the SDK once `setDestinations` sees it, so the SDK line, the voice card and
     * the Kove HUD (NAVI JSON) restart on the new route. **Physical test required on the
     * bike**: the re-route re-announces the turn card while the rider is moving.
     *
     * A Places autocomplete result has **no coordinates** until `FetchPlace` answers, and a
     * stop without coordinates cannot be projected on the corridor: it is appended at the
     * end, its coordinates are fetched, and the log names the case (the rider reads in the
     * log why a station 2 km ahead landed at the end of the route).
     */
    private fun insertStopInRoute(p: Prediction) {
        val r = KoveRuntime.route.value
        val pts = routePoints()
        val coord = RouteStore.coords.value[p.placeId]
        if (coord == null || pts.size < 2) {
            val before = r.size
            addToRoute(p)
            if (KoveRuntime.route.value.size == before) return
            KoveLog.add("ruta", "'${p.primary}' no tiene coordenadas: se añade al final de la ruta")
            if (KoveState.navRunning.value) startGuidance()
            return
        }
        val (kmAlong, offKm) = RoadPois.project(pts, coord.first, coord.second)
        val cum = RoadPois.cumulative(pts)
        val idx = cum.indexOfFirst { it > kmAlong }.takeIf { it >= 0 } ?: r.size
        val next = RouteStore.insertUnique(r, p, idx)
        if (next === r) {
            KoveLog.add("ruta", "'${p.primary}' ya está en el km ${"%.1f".format(kmAlong)}, no se añade")
            return
        }
        KoveRuntime.route.value = next
        RouteStore.save(this, next)
        KoveRuntime.nav?.invalidateVariants()
        KoveLog.add(
            "ruta",
            "parada en el km ${"%.1f".format(kmAlong)} (${RoadPois.distLabel((offKm * 1000).toInt())} de la carretera) → posición ${idx + 1}: ${p.primary}",
        )
        // The guided route must see the new stop: `setDestinations` with the card as it is.
        if (KoveState.navRunning.value) startGuidance()
    }

    /** `▲`/`▼` from the route card: the stop swaps with its neighbour. The corridor POI
     *  and radar search re-runs on the new polyline, because it is driven by the route Flow. */
    private fun moveWaypoint(p: Prediction, delta: Int) {
        val cur = KoveRuntime.route.value
        val next = RouteStore.move(cur, p, delta)
        if (next === cur) return
        KoveRuntime.route.value = next
        RouteStore.save(this, next)
        // Reordering moves a stop to another km of the corridor: the variants were
        // computed on the old order, so their numbers are no longer this route's.
        KoveRuntime.nav?.invalidateVariants()
        KoveLog.add("route", "'${p.primary}' → posición ${next.indexOf(p) + 1}")
    }

    /** Google Maps' compass button: the camera goes back to north-up and flat, keeping
     *  the centre it is on (the SDK's recenter button does the same with the bearing). */
    private fun northUp() {
        val m = mapRef ?: return
        runCatching {
            val cp = m.cameraPosition
            m.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(cp.target)
                        .zoom(cp.zoom)
                        .bearing(0f)
                        .tilt(0f)
                        .build(),
                ),
            )
            KoveLog.add("map", "la cámara vuelve al norte (tenía ${"%.0f".format(cp.bearing)}º, inclinada ${"%.0f".format(cp.tilt)}º)")
        }.onFailure { e -> KoveLog.add("map", "norte rechazado: ${e.message}") }
    }

    /**
     * Google Maps' recenter: the camera goes back to the rider at the riding zoom, and the
     * SDK follow is re-armed at that zoom, so the map keeps following the rider after the
     * press instead of staying parked on the point. The handlebar ENTER does the same
     * through [CameraMirror.phoneCenter].
     */
    private fun recenter() {
        val pos = KoveState.position.value ?: run {
            KoveLog.add("map", "centrar sin posición: el GPS aún no ha llegado")
            return
        }
        val m = mapRef ?: return
        runCatching {
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(pos, CameraMirror.CENTER_ZOOM))
            m.followMyLocation(
                GoogleMap.CameraPerspective.TILTED,
                FollowMyLocationOptions(CameraMirror.CENTER_ZOOM),
            )
            KoveLog.add("map", "centrado en el rider (zoom ${CameraMirror.CENTER_ZOOM})")
        }.onFailure { e -> KoveLog.add("map", "centrar rechazado: ${e.message}") }
    }

    /** Google Maps' `+` and `−`: one zoom step, animated, guarded at the map limits. */
    private fun zoom(zoomIn: Boolean) {
        val m = mapRef ?: return
        val update = if (zoomIn) CameraUpdateFactory.zoomIn() else CameraUpdateFactory.zoomOut()
        runCatching {
            m.animateCamera(update)
            // The zoom the camera is at now is not known until the animation ends, so
            // the step is logged as it is asked for: a zoom that never moves reads as
            // a bug in the log, and this line says which way it was pushed.
            KoveLog.add("map", "zoom ${if (zoomIn) "más" else "menos"} desde ${"%.1f".format(m.cameraPosition.zoom)}")
        }.onFailure { e -> KoveLog.add("map", "zoom rechazado: ${e.message}") }
    }

    /**
     * The phone side of the camera mirror (see [CameraMirror]).
     *
     * The phone keeps the **SDK** follow camera: it is the screen the rider touches, and
     * Google Maps' own pause-on-pan is what publishes the manual moves. Every camera move
     * of the phone is published at ~10 Hz, and the idle listener publishes the final
     * camera of a fling, which the 10 Hz gate would drop (the panel stayed a step behind
     * the phone after every gesture).
     */
    private fun wireCameraMirror(map: GoogleMap) {
        CameraMirror.attachPhone(map)
        runCatching {
            map.setOnCameraMoveListener { CameraMirror.publishPhone(CameraMirror.snapOf(map), false) }
            map.setOnCameraIdleListener { CameraMirror.publishPhone(CameraMirror.snapOf(map), true) }
        }.onFailure { e -> KoveLog.add("espejo", "listeners de cámara del móvil rechazados: ${e.message}") }
    }

    /** UI settings + layers + camera follow, all guarded (the SDK throws on some calls). */
    private fun configureMap(map: GoogleMap) {
        mapRef = map
        // Google Maps shows buildings in 3D when tilted; the controls are Google's:
        // pinch zoom + rotate + tilt gestures, no zoom buttons, no map toolbar, no
        // my-location button (the NavView recenter button replaces it).
        // The **compass is off**: the phone's `N` tile in the right column is the north
        // control the rider reaches with the thumb (`northUp()` fixes bearing and tilt
        // and writes the press in the log), and the SDK compass sat at top-right
        // (measured: x 305–369 dp, y 187–251 dp), **inside** the area the layers panel
        // takes when `🗺` opens, so opening the panel covered the compass and its tap
        // went to the panel. `TftWindow` already turns the compass off for the panel.
        runCatching {
            map.uiSettings.apply {
                isCompassEnabled = false
                isZoomControlsEnabled = false
                isMyLocationButtonEnabled = false
                isMapToolbarEnabled = false
                isTiltGesturesEnabled = true
                isRotateGesturesEnabled = true
                isScrollGesturesEnabledDuringRotateOrZoom = true
            }
            map.isIndoorEnabled = false
            map.isBuildingsEnabled = true
            map.setMapType(KoveState.mapType.value)
            map.isTrafficEnabled = KoveState.trafficEnabled.value
        }.onFailure { e -> KoveLog.add("map", "ajustes del mapa rechazados: ${e.message}") }

        // The cards at the bottom and the pill at the top take space: the camera
        // keeps the blue dot inside what the rider can see, and the system bars add
        // their height on top of that space (`applyMapPadding` is also called on every
        // insets dispatch, so a bar that changes mid-ride is followed).
        applyMapPadding()

        enableMyLocation(map)

        wireSnapped()
        overlay = MapRouteOverlay(map)
        wireLongPress(map)
        drawRoute()
        wireCameraMirror(map)

        // Waypoints added/removed (phone panel or map taps) redraw the line, and the
        // phone/night/traffic switches move the map: all Flows, no polling.
        lifecycleScope.launch {
            combine(KoveRuntime.route, RouteStore.coords) { route, _ -> route }
                .collect { drawRoute(it) }
        }
        lifecycleScope.launch {
            KoveState.mapType.collectLatest { t -> runCatching { map.setMapType(t) } }
        }
        lifecycleScope.launch {
            KoveState.trafficEnabled.collectLatest { on -> runCatching { map.isTrafficEnabled = on } }
        }
        // The gray trail the rider has driven, from the 1 Hz feed.
        lifecycleScope.launch {
            KoveState.traveledRoute.collectLatest { pts -> overlay?.paintTraveled(pts) }
        }
        // The radars of the corridor as pins: the census is searched on the route polyline,
        // and the pins are painted in planning (the SDK owns the map while guiding, and the
        // radar ahead lives in the card, see [RadarWatch]).
        lifecycleScope.launch {
            KoveRuntime.radars.collectLatest { list -> overlay?.paintRadars(list) }
        }
        lifecycleScope.launch {
            KoveState.nightMode.collectLatest { on ->
                navStep("forceNightMode") {
                    navView?.setForceNightMode(if (on) ForceNightMode.FORCE_NIGHT else ForceNightMode.FORCE_DAY)
                }
            }
        }
        // Guidance owns the route line: the manual overlay steps aside, so the SDK's
        // road-following blue line is what the rider sees.
        lifecycleScope.launch {
            KoveState.navRunning.collectLatest { running ->
                if (running) overlay?.releaseForGuidance() else drawRoute()
            }
        }
    }

    /**
     * The map camera padding: the room the SDK's cards take (the turn header at the
     * top, the ETA card + footer at the bottom), plus the height of the system bars.
     * `GoogleMap.setPadding` moves the camera target and the SDK's anchored UI, so
     * the blue dot is never left under the notifications zone or the nav bar.
     */
    private fun applyMapPadding() {
        val m = mapRef ?: return
        val d = resources.displayMetrics.density
        runCatching {
            m.setPadding(
                sysBar.left,
                (64 * d).toInt() + sysBar.top,
                sysBar.right,
                (168 * d).toInt() + sysBar.bottom,
            )
        }.onFailure { e -> KoveLog.add("map", "padding del mapa rechazado: ${e.message}") }
    }

    /** Blue dot + the follow camera, both guarded (permission + navigator). */
    private fun enableMyLocation(map: GoogleMap) {
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_COARSE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            KoveLog.add("map", "sin permiso de ubicación: el preview no muestra tu posición")
            return
        }
        runCatching { map.isMyLocationEnabled = true }
            .onFailure { e -> KoveLog.add("map", "capa de ubicación denegada: ${e.message}") }

        // `getMyLocation()` NPEs inside the SDK when no fix is known yet
        // (`Location.set(null)`), so every read is guarded, and the camera centres on
        // the first fix from the location listener.
        runCatching {
            val loc = map.myLocation
            if (loc != null) lastLoc = LatLng(loc.latitude, loc.longitude)
        }
        runCatching {
            map.setOnMyLocationChangeListener { loc ->
                if (loc != null) {
                    lastLoc = LatLng(loc.latitude, loc.longitude)
                    if (!centered) {
                        centered = true
                        runCatching {
                            map.animateCamera(
                                CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 16f),
                            )
                        }
                    }
                }
            }
        }
        // The follow camera needs the Navigator (the SDK throws otherwise), so it
        // goes through the same ready callback the TFT panel uses.
        KoveRuntime.nav?.onNavigatorReady {
            runCatching {
                map.followMyLocation(
                    GoogleMap.CameraPerspective.TILTED,
                    FollowMyLocationOptions(16f),
                )
            }.onSuccess { KoveLog.add("map", "el mapa sigue al usuario (punto azul + cámara)") }
                .onFailure { e -> KoveLog.add("map", "followMyLocation rechazado: ${e.message}") }
        }
    }

    /** Subscribes to the SDK's road-snapped position (guarded, the SDK throws without a navigator). */
    private fun wireSnapped() {
        val provider = KoveRuntime.nav?.roadSnapped
        if (provider == null) {
            KoveLog.add("map", "sin proveedor road-snapped: el preview usa el GPS raw")
            return
        }
        runCatching { provider.addLocationListener(snappedListener) }
            .onSuccess { KoveLog.add("map", "el preview escucha la posición pegada a la carretera") }
            .onFailure { e -> KoveLog.add("map", "addLocationListener(road-snapped) rechazado: ${e.message}") }
    }

    /** The route card → SDK destinations: Places places go by place id (the SDK resolves
     *  them on the road), a map pin carries its own coordinates. */
    private fun destinationsOf(route: List<Prediction>) = route.map {
        NavDestination(
            title = it.primary,
            placeId = if (it.isManualPin()) null else it.placeId,
            latLng = it.coordPin(),
        )
    }

    /** `Seguir ruta` from the route card: the SDK paints the route over the roads. */
    private fun startGuidance() {
        val route = KoveRuntime.route.value
        if (route.isEmpty()) return
        KoveRuntime.nav?.navigate(destinationsOf(route), simulate = false, speedKmh = 60f)
        KoveLog.add("map", "guiando ${route.size} waypoint(s) desde el preview")
    }

    /** `Ver ruta`: frame the whole route when planning, the SDK overview when guiding. */
    private fun overview() {
        if (KoveState.navRunning.value) {
            navStep("showRouteOverview") { navView?.showRouteOverview() }
        } else {
            overlay?.frameNow()
        }
    }

    /** A place picked from the results / the map goes into the route (last = destination).
     *  Two identical stops **next to each other** are refused: pressing the same result
     *  twice with gloves adds one stop, not a duplicate that doubles the route and sends
     *  the rider back to the same place. */
    private fun addToRoute(p: Prediction) {
        val cur = KoveRuntime.route.value
        val next = RouteStore.appendUnique(cur, p)
        if (next === cur) {
            KoveLog.add("map", "waypoint repetido: '${p.primary}' ya es el último, no se añade")
            return
        }
        KoveRuntime.route.value = next
        RouteStore.save(this, next)
        KoveRuntime.nav?.invalidateVariants()
        // A map-dropped pin already has its coordinates; FetchPlace would fail on the
        // synthetic place id, so it is skipped.
        if (p.isManualPin()) {
            KoveLog.add("map", "pin del mapa con coordenadas propias: ${p.primary}")
            return
        }
        KoveRuntime.search?.placeCoord(p.placeId) { lat, lng ->
            RouteStore.save(this, KoveRuntime.route.value)
            runCatching {
                mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lng), 16f))
            }
        }
        KoveLog.add("map", "waypoint añadido: ${p.primary}")
    }

    /**
     * The Google Maps drop-a-pin: a long press on the map adds that point as a stop.
     * The address comes from the reverse geocoder in the background, so the pin gets
     * a readable name (the rider can rename it in the phone panel later).
     */
    private fun wireLongPress(map: GoogleMap) {
        runCatching {
            map.setOnMapLongClickListener { ll ->
                val id = "coord:${ll.latitude},${ll.longitude}"
                val p = Prediction(
                    placeId = id,
                    primary = "Punto en el mapa",
                    secondary = "%.5f, %.5f".format(ll.latitude, ll.longitude),
                )
                RouteStore.rememberCoord(id, ll.latitude, ll.longitude)
                addToRoute(p)
                KoveLog.add("map", "pin por pulsación larga: ${p.secondary}")
                lifecycleScope.launch(Dispatchers.IO) {
                    val name = runCatching {
                        Geocoder(this@MapPreviewActivity, Locale("es"))
                            .getFromLocation(ll.latitude, ll.longitude, 1)
                            ?.firstOrNull()
                            ?.let { a ->
                                (0..a.maxAddressLineIndex.coerceAtMost(1))
                                    .joinToString(", ") { i -> a.getAddressLine(i) }
                            }
                    }.getOrNull()
                    if (!name.isNullOrBlank()) {
                        val next = KoveRuntime.route.value.map {
                            if (it.placeId == id) it.copy(primary = name) else it
                        }
                        KoveRuntime.route.value = next
                        RouteStore.save(this@MapPreviewActivity, next)
                        KoveLog.add("map", "el pin se nombra: $name")
                    }
                }
            }
        }.onFailure { e -> KoveLog.add("map", "pulsación larga rechazada: ${e.message}") }
    }

    private fun applyMapType(type: Int) {
        KoveState.mapType.value = type
        prefs().edit().putInt(MainActivity.KEY_MAP_TYPE, type).apply()
        KoveLog.add("map", "tipo de mapa: ${labelOf(type)}")
    }

    private fun labelOf(type: Int) = when (type) {
        GoogleMap.MAP_TYPE_TERRAIN -> "Relieve"
        GoogleMap.MAP_TYPE_SATELLITE -> "Foto"
        GoogleMap.MAP_TYPE_HYBRID -> "Mixto"
        else -> "Mapa"
    }

    private fun launchVoice() {
        try {
            voiceLauncher.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                    )
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, "Di el destino"),
            )
        } catch (e: Exception) {
            KoveLog.add("voz", "el teléfono no tiene reconocimiento de voz: ${e.message}")
        }
    }

    private fun prefs() = PreferenceManager.getDefaultSharedPreferences(this)

    /** One SDK transition, recorded instead of crashing the process. */
    private fun navStep(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            KoveLog.add("map", "$name rechazado por el SDK: ${e.message}")
        }
    }

    /** Waypoints with known coordinates, in order, as line + numbered pins. */
    private fun drawRoute(route: List<Prediction> = KoveRuntime.route.value) {
        val o = overlay ?: return
        val labelled = route.filter { RouteStore.coords.value[it.placeId] != null }
        val pts = labelled.map { RouteStore.coords.value[it.placeId]!! }
        if (pts.isEmpty()) {
            KoveLog.add("map", "la ruta del preview aún no tiene coordenadas (${route.size} waypoint(s))")
            return
        }
        o.draw(pts, labelled.map { it.primary })
    }

    override fun onStart() {
        super.onStart()
        navStep("onStart") { navView?.onStart() }
    }

    override fun onResume() {
        super.onResume()
        navStep("onResume") { navView?.onResume() }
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
        navView = null
        mapRef = null
        overlay = null
        // The mirror cannot push a dead map: the phone map reference goes with the activity.
        CameraMirror.detachPhone()
        super.onDestroy()
    }
}
