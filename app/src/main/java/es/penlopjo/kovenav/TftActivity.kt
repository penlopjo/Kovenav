package es.penlopjo.kovenav

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.maps.GoogleMap
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.mirror.MapRouteOverlay
import es.penlopjo.kovenav.mirror.MirrorService
import es.penlopjo.kovenav.mirror.TftWindow
import es.penlopjo.kovenav.ui.Prediction
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect

/**
 * Shell of the panel the Kove TFT shows.
 *
 * The map is a window on the virtual display the app owns (see [TftWindow]); this
 * activity lives on the phone screen as a thin status strip, and forwards its
 * lifecycle to the navigation panel, because the Navigation SDK needs an Activity
 * context with a real lifecycle.
 *
 * Launching this activity on the virtual display was rejected by the system
 * ("Permission Denial … launchDisplayId=91" in the app log), so the panel cannot be
 * an activity on that display.
 */
class TftActivity : ComponentActivity() {

    private var panel: TftWindow? = null
    private var mapRef: GoogleMap? = null
    private var overlay: MapRouteOverlay? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // The shell watches the link and closes itself. The service used to send an
        // ACTION_FINISH intent to bring it to the front and finish it, which is a
        // background activity launch: every «Desconectar» showed the shell on the
        // phone screen. Same Flow, no activity launch, no visible jump.
        lifecycleScope.launch {
            KoveState.serviceRunning.collect { running ->
                if (!running) {
                    KoveLog.add("TFT", "mirroring parado: el shell se cierra solo")
                    finish()
                }
            }
        }

        val display = KoveRuntime.tftDisplay
        if (display == null) {
            KoveLog.add("TFT", "no hay display TFT: la actividad se queda vacía")
            setContentView(shell("KoveNav: sin display de la TFT (el mirroring no está activo)"))
            return
        }
        KoveLog.add("TFT", "shell onCreate · display ${display.displayId}")

        panel = createPanel(display)
        // The rider toggles day/night from the phone UI; the panel is the only place
        // that can apply it to the SDK.
        lifecycleScope.launch {
            KoveState.nightMode.collectLatest { on ->
                panel?.setNightMode(on)
                KoveLog.add("TFT", "estilo ${if (on) "nocturno" else "diurno"} aplicado al panel")
            }
        }
        setContentView(shell("KoveNav enviando el mapa a la TFT · ${panel?.describe() ?: "sin panel"}"))
    }

    /**
     * The shell is `singleInstance`, so restarting mirroring lands here, not in
     * `onCreate`: each mirroring session creates a **new** virtual display id, and a
     * window added to the old display stays there, invisible (the TFT showed nothing
     * while the phone window sat blank). The panel is rebuilt on the new display.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val display = KoveRuntime.tftDisplay ?: return
        val old = panel?.displayId
        if (panel != null && panel?.displayId == display.displayId) {
            KoveLog.add("TFT", "shell reutilizado · display ${display.displayId}")
            return
        }
        KoveLog.add(
            "TFT",
            "display nuevo ${display.displayId} (antes $old): la ventana se reconstruye",
        )
        panel?.close()
        panel = null
        KoveRuntime.panel = null
        panel = createPanel(display)
        panel?.setNightMode(KoveState.nightMode.value)
        // The activity is already started/resumed here, so the new panel needs the
        // transitions the activity already went through.
        panel?.start()
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) panel?.resume()
    }

    /** Adds the panel window to [display]; null when the window is rejected. */
    private fun createPanel(display: android.view.Display): TftWindow? {
        val p = TftWindow(this, display) { map -> configureMap(map) }
        try {
            p.show()
            KoveRuntime.panel = p
            KoveLog.add("TFT", "panel activo en ${p.describe()}")
            return p
        } catch (e: Exception) {
            KoveLog.add(
                "TFT",
                "show() falló (${e.javaClass.simpleName}): ${e.message} " +
                    "(permiso de superposición)",
            )
            finish()
            return null
        }
    }

    /** The activity's own window on the phone screen: one status line. */
    private fun shell(text: String): FrameLayout = FrameLayout(this).apply {
        val label = TextView(this@TftActivity)
        label.text = text
        label.setPadding(24, 24, 24, 24)
        addView(label)
    }

    private fun configureMap(map: GoogleMap) {
        try {
            // The Kove HUD paints its own strips over the video (the turn arrow at the
            // top, the bike data at the bottom): the camera padding keeps the blue dot
            // and the route inside the strip the rider actually sees.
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
            KoveLog.add("TFT", "mapa listo (padding top ${MirrorService.TFT_HEIGHT / 8} · bottom ${MirrorService.TFT_HEIGHT / 4} px)")
        } catch (e: Exception) {
            KoveLog.add("TFT", "ajustes del mapa rechazados por el SDK: ${e.message}")
        }

        // The blue dot and the follow camera need two things, not one: the location
        // permission and a `Navigator` built by `NavigationApi.getNavigator`.
        // `followMyLocation` throws `ApiIllegalStateException` ("Navigator must be
        // initialized to follow location") when the navigator is not ready, which
        // crashed the shell: the window opened blank and the process died. The
        // callback runs when the navigator exists, and `followUser` is guarded.
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            KoveLog.add("TFT", "sin permiso de ubicación: el mapa no sigue al usuario")
            return
        }
        val nav = KoveRuntime.nav
        if (nav != null) nav.onNavigatorReady { followUser(map) } else followUser(map)

        // The planned route is drawn on the panel, and redrawn when a waypoint is
        // added/removed or its coordinates arrive from Places.
        mapRef = map
        overlay = MapRouteOverlay(map)
        KoveRuntime.frameRoute = { drawRoute() }
        drawRoute()
        lifecycleScope.launch {
            combine(KoveRuntime.route, RouteStore.coords) { route, _ -> route }
                .collect { route -> drawRoute(route) }
        }
        // The phone preview's map-type bar moves the TFT map too: same Flow, no polling.
        lifecycleScope.launch {
            KoveState.mapType.collectLatest { t ->
                runCatching { mapRef?.setMapType(t) }
            }
        }
        // The traffic layer the rider switches on the phone shows on the TFT as well.
        lifecycleScope.launch {
            KoveState.trafficEnabled.collectLatest { on ->
                runCatching { mapRef?.isTrafficEnabled = on }
            }
        }
        // Once guidance runs, the SDK paints the route over the roads: the manual
        // overlay steps aside so the two lines do not stack.
        lifecycleScope.launch {
            KoveState.navRunning.collectLatest { running ->
                if (running) overlay?.releaseForGuidance() else drawRoute()
            }
        }
        // The gray trail already driven, from the 1 Hz feed: the same Google Maps
        // look as the phone, on the panel.
        lifecycleScope.launch {
            KoveState.traveledRoute.collectLatest { pts -> overlay?.paintTraveled(pts) }
        }
    }

    /** Waypoints with known coordinates, in order, as line + markers. */
    private fun drawRoute(route: List<Prediction> = KoveRuntime.route.value) {
        val o = overlay ?: return
        val labelled = route.filter { RouteStore.coords.value[it.placeId] != null }
        val pts = labelled.map { RouteStore.coords.value[it.placeId]!! }
        if (pts.isEmpty()) {
            KoveLog.add("route", "la ruta de la TFT aún no tiene coordenadas (${route.size} waypoint(s))")
            return
        }
        o.draw(pts, labelled.map { it.primary })
    }

    private fun followUser(map: GoogleMap) {
        try {
            map.isMyLocationEnabled = true
            map.followMyLocation(GoogleMap.CameraPerspective.TILTED)
            KoveLog.add("TFT", "el mapa sigue al usuario (punto azul + cámara)")
        } catch (e: SecurityException) {
            KoveLog.add("TFT", "capa de ubicación denegada: ${e.message}")
        } catch (e: Exception) {
            KoveLog.add("TFT", "followMyLocation rechazado por el SDK: ${e.message}")
        }
    }

    override fun onStart() {
        super.onStart()
        KoveLog.add("TFT", "shell onStart")
        panel?.start()
    }

    override fun onResume() {
        super.onResume()
        KoveLog.add("TFT", "shell onResume")
        panel?.resume()
    }

    override fun onPause() {
        KoveLog.add("TFT", "shell onPause")
        super.onPause()
        // The panel is NOT paused here: the map must keep drawing on the virtual
        // display while the rider uses the phone UI, and the encoder only emits
        // frames for content that is being rendered. Pausing the NavView froze the
        // stream (frames=0) and the TFT stayed on "connecting".
    }

    override fun onStop() {
        KoveLog.add("TFT", "shell onStop")
        super.onStop()
        // Same reason as onPause: the panel stays alive during mirroring.
    }

    override fun onSaveInstanceState(outState: Bundle) {
        panel?.save(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        panel?.close()
        panel = null
        KoveRuntime.panel = null
        KoveRuntime.frameRoute = null
        super.onDestroy()
    }
}
