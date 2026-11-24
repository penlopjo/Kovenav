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
import android.view.ViewTreeObserver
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
import com.google.android.gms.location.LocationListener
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapsInitializer
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.FollowMyLocationOptions
import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.navigation.ForceNightMode
import com.google.android.libraries.navigation.NavigationView
import com.google.android.libraries.navigation.RoadSnappedLocationProvider
import com.google.android.libraries.navigation.R as NavR
import com.google.android.libraries.navigation.SpeedometerUiOptions
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapBottomBand
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.MapLeftBand
import es.penlopjo.kovenav.core.MapTopBand
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RadarWatch
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.mirror.MapPositionArrow
import es.penlopjo.kovenav.mirror.MapRouteOverlay
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.core.OsmGuidance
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
 * Una sonda de la medida del panel del SDK: la primera vez que la app busca las dos vistas del SDK
 * (el panel de indicaciones y la carta de tiempo/llegada) escribe lo que ha encontrado, así que el
 * log del campo dice si el SDK da sus ids (`trip_pager_container`, `nav_sheet_content`) o si la app
 * tiene que buscar por la etiqueta de accesibilidad. Se escribe una sola vez por guía para no llenar
 * el log con la misma línea a 1 Hz.
 */
private var sdkProbeLogged = false

/**
 * la puerta de la medida del panel del SDK: el SDK infla su panel de indicaciones y su carta de
 * tiempo/llegada **después** de que la app ponga el padding, y los repinta con cada maniobra (una
 * vuelta en U ocupa dos filas, la carta de ETA crece y se encoge). La app no dibuja esas dos vistas,
 * así que ningún `onGloballyPositioned` de la app las ve: el `OnGlobalLayoutListener` del
 * `NavigationView` es la única puerta que ve su layout, y por eso la medida se repite en cada pase de
 * layout con la guía en marcha. Un `findViewById` + `getLocationInWindow` por pase es la vista ya
 * layoutada, y el slot solo escribe cuando la medida cambia, así que el padding converge.
 */
private var sdkLayoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null
    /**
     * The camera of the router guide (P6): **heading-up** with the bearing of the road the rider
     * is on (`OsmGuide.bearing` is the projected segment, not the phone), keeping the zoom the
     * rider has. With the router guide the SDK has no route, so this is the only camera loop
     * that moves with the bike; the SDK follow camera is not involved.
     */
    internal fun MapPreviewActivity.osmCam(g: OsmGuidance, lat: Double, lng: Double) {
        val m = mapRef ?: return
        runCatching {
            val cp = m.cameraPosition
            m.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(lat, lng))
                        .zoom(cp.zoom)
                        .bearing(((g.bearing % 360).toFloat() + 360f) % 360f)
                        .tilt(cp.tilt)
                        .build(),
                ),
            )
        }.onFailure { e -> KoveLog.add("guia-osm", "cámara heading-up rechazada: ${e.message}") }
    }
    /** Google Maps' compass button: the camera goes back to north-up and flat, keeping
     *  the centre it is on (the SDK's recenter button does the same with the bearing). */
    internal fun MapPreviewActivity.northUp() {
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
     * through [CameraMirror.phoneCenter], so the two doors share one point.
     *
     * The point is the road-snapped feed **when there is one**, and the raw GPS fix of the
     * map's own location layer when there is not. In the field logs, every preview launch
     * wrote `sin proveedor road-snapped: el preview usa el GPS raw`, and every press of `◎`
     * answered `centrar sin posición: el GPS aún no ha llegado` (5 presses in `app-log-5.txt`, 5
     * in `app-log-6.txt`, never a `centrado en el rider` line): the snapped provider is read
     * once in [NavCoordinator.roadSnapped], `wireSnapped()` runs once in `configureMap`, and
     * the phone feed only exists while guidance runs, so in planning `KoveState.position`
     * stayed null forever and the tile did nothing. The raw fix is what the quick chips
     * already search on (`lastLoc`), so it is a good enough point to centre on, and the log
     * line now says which of the two it used.
     */
    internal fun MapPreviewActivity.recenter() {
        val snapped = KoveState.position.value
        val pos = snapped ?: lastLoc?.also { KoveState.position.value = it }
        val m = mapRef ?: return
        if (pos == null) {
            KoveLog.add("map", "centrar sin posición: el GPS aún no ha llegado")
            return
        }
        runCatching {
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(pos, CameraMirror.CENTER_ZOOM))
            m.followMyLocation(
                GoogleMap.CameraPerspective.TILTED,
                FollowMyLocationOptions(CameraMirror.CENTER_ZOOM),
            )
            // The source is named: a centring that lands on the raw fix of a parking is the
            // kind of thing the rider reads as a bug, and the log has to say which point it went to.
            KoveLog.add(
                "map",
                "centrado en el rider (zoom ${CameraMirror.CENTER_ZOOM}, " +
                    (if (snapped != null) "punto pegado a la carretera" else "GPS raw, sin proveedor road-snapped") +
                    ")",
            )
        }.onFailure { e -> KoveLog.add("map", "centrar rechazado: ${e.message}") }
    }

    /** Google Maps' `+` and `−`: one zoom step, animated, guarded at the map limits. */
    internal fun MapPreviewActivity.zoom(zoomIn: Boolean) {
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
    internal fun MapPreviewActivity.wireCameraMirror(map: GoogleMap) {
        CameraMirror.attachPhone(map)
        runCatching {
            map.setOnCameraMoveListener { CameraMirror.publishPhone(CameraMirror.snapOf(map), false) }
            map.setOnCameraIdleListener { CameraMirror.publishPhone(CameraMirror.snapOf(map), true) }
        }.onFailure { e -> KoveLog.add("espejo", "listeners de cámara del móvil rechazados: ${e.message}") }
    }

    /** UI settings + layers + camera follow, all guarded (the SDK throws on some calls). */
    internal fun MapPreviewActivity.configureMap(map: GoogleMap) {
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

        enablePositionArrow(map)

        wireSnapped()
        overlay = MapRouteOverlay(map)
        wireLongPress(map)
        drawRoute()
        wireCameraMirror(map)

        // el **panel de indicaciones** del SDK entra en la banda de arriba y la **carta de tiempo/llegada**
        // en la banda de abajo: la línea de progreso de la izquierda y la carta de giros de la app se
        // pintan debajo / antes de sus bordes medidos, y con la guía parada los dos slots se vacían
        // (la banda vuelve a ser la app sola, y la línea sube a lo que la app deja libre)
        wireSdkBandWatcher()
        lifecycleScope.launch {
            KoveState.navRunning.collectLatest { running ->
                if (running) navView?.post { measureSdkBand() }
                else {
                    sdkProbeLogged = false
                    if (MapTopBand.slotPx(MapTopBand.SLOT_SDK) > 0) MapTopBand.clearSlot(MapTopBand.SLOT_SDK)
                    if (MapBottomBand.slotPx(MapBottomBand.SLOT_SDK) >= 0) MapBottomBand.clearSlot(MapBottomBand.SLOT_SDK)
                }
            }
        }
        // el SDK repinta su panel en cada maniobra (una vuelta en U ocupa dos filas, la carta de ETA
        // crece y se encoge), así que la medida de las dos paredes se vuelve a tomar en cada latido de
        // TBT: la línea y la carta de la app siguen el panel que el SDK está pintando, no el de la
        // primera maniobra. Un `post` por latido es la vista ya layoutada, no una búsqueda.
        lifecycleScope.launch {
            KoveState.tbt.collect { if (KoveState.navRunning.value) navView?.post { measureSdkBand() } }
        }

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
        // The top band changes when the `🛣` panel opens, when the results list grows with the rows
        // that arrive, when the radar card comes and goes. The padding follows the band, and the route
        // is framed **in the area that is left**, so the route goes down when the panel comes up, and
        // back to the middle when the panel closes. The first emission (the app start, band 0) is not
        // a band change: the app does not frame before the rider asks for a route. While guiding the
        // follow camera owns the frame, so no re-framing is asked (see [MapRouteOverlay.frame]).
        var bandSeen = false
        lifecycleScope.launch {
            MapTopBand.bandPx.collect { band ->
                applyMapPadding()
                if (!bandSeen) {
                    bandSeen = true
                    return@collect
                }
                KoveLog.add("map", "el hueco de arriba mide ${band}px: la ruta se encuadra en la parte baja")
                if (!KoveState.navRunning.value && KoveRuntime.route.value.isNotEmpty()) overview()
            }
        }
        // The bottom band: the planning route card hangs at the bottom of the map column, on the
        // left, and the footer padding (168 dp) does not cover it. The padding follows the card, so
        // the route the rider asked to see whole is framed **out of the card**, and closing the card
        // gives the map back. The first emission (no card on screen) is not a band change, and while
        // guiding the card is planning-only, so the follow camera keeps owning the frame.
        var bottomSeen = false
        lifecycleScope.launch {
            MapBottomBand.topPx.collect { top ->
                applyMapPadding()
                if (!bottomSeen) {
                    bottomSeen = true
                    return@collect
                }
                val room = MapBottomBand.roomPx(top, resources.displayMetrics.heightPixels)
                KoveLog.add("map", "la carta de ruta ocupa ${room}px de abajo: la ruta se encuadra fuera de la carta")
                if (!KoveState.navRunning.value && KoveRuntime.route.value.isNotEmpty()) overview()
            }
        }
        // The **left** band: the route line ([RouteLine], `ui/PhoneRouteLine.kt`) hangs on the left of the
        // map column, and `applyMapPadding` pays its measured edge + the gap, so `newLatLngBounds`
        // centers the framed route to the **right** of the labels the rider is reading. The first
        // emission (nothing on the left, edge 0) is not a band change, and while guiding the follow
        // camera owns the frame, as with the top and the bottom band.
        var leftSeen = false
        lifecycleScope.launch {
            MapLeftBand.edgePx.collect { edge ->
                applyMapPadding()
                if (!leftSeen) {
                    leftSeen = true
                    return@collect
                }
                KoveLog.add("map", "la línea de ruta ocupa ${edge}px de la izquierda: la ruta se encuadra a su derecha")
                if (!KoveState.navRunning.value && KoveRuntime.route.value.isNotEmpty()) overview()
            }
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
     * top, the ETA card + footer at the bottom), plus the height of the system bars, plus
     * the width the **tile column** owns on the right (the 44 dp tile + its 8 dp end
     * padding). `GoogleMap.setPadding` moves the camera target and the SDK's anchored UI,
     * so the blue dot is never left under the notifications zone or the nav bar, and the
     * frame a route asks for (`newLatLngBounds`) centers in the area the rider can see:
     * without the right padding, the right half of the framed route lands under
     * `N ◎ + − 🗺 🛣` (the chips row hangs from the pill, not from a tile, and the whole search surface
     * is drawn **only with an empty card**, [SearchRules], so a framed route never pays a list that is
     * not on the screen).
     *
     * The padding also carries the **top band** the phone is hanging things from ([MapTopBand]):
     * the layers panel `🗺`, the search pill with its chips and results (**empty card only**), the radar
     * card, the progress
     * strip. The band is the **measured** bottom of the tallest top container, and it is what puts a
     * framed route in the **lower part** of the map: the layers panel sits at the top and is not
     * transparent to the route, so the padding grows to its bottom and `newLatLngBounds` centers the
     * route below it. With no band, the base `KoveSize.SDK_TOP` (64 dp) is the top room.
     *
     * The bottom side carries the **bottom band** ([MapBottomBand]): the route card, painted in
     * planning **and** guiding and anchored bottom-left, which is not in the 168 dp the SDK footer
     * pays, and gets taller when `🛣` opens the routes block inside it. The padding is the max of the
     * footer and the room the card measures, so the route the
     * rider asked to see whole is framed **out of the card** (the line is not painted behind a card
     * of stops), and closing the card gives the map back.
     *
     * The left side carries the **left band** ([MapLeftBand]): the route line, the vertical rail hung
     * on the left edge that fills with the ride and labels the POIs beside the road. With the old
     * padding (the safe inset only) the left half of a framed route landed **behind the labels** the
     * rider was reading, so the padding pays the measured right edge of the rail plus a gap, and the
     * visible center moves right (`MapCentre.visibleCenterX`).
     */
    internal fun MapPreviewActivity.applyMapPadding() {
        val m = mapRef ?: return
        val d = resources.displayMetrics.density
        val top = MapCentre.topPaddingPx(
            bandPx = MapTopBand.bandPx.value,
            basePx = (KoveSize.SDK_TOP * d).toInt(),
            sysBarPx = sysBar.top,
            gapPx = (8 * d).toInt(),
        )
        val left = MapCentre.leftPaddingPx(
            edgePx = MapLeftBand.edgePx.value,
            sysBarPx = sysBar.left,
            gapPx = (8 * d).toInt(),
        )
        runCatching {
            m.setPadding(
                left,
                top,
                sysBar.right + (52 * d).toInt(),
                MapCentre.bottomPaddingPx(
                    topPx = MapBottomBand.topPx.value,
                    screenPx = resources.displayMetrics.heightPixels,
                    basePx = (168 * d).toInt(),
                    sysBarPx = sysBar.bottom,
                    gapPx = (8 * d).toInt(),
                ),
            )
        }.onFailure { e -> KoveLog.add("map", "padding del mapa rechazado: ${e.message}") }
        // la carta del SDK cambia de altura con la maniobra (el SDK la repinta), y la banda de arriba
        // es la que mide la app: tras el padding, la carta se mide en el siguiente layout, y la banda
        // mueve el padding otra vez si la medida cambia
        if (KoveState.navRunning.value) navView?.post { measureSdkBand() }
    }

    /**
     * la medida de las dos paredes del SDK se toma en cada pase de layout del `NavigationView` (el SDK
     * infla y repinta sus cartas dentro), y se quita con la ventana (`onDestroy`). Con la guía parada el
     * listener no mide: la app pintada en planning no tiene panel de indicaciones que respetar.
     */
    internal fun MapPreviewActivity.wireSdkBandWatcher() {
        val nv = navView ?: return
        if (sdkLayoutListener != null) return
        val l = ViewTreeObserver.OnGlobalLayoutListener {
            if (KoveState.navRunning.value) measureSdkBand()
        }
        sdkLayoutListener = l
        runCatching { nv.viewTreeObserver.addOnGlobalLayoutListener(l) }
            .onFailure { e -> KoveLog.add("map", "el vigilante del panel SDK no entró: ${e.message}") }
    }

    internal fun MapPreviewActivity.unwireSdkBandWatcher() {
        val nv = navView ?: return
        val l = sdkLayoutListener ?: return
        sdkLayoutListener = null
        runCatching { nv.viewTreeObserver.removeOnGlobalLayoutListener(l) }
    }

    /**
     * el panel de giros del SDK medido en px de la raíz. La app no lo dibuja: el SDK pone la carta de
     * giro y la siguiente maniobra en su propio layout, y la línea de progreso y la carta de la app
     * tienen que pintarse **debajo** del borde inferior del panel, no encima. La medida es la vista del
     * SDK (`trip_pager_container`), no un presupuesto, y el slot se limpia cuando la carta desaparece
     * (guía parada, `NavCamera`), para que la banda vuelva a ser la app sola.
     *
     * la carta de tiempo/llegada del SDK entra en la banda de abajo (`nav_sheet_content`): la línea
     * para antes de su borde de arriba medido, y la cámara deja el hueco del panel de ETA/footer.
     */
    internal fun MapPreviewActivity.measureSdkBand() {
        val nv = navView ?: return
        // El panel de indicaciones que el SDK repinta es el `trip_pager_container`: la carta de giro y la
        // siguiente maniobra viven dentro. La app no lo dibuja, así que la línea y la carta de la app
        // tienen que colgar de su **borde de abajo** medido, no de la carta de giro sola.
        val topPanel = runCatching { nv.findViewById<View>(NavR.id.trip_pager_container) }.getOrNull()
        val prevTop = MapTopBand.slotPx(MapTopBand.SLOT_SDK)
        val topBottom = topPanel?.let { card ->
            if (card.visibility == View.VISIBLE && card.height > 0) {
                val loc = IntArray(2)
                card.getLocationInWindow(loc)
                loc[1] + card.height
            } else null
        }
        if (topBottom == null) {
            if (prevTop > 0) MapTopBand.clearSlot(MapTopBand.SLOT_SDK)
        } else if (topBottom != prevTop) {
            MapTopBand.setSlot(MapTopBand.SLOT_SDK, topBottom)
            KoveLog.add(
                "map",
                "el panel de indicaciones del SDK ocupa ${topBottom}px de arriba: la línea y la carta de la app se pintan debajo",
            )
        }

        // La carta de tiempo / llegada del SDK es la pared de abajo: su borde de arriba se mide en px
        // de la raíz. La línea de la izquierda para antes de ella, y la cámara paga el hueco que deja.
        val eta = runCatching { nv.findViewById<View>(NavR.id.nav_sheet_content) }.getOrNull()
            ?: findViewByContent(nv, "min")
        val prevBottom = MapBottomBand.slotPx(MapBottomBand.SLOT_SDK)
        if (!sdkProbeLogged) {
            sdkProbeLogged = true
            KoveLog.add(
                "map",
                "sonda del panel SDK: panel ${topPanel?.javaClass?.simpleName} h=${topPanel?.height} " +
                    "vis=${topPanel?.visibility} · eta ${eta?.javaClass?.simpleName} h=${eta?.height} vis=${eta?.visibility}",
            )
        }
        val etaTop = eta?.let { card ->
            if (card.visibility == View.VISIBLE && card.height > 0) {
                val loc = IntArray(2)
                card.getLocationInWindow(loc)
                loc[1]
            } else null
        }
        if (etaTop == null) {
            if (prevBottom >= 0) MapBottomBand.clearSlot(MapBottomBand.SLOT_SDK)
        } else if (etaTop != prevBottom) {
            MapBottomBand.setSlot(MapBottomBand.SLOT_SDK, etaTop)
            KoveLog.add(
                "map",
                "la carta de tiempo/llegada del SDK empieza en ${etaTop}px: la línea y el encuadre se pintan por encima",
            )
        }
    }

    /**
     * The SDK's bottom ETA/arrival card has the id `nav_sheet_content`; the fallback is the content
     * description the accessibility label carries (`33 min, ...`). The search is depth-first: a card with
     * a zero height child is not on screen, so the parent that is laid out is the slot the app pays.
     */
    internal fun MapPreviewActivity.findViewByContent(v: View, needle: String): View? {
        if (v.visibility == View.VISIBLE && v.height > 0) {
            val d = v.contentDescription?.toString()?.lowercase()
            if (d?.contains(needle) == true) return v
        }
        if (v is android.view.ViewGroup) {
            for (i in 0 until v.childCount) {
                val hit = findViewByContent(v.getChildAt(i), needle)
                if (hit != null) return hit
            }
        }
        return null
    }

    /**
     * The rider's **arrow** + the follow camera, both guarded (permission + navigator).
     *
     * Google's my-location layer is switched **off**: the layer is the blue dot, and the app paints
     * its own arrow ([MapPositionArrow]) from [KoveState.position] + [KoveState.bearing], because the
     * dot says *where* the rider is and not *where the rider is going*, and the app's action colour
     * is the cyan of CartoDroid, not Google blue (see `docs/design-tokens.md`).
     *
     * The layer's own feed (`map.myLocation` / `setOnMyLocationChangeListener`) is only alive while
     * the layer is enabled, so the raw fix comes from the **fused client** now: planning has no
     * road-snapped provider (it exists while guiding), and `◎`, the handlebar ENTER and the quick
     * chips need a point with the card empty, so the fused feed is the door that publishes the
     * position while planning.
     *
     * The rule the old listener had stays: the raw fix publishes the shared position **only while it
     * is empty** (a raw fix inside a building must never replace the point on the road), and the
     * heading is published on every fix, so the arrow turns with the phone even when the point is
     * owned by the snapped feed.
     *
     * **Physical test required**: the arrow, the follow camera and the recenter button are the field
     * surface, and the SDK's follow mode is not something the JVM can feed.
     */
    internal fun MapPreviewActivity.enablePositionArrow(map: GoogleMap) {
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
        runCatching { map.isMyLocationEnabled = false }
            .onFailure { e -> KoveLog.add("map", "la capa azul no se pudo apagar: ${e.message}") }
        arrow = MapPositionArrow(map, resources.displayMetrics.density)
        // The arrow is painted from the shared state: the phone map and the Kove panel draw the same
        // two Flows, so one fix moves one arrow on both screens.
        lifecycleScope.launch {
            combine(KoveState.position, KoveState.bearing) { p, b -> p to b }
                .collectLatest { (p, b) -> p?.let { arrow?.paint(it.latitude, it.longitude, b) } }
        }
        // The raw fix, from the fused client: the layer's listener dies with the layer.
        val l = LocationListener { loc ->
            val ll = LatLng(loc.latitude, loc.longitude)
            lastLoc = ll
            if (KoveState.position.value == null) {
                KoveState.publishPosition(loc.latitude, loc.longitude, loc.bearing, loc.speed)
            } else {
                KoveState.publishBearing(loc.bearing, loc.speed)
            }
            if (!centered) {
                centered = true
                runCatching {
                    map.animateCamera(CameraUpdateFactory.newLatLngZoom(ll, 16f))
                }
            }
        }
        gpsFeed = l
        val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
            .setMinUpdateIntervalMillis(500L)
            .build()
        runCatching {
            LocationServices.getFusedLocationProviderClient(this).requestLocationUpdates(req, l, mainLooper)
        }.onSuccess {
            KoveLog.add("map", "la flecha de posición pide posición cada 1 s (fused, sin capa azul)")
        }.onFailure { e ->
            KoveLog.add("map", "el feed de posición fue rechazado: ${e.javaClass.simpleName}: ${e.message}")
        }
        // The follow camera needs the Navigator (the SDK throws otherwise), so it
        // goes through the same ready callback the TFT panel uses.
        KoveRuntime.nav?.onNavigatorReady {
            runCatching {
                map.followMyLocation(
                    GoogleMap.CameraPerspective.TILTED,
                    FollowMyLocationOptions(16f),
                )
            }.onSuccess { KoveLog.add("map", "el mapa sigue al usuario (flecha + cámara)") }
                .onFailure { e -> KoveLog.add("map", "followMyLocation rechazado: ${e.message}") }
        }
    }

    /** The fused feed leaves with the window: a dead activity must not be called by the client. */
    internal fun MapPreviewActivity.stopPositionFeed() {
        val l = gpsFeed ?: return
        gpsFeed = null
        runCatching {
            LocationServices.getFusedLocationProviderClient(this).removeLocationUpdates(l)
        }
        runCatching { arrow?.clear() }
        arrow = null
    }

    /** Subscribes to the SDK's road-snapped position (guarded, the SDK throws without a navigator). */
    internal fun MapPreviewActivity.wireSnapped() {
        val provider = KoveRuntime.nav?.roadSnapped
        if (provider == null) {
            KoveLog.add("map", "sin proveedor road-snapped: el preview usa el GPS raw")
            return
        }
        runCatching { provider.addLocationListener(snappedListener) }
            .onSuccess { KoveLog.add("map", "el preview escucha la posición pegada a la carretera") }
            .onFailure { e -> KoveLog.add("map", "addLocationListener(road-snapped) rechazado: ${e.message}") }
    }

    /**
     * The Google Maps drop-a-pin: a long press on the map adds that point as a stop.
     * The address comes from the reverse geocoder in the background, so the pin gets
     * a readable name (the rider can rename it in the phone panel later).
     */
    internal fun MapPreviewActivity.wireLongPress(map: GoogleMap) {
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
                        Geocoder(this@wireLongPress, Locale("es"))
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
                        RouteStore.save(this@wireLongPress, next)
                        KoveLog.add("map", "el pin se nombra: $name")
                    }
                }
            }
        }.onFailure { e -> KoveLog.add("map", "pulsación larga rechazada: ${e.message}") }
    }

    internal fun MapPreviewActivity.applyMapType(type: Int) {
        KoveState.mapType.value = type
        prefs().edit().putInt(MainActivity.KEY_MAP_TYPE, type).apply()
        KoveLog.add("map", "tipo de mapa: ${labelOf(type)}")
    }

    internal fun MapPreviewActivity.labelOf(type: Int) = when (type) {
        GoogleMap.MAP_TYPE_TERRAIN -> "Relieve"
        GoogleMap.MAP_TYPE_SATELLITE -> "Foto"
        GoogleMap.MAP_TYPE_HYBRID -> "Mixto"
        else -> "Mapa"
    }

    internal fun MapPreviewActivity.launchVoice() {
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

    internal fun MapPreviewActivity.prefs() = PreferenceManager.getDefaultSharedPreferences(this)

    /** One SDK transition, recorded instead of crashing the process. */
    internal fun MapPreviewActivity.navStep(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            KoveLog.add("map", "$name rechazado por el SDK: ${e.message}")
        }
    }

    /** Waypoints with known coordinates, in order, as line + numbered pins. */
