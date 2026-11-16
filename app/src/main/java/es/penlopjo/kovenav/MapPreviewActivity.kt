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
        navStep("tripProgress") { nv.setTripProgressBarEnabled(true) }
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
                    // `✥`: la puerta del mapa con guantes. El paneo is the mode the TFT shares
                    // (`RemoteControlManager.Mode.MAP_PAN`), and `●` in paneo adds the centre of the
                    // camera (`RemoteControlManager.addCentre`). The press only **enters** the mode:
                    // the mode, the log and the pref (`MainActivity.KEY_MODE`, written through the
                    // door `RemoteControlManager.modePersist`) live in the manager, so the phone
                    // screen and the panel of the bike read one only state.
                    onPanMode = { RemoteControlManager.enterPanMode() },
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
