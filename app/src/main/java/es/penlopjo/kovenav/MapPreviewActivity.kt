package es.penlopjo.kovenav

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.location.Geocoder
import android.os.Bundle
import android.os.PowerManager
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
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
import es.penlopjo.kovenav.core.FollowPause
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OsmSimState
import es.penlopjo.kovenav.core.escapePanels
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RadarWatch
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.mirror.MapRouteOverlay
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.nav.OsmRouter
import es.penlopjo.kovenav.ui.PhoneMapScreen
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.coordPin
import es.penlopjo.kovenav.ui.isManualPin
import androidx.compose.ui.graphics.toArgb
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

    /** El último pedido de encuadre **aplicado** (el contador de `routesFrame`): un pedido se
     *  consume sólo cuando tiene mapa donde aplicarse; si la track se importó con el mapa cerrado
     *  (campo 2026-12-28), el pedido queda pendiente hasta que la actividad tenga overlay. */
    internal var appliedFrame = 0

    /** Aplica un pedido de encuadre; devuelve **false** si todavía no hay mapa donde aplicarlo
     *  (así el pedido no se consume y se reintenta cuando el overlay nazca). */
    internal fun applyFrame(reason: String): Boolean {
        // Línea de diagnóstico de campo: quién pidió el encuadre y con qué había cuando llegó.
        KoveLog.add(
            "map",
            "encuadre: «$reason» (nav=${KoveState.navRunning.value}, overlay=${overlay != null})",
        )
        if (KoveState.navRunning.value) {
            overview()
            return true
        }
        val ov = overlay ?: return false
        // La razón manda: una track importada encuadra sus tracks, el resto encuadra la ruta.
        if (reason.startsWith("track ")) ov.frameTracks() else ov.frameNow()
        return true
    }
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
        // radar distances all agree on one position. La carrera simulada manda (banco sin
        // moto): un fix pegado a la carretera real no pisa el punto del router que escribe
        // el vigía, o la carta y la TFT bailan entre los dos (campo 2026-12-29).
        if (!OsmSimState.running.value) KoveState.position.value = ll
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

        setMapContent()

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
                // Con el pan pausado (`FollowPause`, puerta del rider 2026-12-30) el lazo no
                // re-centra: el mapa se queda donde el dedo lo dejó y la flecha con él; el
                // botón de centrado rearma y el siguiente tick vuelve a la bici.
                if (KoveState.osmRiding.value && g != null && !FollowPause.paused.value) {
                    KoveState.position.value?.let { osmCam(g, it.latitude, it.longitude) }
                }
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
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                KoveState.routesFrame.collect { (n, reason) ->
                    // La razón manda: una track importada encuadra sus tracks (`frameTracks`),
                    // el resto encuadra la ruta. El pedido sólo se consume si `applyFrame` tuvo
                    // mapa donde aplicarlo (el mapa cerrado deja el pedido pendiente).
                    if (n > appliedFrame && applyFrame(reason)) appliedFrame = n
                }
            }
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
        // `● doble` on the map and the Android arrow atrás are the same door (the `BackHandler` of
        // `ui/RemoteUiCompose.kt` runs this ladder): the arrow atrás closes one level of this screen.
        // The layers panel first, then the whole POI UI (the same shared Flows the TFT draws, see
        // [KoveState.escapePanels]), and at the root the map preview goes back to the menu, which
        // is the arrow the rider would tap with a finger (the app stays alive: the menu is behind).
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
        // The map's doors (ring + back) go out only when the screen is on: another app covers the
        // map and `●` must not press a chip behind it. With the screen off they stay alive — the
        // rider drives the QXS remote from the pocket and the focus is the ring's memory (field
        // 2026-12-09: the remote died on the map with the screen off; the menu was fixed in
        // a8f4614, the map follows the same recipe through [RemoteUiFocus.releaseScreenOnStop]).
        val screenOn = (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
        if (!RemoteUiFocus.releaseScreenOnStop("map", screenOn)) {
            KoveLog.add("mando", "pantalla apagada: el anillo del mapa y el atras (● doble) siguen vivos: el mando responde y el foco se guarda")
        }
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
