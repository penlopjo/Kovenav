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
import es.penlopjo.kovenav.core.CamSnap
import es.penlopjo.kovenav.core.FollowPause
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OsmSimState
import es.penlopjo.kovenav.core.MapBottomBand
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.MapLeftBand
import es.penlopjo.kovenav.core.MapTopBand
import es.penlopjo.kovenav.core.MapTrackStore
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RadarWatch
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.mirror.MapRouteOverlay
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.core.OsmGuidance
import es.penlopjo.kovenav.ui.PhoneMapScreen
import es.penlopjo.kovenav.ui.PhoneOsmControls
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
internal var sdkProbeLogged = false
/**
 * la puerta de la medida del panel del SDK: el SDK infla su panel de indicaciones y su carta de
 * tiempo/llegada **después** de que la app ponga el padding, y los repinta con cada maniobra (una
 * vuelta en U ocupa dos filas, la carta de ETA crece y se encoge). La app no dibuja esas dos vistas,
 * así que ningún `onGloballyPositioned` de la app las ve: el `OnGlobalLayoutListener` del
 * `NavigationView` es la única puerta que ve su layout, y por eso la medida se repite en cada pase de
 * layout con la guía en marcha. Un `findViewById` + `getLocationInWindow` por pase es la vista ya
 * layoutada, y el slot solo escribe cuando la medida cambia, así que el padding converge.
 */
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
        // Con la carta OSM en el hueco (decisión 3a del rider) el raíl paga por PhoneOsmControls:
        // aquí no hay GoogleMap que mover, y la línea de campo dice cuál de las dos cartas mandó.
        val osm = PhoneOsmControls.handle
        if (osm != null) {
            osm.northUp()
            KoveLog.add("map", "la cámara vuelve al norte (carta OSM)")
            return
        }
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
        // La misma mano del raíl que northUp: centrar en la carta OSM es centrar en el punto
        // pegado a la carretera, y el log nombra la carta para no dejar la presión muda.
        val osm = PhoneOsmControls.handle
        if (osm != null) {
            val pos = KoveState.position.value ?: lastLoc
            if (pos == null) {
                KoveLog.add("map", "centrar sin posición: el GPS aún no ha llegado")
            } else {
                osm.recenter()
                KoveLog.add("map", "centrado en el rider (carta OSM)")
            }
            return
        }
        val snapped = KoveState.position.value
        // La carrera simulada manda (banco sin moto): el último fix crudo no pisa el punto del
        // router que escribe el vigía (campo 2026-12-29: la carta bailaba entre los dos puntos).
        val pos = snapped ?: lastLoc?.also { if (!OsmSimState.running.value) KoveState.position.value = it }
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
            // El `◎` también rearma la pausa del pan en la carta de Google: la puerta manda.
            FollowPause.set(false, "el boton de centrado")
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
        // El paso de zoom de la carta OSM lo paga el MapView; la línea de campo dice la carta.
        val osm = PhoneOsmControls.handle
        if (osm != null) {
            if (zoomIn) osm.zoomIn() else osm.zoomOut()
            KoveLog.add("map", "zoom ${if (zoomIn) "más" else "menos"} (carta OSM)")
            return
        }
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
        CameraMirror.attachPhone(GooglePhoneMirror(map))
        runCatching {
            map.setOnCameraMoveListener { CameraMirror.publishPhone(CameraMirror.snapOf(map), false) }
            // El reposo **no** puede llevar el reencuadre de la track: el NavigationView de la
            // SDK pisa este oído al nacer (campo 2026-12-28: ni un solo reposo después del
            // encuadre, ni del propio encuadre). El repostado vive en el buzón de la capa.
            map.setOnCameraIdleListener { CameraMirror.publishPhone(CameraMirror.snapOf(map), true) }
        }.onFailure { e -> KoveLog.add("espejo", "listeners de cámara del móvil rechazados: ${e.message}") }
    }

    /** La carta Google paga por el espejo con su cámara y su seguidor de la SDK (la carta OSM
     *  paga con su propia vista en `ui/PhoneMapOsm.kt`): la regla (owner, eco, publish) vive en
     *  [CameraMirror], aquí sólo hay pegamento de vista. */
    private class GooglePhoneMirror(private val map: GoogleMap) : CameraMirror.PhoneMirror {
        override fun snap(): CamSnap? = CameraMirror.snapOf(map)

        override fun move(s: CamSnap) {
            map.moveCamera(CameraUpdateFactory.newCameraPosition(CameraMirror.cameraOf(s)))
        }

        override fun zoom(inZoom: Boolean) {
            runCatching {
                map.animateCamera(
                    if (inZoom) CameraUpdateFactory.zoomIn() else CameraUpdateFactory.zoomOut(),
                )
            }.onFailure { e -> KoveLog.add("espejo", "zoom del móvil rechazado: ${e.message}") }
        }

        override fun recenter(pos: LatLng) {
            runCatching {
                map.animateCamera(CameraUpdateFactory.newLatLngZoom(pos, CameraMirror.CENTER_ZOOM))
                // The SDK follow is **re-armed** here, as `◎` does in [MapPreviewCamera.recenter]:
                // with the SDK recenter button off, this is the only door that can resume the
                // follower after a manual pan (modo paneo), and a centring that left the follow paused
                // would park the map on the point the rider panned to and never follow again.
                map.followMyLocation(
                    GoogleMap.CameraPerspective.TILTED,
                    FollowMyLocationOptions(CameraMirror.CENTER_ZOOM),
                )
            }.onSuccess {
                KoveLog.add("map", "ENTER centra el móvil y rearma el seguidor (zoom ${CameraMirror.CENTER_ZOOM})")
            }.onFailure { e -> KoveLog.add("espejo", "centrar el móvil rechazado: ${e.message}") }
        }

        override fun adoptFraming(s: CamSnap, usable: Boolean, target: LatLng, zoom: Float) {
            if (usable) move(s) else map.moveCamera(CameraUpdateFactory.newLatLngZoom(target, zoom))
        }

        override fun armFollow(zoom: Float) {
            runCatching {
                map.followMyLocation(GoogleMap.CameraPerspective.TILTED, FollowMyLocationOptions(zoom))
            }.onFailure { e ->
                KoveLog.add(
                    "espejo",
                    "el seguidor de la SDK no se pudo armar al despertar (el navigator aún no está " +
                        "initialized, vuelve con la actividad): ${e.message}",
                )
            }
        }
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

        enableMyLocation(map)

        wireSnapped()
        overlay = MapRouteOverlay(map)
        // Las capas GPX del rider (Todo Fase D, D5) se pintan ya: el store emitió al arrancar,
        // antes de que hubiera mapa sobre el que pintarlas (el colector las redibuja después).
        overlay?.drawTracks(MapTrackStore.tracks.value)
        // El encuadre pendiente (campo 2026-12-28): una track importada con el mapa cerrado
        // pidió encuadrar y el pedido se quedó sin mapa donde aplicarse; al nacer el overlay
        // se aplica el pedido pendiente que aún no se haya consumido.
        val pending = KoveState.routesFrame.value
        if (pending.first > appliedFrame && applyFrame(pending.second)) {
            appliedFrame = pending.first
        }
        wireLongPress(map)
        drawRoute()
        wireCameraMirror(map)

        // el **panel de indicaciones** del SDK entra en la banda de arriba y la **carta de tiempo/llegada**
        // en la banda de abajo: la línea de progreso de la izquierda y la carta de radar de la app se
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
        // Las capas GPX del rider (Todo Fase D, D5): el mismo Flow que lee la TFT (norma dura 3);
        // las tracks se pintan debajo de la carretera activa y se redibujan solas cuando el
        // store cambia (importar, esconder, invertir, estilo).
        lifecycleScope.launch {
            MapTrackStore.tracks.collectLatest { list -> overlay?.drawTracks(list) }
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
                if (!KoveState.navRunning.value && KoveRuntime.route.value.isNotEmpty()) overviewAuto()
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
                if (!KoveState.navRunning.value && KoveRuntime.route.value.isNotEmpty()) overviewAuto()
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
                if (!KoveState.navRunning.value && KoveRuntime.route.value.isNotEmpty()) overviewAuto()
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



    /** Waypoints with known coordinates, in order, as line + numbered pins. */
