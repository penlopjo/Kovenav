package es.penlopjo.kovenav.mirror

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import android.location.Location
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationListener
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.CamSnap
import es.penlopjo.kovenav.core.MapCentre
import com.google.android.libraries.navigation.ForceNightMode
import com.google.android.libraries.navigation.NavigationView
import com.google.android.libraries.navigation.StylingOptions
import com.google.android.libraries.navigation.SpeedometerUiOptions
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RouteDraw
import es.penlopjo.kovenav.core.RouteDrawAction
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.ui.Prediction
import androidx.compose.ui.graphics.toArgb
import es.penlopjo.kovenav.ui.theme.kovePalInt
import es.penlopjo.kovenav.ui.theme.RouteYellow
import es.penlopjo.kovenav.ui.theme.TrailBrown
import es.penlopjo.kovenav.ui.theme.CartBrownDark
import es.penlopjo.kovenav.ui.theme.CartYellow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The navigation panel shown on the Kove TFT: a window on the virtual display the app
 * owns.
 *
 * Two paths are closed for a normal app, both recorded in the app log on a Xiaomi
 * with Android 16:
 * - launching an activity on the display → "Permission Denial … launchDisplayId=91"
 *   (`setLaunchDisplayId` is privileged);
 * - `Presentation` → its window context is `TYPE_APPLICATION_SECURE` (2037), and
 *   `show()` threw "Window type mismatch … 2037 vs 2038".
 *
 * The framework error tells the way out: a window context of 2038
 * (`TYPE_APPLICATION_OVERLAY`), which a normal app can use once the rider grants
 * "display over other apps" (`SYSTEM_ALERT_WINDOW`). `WindowManager` from that window
 * context manages the token, so the window lands on the TFT display.
 *
 * The window is exactly the panel size (600x1024) so the H.264 encoder streams the
 * native resolution; the map is padded at the bottom for the Kove's own turn arrow +
 * distance HUD, painted over the video.
 *
 * The panel is the [CameraMirror.PanelMirror]: it applies the phone camera when the
 * phone owns it, and paints its own follow camera when the phone sleeps. It does **not**
 * use the SDK `followMyLocation`: that camera re-centres at 1 Hz and fights the
 * mirrored moves at 10 Hz, so the panel camera oscillated between the rider and the
 * phone. The padding the Kove HUD needs stays in force for both.
 *
 * **The panel is owned by the mirroring service, not by an Activity.** The field log
 * proved why: with the panel hosted by `TftActivity` (`singleInstance` +
 * `excludeFromRecents` + its own task affinity), the system destroyed the shell a few
 * seconds after the rider went back to the phone UI — `shell onStop` at 22:19:14,
 * `ventana del mapa cerrada` at 22:19:15, and from that moment `frames` froze (59) with
 * `bytes=0KB`: a virtual display with no window renders nothing, so the encoder had
 * nothing to stream and the TFT stayed black. An overlay window only needs the process,
 * so the service creates it, drives the NavView transitions and closes it when mirroring
 * stops. There is **no shell Activity**: launching one when the phone joined the hotspot
 * threw a blank page on the phone screen at every connection (the rider saw it instead of
 * the map UI they were using), and the SDK transitions do not need one — `show()` +
 * `start()` + `resume()` from the service are enough.
 *
 * **It is not the awake mirror any more** (measured in the field, 2026-11-19): with the phone awake the
 * display carried this window, not the phone content, so moving the phone map did not move the TFT — the
 * rider's words were *no se actualiza la pantalla del TFT si se modifica la del móvil*. `MirrorService`
 * mirrors the phone screen with `MediaProjection` + `AUTO_MIRROR` awake, and paints the frame with
 * `TftPaintPanel` asleep, so no window is opened. The file stays for the ring keys it carries and as the
 * window machinery; if the field confirms the mirror, this class can go.
 */
class TftWindow(
    base: Context,
    private val display: Display,
    private val scope: CoroutineScope?,
) : CameraMirror.PanelMirror, TftPanelControl {

    /** One window context for the TFT display, type 2038. */
    private val windowContext: Context = base
        .createDisplayContext(display)
        .createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)

    private val navigationView = NavigationView(windowContext)

    /** The planning UI of the panel, as a view tree. It is the control layer of the ring on
     *  the bike screen (see [TftPanelOverlay]). */
    private val panel = TftPanelOverlay(windowContext).apply { wireUi(scope) }

    /** `RemoteUiScreen("tft")`: the panel is the screen whose controls the ring walks when the
     *  phone sleeps, and the ring is painted on its chips while the phone is awake, so the
     *  ring the rider has on the phone map is drawn on the screen of the bike too
     *  (see [TftRemoteUi]). */
    private val ringHost: TftRemoteUi? =
        scope?.let { RemoteUiScreen(RemoteUiFocus.OWNER_TFT, panel, windowContext, it) }

    private val root = FrameLayout(windowContext).apply {
        setBackgroundColor(0xff000000.toInt())
        addView(
            navigationView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        // The phone planning state, drawn on the panel window (see [TftPanelOverlay]): the
        // pill, the results, the route card, the radar card, the progress bar and the layers
        // panel read the **same** Flows the phone reads, and they are built with the **same
        // shapes** the phone cards have (rounded corners, the 1 dp outline, the Google
        // palette, the chip rows), so what the rider does on the phone shows on the screen of
        // the bike as the same dialogs, not as a text dump. Plain views, not Compose: the
        // panel window is not an Activity window, so it has no `ViewTreeLifecycleOwner` in
        // its view tree and a `ComposeView` cannot be composed against it. It is the **top**
        // layer, and the window is never touchable, so the taps stay on the phone; the presses
        // that reach the panel are the ones the QXS-001 ring fires ([TftRemoteUi]). The chip
        // `UI en TFT` of the layers panel closes the **mirrored cards** (pill, chips, results,
        // route card, radar, strip): the tile column and the two panels of the top slot stay on
        // the screen, because `🗺` is the door that reaches the chip back.
        addView(
            panel,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private val windowManager =
        windowContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    /** The display this panel targets, for the service to detect a new mirroring
     *  session (each session creates a new virtual display id). */
    val displayId: Int = display.displayId

    private var created = false
    private var mapRef: GoogleMap? = null
    private var overlay: MapRouteOverlay? = null
    private var arrow: MapPositionArrow? = null
    private var gpsFeed: LocationListener? = null
    private var closed = false
    /**
     * NavigationView lifecycle mirrors the host Activity's: `onCreate` → `onStart` →
     * `onResume` → `onPause` → `onStop` → `onDestroy`, each transition exactly once.
     * `show()` only creates it; the service then drives the rest, so a second
     * `onResume` (the SDK throws `ApiIllegalStateException: NavView.onResume was
     * already called`) is impossible.
     */
    private var started = false
    private var resumed = false

    /**
     * Runs one SDK lifecycle transition, recording a rejection in the log instead of
     * letting it crash the process: the SDK throws `ApiIllegalStateException` from its
     * internal state machine, which a field rider cannot debug with a PC.
     */
    private fun navStep(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            KoveLog.add("TFT", "$name rechazado por el SDK: ${e.message}")
        }
    }

    fun show() {
        val params = LayoutParams(
            MirrorService.TFT_WIDTH,
            MirrorService.TFT_HEIGHT,
            LayoutParams.TYPE_APPLICATION_OVERLAY,
            // `NOT_FOCUSABLE | NOT_TOUCHABLE`: the panel is a window on a display nobody
            // can touch. Without these flags the overlay (the pill, the cards) can take
            // focus, and the map on the panel would eat the taps the rider never makes.
            LayoutParams.FLAG_KEEP_SCREEN_ON or LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT,
        )
        params.gravity = Gravity.TOP or Gravity.START
        // The token is managed by the WindowManager of the window context; `Context`
        // does not expose getWindowToken to apps.
        windowManager.addView(root, params)

        created = true
        navStep("onCreate") { navigationView.onCreate(null) }
        configureUi()
        // The panel is the live map the handlebar keys act on, and the route the phone
        // plans is drawn on it: both are set here, so they live as long as mirroring.
        KoveRuntime.panel = this
        KoveRuntime.frameRoute = { drawRoute() }
        // onMapReady runs on the main looper: an exception there kills the process
        // (the window opened blank and closed), so it is recorded, not propagated.
        navigationView.getMapAsync { map ->
            mapRef = map
            navStep("onMapReady") { configureMap(map) }
            // The panel joins the camera mirror only once its map exists: the listeners
            // belong to this map, and the window may be rebuilt on a new display.
            wireMirror(map)
        }
        KoveState.tftDisplayId.value = displayId
        KoveState.tftWindow.value = "añadida en display $displayId"
        KoveLog.add("TFT", "ventana del mapa añadida a display ${display.displayId}")
    }

    /**
     * The Kove panel map, configured by the panel itself: the padding the Kove HUD
     * needs, the SDK cards away from the strips the bike paints, the blue dot, the
     * planned route and the layers the rider switches on the phone. Every collector runs
     * in the **service** scope: with them in the shell activity, the route stopped
     * redrawing the moment the rider touched the phone UI (in the log the window closed
     * 1 s after `shell onStop`).
     */
    private fun configureMap(map: GoogleMap) {
        // The Kove HUD paints its own strips over the video (the turn arrow at the top,
        // the bike data at the bottom): the camera padding keeps the blue dot and the
        // route inside the strip the rider actually sees.
        map.setPadding(0, MirrorService.TFT_HEIGHT / 8, 0, MirrorService.TFT_HEIGHT / 4)
        map.isBuildingsEnabled = false
        map.isIndoorEnabled = false
        map.uiSettings.isMyLocationButtonEnabled = false
        map.uiSettings.isZoomControlsEnabled = false
        map.uiSettings.isMapToolbarEnabled = false
        map.uiSettings.isRotateGesturesEnabled = false
        map.uiSettings.isCompassEnabled = false
        map.setMapType(KoveState.mapType.value)
        map.isTrafficEnabled = KoveState.trafficEnabled.value
        KoveLog.add(
            "TFT",
            "mapa listo (padding top ${MirrorService.TFT_HEIGHT / 8} · bottom " +
                "${MirrorService.TFT_HEIGHT / 4} px)",
        )

        // The **arrow** and the panel's own GPS feed need the location permission. The
        // **SDK** follow camera is deliberately not used on the panel: it re-centres at
        // 1 Hz and fights the mirrored camera moves at 10 Hz, so the follow is painted
        // by [CameraMirror].
        val granted = ContextCompat.checkSelfPermission(
            windowContext, Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED || ContextCompat.checkSelfPermission(
            windowContext, Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            KoveLog.add("TFT", "sin permiso de ubicación: el panel no tiene flecha de posición ni feed propio")
        } else {
            // Google's blue dot is switched off on the panel map too: the rider's position is the
            // arrow of [MapPositionArrow], painted from the same two Flows the phone map draws.
            navStep("myLocation") { map.isMyLocationEnabled = false }
            arrow = MapPositionArrow(map, windowContext.resources.displayMetrics.density)
        }

        overlay = MapRouteOverlay(map)
        drawRoute()
        val s = scope ?: return
        // The arrow follows the shared state: one fix turns one arrow on the phone and on the bike.
        s.launch {
            combine(KoveState.position, KoveState.bearing) { p, b -> p to b }
                .collectLatest { (p, b) -> p?.let { arrow?.paint(it.latitude, it.longitude, b) } }
        }
        // The panel's own raw feed: the map layer's listener is dead with the layer, so the fused
        // client is the door that keeps `KoveState.position` alive for the radar watch, the cards and
        // the follow camera while the phone sleeps.
        val l = LocationListener { loc ->
            if (KoveState.position.value == null) {
                KoveState.publishPosition(loc.latitude, loc.longitude, loc.bearing, loc.speed)
            } else {
                KoveState.publishBearing(loc.bearing, loc.speed)
            }
            CameraMirror.panelLocation(loc)
        }
        gpsFeed = l
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 300L)
            .setMinUpdateIntervalMillis(150L)
            .build()
        runCatching {
            LocationServices.getFusedLocationProviderClient(windowContext)
                .requestLocationUpdates(req, l, Looper.getMainLooper())
            KoveLog.add("TFT", "la flecha de la TFT pide posición cada 300 ms (fused, sin capa azul)")
        }.onFailure { e ->
            KoveLog.add("TFT", "el feed de posición del panel fue rechazado: ${e.javaClass.simpleName}: ${e.message}")
        }
        s.launch {
            combine(KoveRuntime.route, RouteStore.coords) { r, _ -> r }.collect { drawRoute(it) }
        }
        // The phone preview's map-type bar moves the TFT map too: same Flow, no polling.
        s.launch { KoveState.mapType.collectLatest { t -> runCatching { map.setMapType(t) } } }
        // The traffic layer the rider switches on the phone shows on the TFT as well.
        s.launch { KoveState.trafficEnabled.collectLatest { on -> runCatching { map.isTrafficEnabled = on } } }
        // The rider picks day/night from the phone: the SDK style is a NavView setting.
        s.launch { KoveState.nightMode.collectLatest { on -> setNightMode(on) } }
        // Once guidance runs, the SDK paints the route over the roads: the manual
        // overlay steps aside so the two lines do not stack.
        s.launch {
            KoveState.navRunning.collectLatest { running ->
                if (running) overlay?.releaseForGuidance() else drawRoute()
            }
        }
        // The gray trail already driven, from the 1 Hz feed.
        s.launch { KoveState.traveledRoute.collectLatest { pts -> overlay?.paintTraveled(pts) } }
    }

    /** Waypoints with known coordinates, in order, as line + markers. */
    private fun drawRoute(route: List<Prediction> = KoveRuntime.route.value) {
        val o = overlay ?: return
        val plan = RouteDraw.plan(route, RouteStore.coords.value)
        if (plan.action == RouteDrawAction.CLEAR) {
            o.clear()
            KoveLog.add("route", "la ruta de la TFT no tiene coordenadas (${route.size} waypoint(s)): el gráfico se limpia")
            return
        }
        o.draw(plan.points, plan.names)
    }

    /**
     * The Kove panel's Google Maps shape, decided for the Kove 800X HUD:
     *
     * - the SDK **turn card is off** (`setHeaderEnabled(false)`) because the Kove HUD
     *   paints its own arrow + distance over the video, and two arrows stacked read
     *   as a bug;
     * - the **speedometer + speed limit** are on: those are the two things a rider
     *   wants on a bike screen, and they sit in the corners, away from the Kove HUD;
     * - the **trip progress + ETA card** are on (the Google Maps bottom cards);
     * - the recenter button is off: the TFT is not a touch screen the rider can use
     *   with gloves, the handlebar keys move the camera;
     * - the theme colour is CartoDroid's yellow road line, so the SDK cards match the phone
     *   screen and the painted route.
     *
     * Every call is guarded: the SDK throws `ApiIllegalStateException` from its state
     * machine, which on a bike (no PC) means a black panel and a dead process.
     *
     * **Physical test required**: these cards land on the streamed panel, so they have
     * to be checked against the real TFT for overlap with the Kove HUD strips.
     */
    private fun configureUi() {
        navStep("styling") {
            // The strip is painted with the CartoDroid palette: the yellow line of the route
            // (`RouteYellow`, the `NAVIGATIONLINE_STROKE_COLOR_TOP` CRTDRD paints its navigation
            // line with) as primary, and the brown of `colorPrimary` as secondary, so the
            // SDK strip matches the painted route on the overlay and the card on the phone.
            val yellow = RouteYellow.toArgb()
            val brown = TrailBrown.toArgb()
            navigationView.setStylingOptions(
                StylingOptions()
                    .primaryDayModeThemeColor(yellow)
                    .primaryNightModeThemeColor(yellow)
                    .secondaryDayModeThemeColor(brown)
                    .secondaryNightModeThemeColor(brown),
            )
        }
        navStep("navUi") { navigationView.setNavigationUiEnabled(true) }
        navStep("header") { navigationView.setHeaderEnabled(false) }
        navStep("speedometer") { navigationView.setSpeedometerEnabled(true) }
        navStep("speedLimit") { navigationView.setSpeedLimitIconEnabled(true) }
        // Same as the phone: the SDK bar is asked off, and measured on the phone it stays in
        // the footer (the SDK owns it, `StylingOptions` has no knob for it). The marked bar
        // the rider reads is the app's strip (see `TftPanelRender`).
        navStep("tripProgress") { navigationView.setTripProgressBarEnabled(false) }
        navStep("etaCard") { navigationView.setEtaCardEnabled(true) }
        navStep("recenter") { navigationView.setRecenterButtonEnabled(false) }
        navStep("reportIncident") { navigationView.setReportIncidentButtonEnabled(false) }
        // The speedometer, same colours as the phone: the card of the palette (`pal.fill` with
        // `pal.ink`) so `🌙` moves it with the cards, and CartoDroid's yellow `#FFFF00` with the
        // dark brown of `colorPrimaryDark` when over the limit.
        // Parameter order: bg day/minor, bg night/minor, text day/minor, text
        // night/minor, then the same four for the over-limit severity.
        navStep("speedometerStyle") {
            val pal = kovePalInt(KoveState.nightMode.value)
            navigationView.setSpeedometerUiOptions(
                SpeedometerUiOptions(
                    pal.fill, // day, normal: the day card (47 % black over the map)
                    pal.fill, // night, normal: the panel gray of CartoDroid
                    pal.ink, // day, normal: `#EEE`, the HUD letters of CRTDRD
                    pal.ink, // night, normal: white
                    CartYellow.toArgb(), // day, over limit: the attention yellow
                    CartYellow.toArgb(), // night, over limit: the same yellow
                    CartBrownDark.toArgb(), // day, over limit: `colorPrimaryDark` on yellow
                    CartBrownDark.toArgb(), // night, over limit: the same pair
                ),
            )
        }
    }

    /**
     * The camera listeners of this panel, plus the first framing.
     *
     * `KoveState.position` is fed by the fused client of [configureMap]: when the phone
     * sleeps, the phone's road-snapped listener is paused with its activity, so this
     * feed is what keeps the position alive for the radar watch, the progress
     * bar and the follow camera. The panel is a live map, not a video of the phone.
     */
    private fun wireMirror(map: GoogleMap) {
        CameraMirror.attachPanel(this)
        runCatching {
            map.setOnCameraMoveListener { CameraMirror.publishPanel(CameraMirror.snapOf(map), false) }
            // The end of a fling is not published by the 10 Hz gate, so the idle listener
            // publishes the final camera: without it the panel stayed a step behind the
            // phone after every gesture.
            map.setOnCameraIdleListener { CameraMirror.publishPanel(CameraMirror.snapOf(map), true) }
        }.onFailure { e -> KoveLog.add("TFT", "listeners de cámara rechazados: ${e.message}") }
        // Frame on the rider from the start, so the mirror has a camera to work with.
        val pos = KoveState.position.value
        if (pos != null) {
            navStep("frame") { map.moveCamera(CameraUpdateFactory.newLatLngZoom(pos, CameraMirror.CENTER_ZOOM)) }
        }
        CameraMirror.publishPanel(CameraMirror.snapOf(map), true)
    }

    /** The phone camera, applied on the panel. `moveCamera`, not `animateCamera`: at
     *  10 Hz an animation restarts every 100 ms and never lands. */
    override fun applyMirror(s: CamSnap) {
        val map = mapRef ?: return
        if (!CameraMirror.agrees(CameraMirror.snapOf(map), s)) {
            navStep("espejo") { map.moveCamera(CameraUpdateFactory.newCameraPosition(CameraMirror.cameraOf(s))) }
        }
        // The camera we just moved is published back, so the phone converges on the same
        // framing. The stamp in the snapshot is what stops the echo here.
        CameraMirror.publishPanel(CameraMirror.snapOf(map), false)
    }

    /** The follow camera the panel paints while it owns: heading-up, the SDK's tilt. */
    override fun followTo(loc: Location) {
        val map = mapRef ?: return
        val cp = runCatching { map.cameraPosition }.getOrNull() ?: return
        // Heading-up like Google Maps: the camera turns with the rider only when the bike
        // moves. A stopped bike with a wandering GPS bearing would spin the map.
        val bearing = if (loc.speed > 1.5f) ((loc.bearing % 360f) + 360f) % 360f else cp.bearing
        navStep("follow") {
            map.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(loc.latitude, loc.longitude))
                        .zoom(cp.zoom)
                        .bearing(bearing)
                        .tilt(CameraMirror.FOLLOW_TILT)
                        .build(),
                ),
            )
        }
    }

    /** NavView `onStart`: the panel becomes visible. The mirroring service drives it
     *  (`MirrorService.openPanel`), there is no Activity to forward it. */
    fun start() {
        if (!created || closed || started) return
        started = true
        navStep("onStart") { navigationView.onStart() }
    }

    /** NavView `onResume`: navigation callbacks run, the map paints (the encoder only
     *  streams content that is being rendered). */
    fun resume() {
        if (!created || closed) return
        if (!started) {
            start()
            return
        }
        if (resumed) return
        resumed = true
        navStep("onResume") { navigationView.onResume() }
    }

    /** NavView `onPause`: stop drawing and guidance updates. */
    fun pause() {
        if (!created || closed || !resumed) return
        resumed = false
        navStep("onPause") { navigationView.onPause() }
    }

    /** NavView `onStop`: the panel is hidden. */
    fun stop() {
        if (!created || closed) return
        if (resumed) pause()
        if (!started) return
        started = false
        navStep("onStop") { navigationView.onStop() }
    }

    /**
     * The Kove panel faces the sun, so the rider picks the map style. The SDK day/night
     * mode is a `NavigationView` setting (AUTO / FORCE_DAY / FORCE_NIGHT).
     */
    fun setNightMode(on: Boolean) {
        if (!created || closed) return
        navStep("setForceNightMode") {
            navigationView.setForceNightMode(if (on) ForceNightMode.FORCE_NIGHT else ForceNightMode.FORCE_DAY)
        }
    }

    /** Handlebar remote actions on the panel camera: the rider cannot touch the phone
     *  while riding, so the map is controlled from the handlebar keys. */
    override fun zoomIn() {
        navStep("zoomIn") { mapRef?.moveCamera(CameraUpdateFactory.zoomIn()) }
    }

    override fun zoomOut() {
        navStep("zoomOut") { mapRef?.moveCamera(CameraUpdateFactory.zoomOut()) }
    }

    /** Re-centre on the rider: the Kove panel camera can drift after a reroute.
     *  `myLocation` NPEs in the SDK when no fix is known yet, so it is guarded. */
    override fun centerOnUser() {
        val loc = runCatching { mapRef?.myLocation }.getOrNull() ?: return
        navStep("centrar") {
            mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 16f))
        }
    }

    /**
     * The pan door of modo mapa(paneo) on the panel camera (see [MapCentre]): the centre of the **live**
     * panel camera plus a value that depends on the zoom it has **now** — never the zoom of a mirror
     * snapshot, which can carry the zoom the panel was left with when the phone slept. The camera
     * walks to that centre keeping zoom, bearing and tilt. The panel owns its camera when the
     * phone sleeps, so this is the only camera the rider with gloves can move on the bike screen,
     * and the phone adopts the framing on waking ([CameraMirror.onPhoneResume]).
     */
    override fun panBy(dRow: Int, dCol: Int) {
        val map = mapRef ?: return
        val cp = runCatching { map.cameraPosition }.getOrNull() ?: return
        val target = MapCentre.panTarget(cp.target.latitude, cp.target.longitude, cp.zoom, dRow, dCol)
        KoveLog.add(
            "map",
            "paneo del panel (zoom ${"%.1f".format(cp.zoom)}) → ${"%.5f".format(target.latitude)}, ${"%.5f".format(target.longitude)}",
        )
        navStep("paneo") {
            map.animateCamera(
                CameraPosition.Builder()
                    .target(target)
                    .zoom(cp.zoom)
                    .bearing(cp.bearing)
                    .tilt(cp.tilt)
                    .build()
                    .let { CameraUpdateFactory.newCameraPosition(it) },
            )
        }
    }

    /**
     * Google Maps' compass button on the panel: north-up and flat, keeping the centre it is
     * on. The tile is drawn on the panel (see [TftPanelOverlay]) so the ring can reach the
     * camera with the phone asleep, and the phone adopts this framing when it wakes
     * ([CameraMirror.onPhoneResume]).
     */
    override fun northUp() {
        val map = mapRef ?: return
        val cp = runCatching { map.cameraPosition }.getOrNull() ?: return
        navStep("norte") {
            map.animateCamera(
                CameraPosition.Builder()
                    .target(cp.target)
                    .zoom(cp.zoom)
                    .bearing(0f)
                    .tilt(0f)
                    .build()
                    .let { CameraUpdateFactory.newCameraPosition(it) },
            )
        }
    }

    /** `Ver ruta` on the panel map: the whole route framed. */
    override fun frameNow() {
        overlay?.frameNow()
    }

    fun save(out: Bundle) {
        if (created) navStep("onSaveInstanceState") { navigationView.onSaveInstanceState(out) }
    }

    override fun close() {
        if (!created || closed) return
        closed = true
        if (resumed) navStep("onPause") { navigationView.onPause() }
        if (started) navStep("onStop") { navigationView.onStop() }
        navStep("onDestroy") { navigationView.onDestroy() }
        // The mirror must forget this panel: a window on a dead display cannot be
        // pushed, and a new mirroring session builds a new panel on a new display.
        CameraMirror.detachPanel(this)
        if (KoveRuntime.panel === this) KoveRuntime.panel = null
        KoveRuntime.frameRoute = null
        // The screen of the ring goes with the window: the panel's controls leave the ring
        // list, so `●` cannot press a chip of a window that is not there.
        ringHost?.close()
        resumed = false
        started = false
        overlay?.clear()
        overlay = null
        // The fused feed and the arrow die with the window: a dead map cannot be pushed, and a
        // location client that keeps calling a closed panel is a leak the field cannot see.
        gpsFeed?.let { l ->
            runCatching { LocationServices.getFusedLocationProviderClient(windowContext).removeLocationUpdates(l) }
        }
        gpsFeed = null
        arrow?.clear()
        arrow = null
        try {
            windowManager.removeView(root)
        } catch (_: Exception) {}
        KoveState.tftWindow.value = "cerrada"
        KoveLog.add("TFT", "ventana del mapa cerrada")
    }

    /** Diagnostic for the log: what the display reports. */
    override fun describe(): String =
        "display ${display.displayId} · ${display.width}x${display.height}"
}
