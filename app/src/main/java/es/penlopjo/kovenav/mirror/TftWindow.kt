package es.penlopjo.kovenav.mirror

import android.content.Context
import android.graphics.PixelFormat
import android.os.Bundle
import android.view.Display
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.widget.FrameLayout
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.navigation.ForceNightMode
import com.google.android.libraries.navigation.NavigationView
import com.google.android.libraries.navigation.StylingOptions
import com.google.android.libraries.navigation.SpeedometerUiOptions
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import androidx.compose.ui.graphics.toArgb
import es.penlopjo.kovenav.ui.theme.GoogleBlue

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
 */
class TftWindow(
    base: Context,
    private val display: Display,
    private val onMapReady: (GoogleMap) -> Unit,
) {

    /** One window context for the TFT display, type 2038. */
    private val windowContext: Context = base
        .createDisplayContext(display)
        .createWindowContext(LayoutParams.TYPE_APPLICATION_OVERLAY, null)

    private val navigationView = NavigationView(windowContext)

    private val root = FrameLayout(windowContext).apply {
        setBackgroundColor(0xff000000.toInt())
        addView(
            navigationView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    private val windowManager =
        windowContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    /** The display this panel targets, for the shell to detect a new mirroring
     *  session (each session creates a new virtual display id). */
    val displayId: Int = display.displayId

    private var created = false
    private var mapRef: GoogleMap? = null
    private var closed = false
    /**
     * NavigationView lifecycle mirrors the host Activity's: `onCreate` → `onStart` →
     * `onResume` → `onPause` → `onStop` → `onDestroy`, each transition exactly once.
     * `show()` only creates it; the shell activity then drives the rest, so a second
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
            LayoutParams.FLAG_KEEP_SCREEN_ON or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        params.gravity = Gravity.TOP or Gravity.START
        // The token is managed by the WindowManager of the window context; `Context`
        // does not expose getWindowToken to apps.
        windowManager.addView(root, params)

        created = true
        navStep("onCreate") { navigationView.onCreate(null) }
        configureUi()
        // onMapReady runs on the main looper: an exception there kills the process
        // (the window opened blank and closed), so it is recorded, not propagated.
        navigationView.getMapAsync { map ->
            mapRef = map
            navStep("onMapReady") { onMapReady(map) }
        }
        KoveState.tftDisplayId.value = displayId
        KoveState.tftWindow.value = "añadida en display $displayId"
        KoveLog.add("TFT", "ventana del mapa añadida a display ${display.displayId}")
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
     * - the theme colour is Google blue, so the SDK cards match the phone screen.
     *
     * Every call is guarded: the SDK throws `ApiIllegalStateException` from its state
     * machine, which on a bike (no PC) means a black panel and a dead process.
     *
     * **Physical test required**: these cards land on the streamed panel, so they have
     * to be checked against the real TFT for overlap with the Kove HUD strips.
     */
    private fun configureUi() {
        navStep("styling") {
            val blue = GoogleBlue.toArgb()
            navigationView.setStylingOptions(
                StylingOptions()
                    .primaryDayModeThemeColor(blue)
                    .primaryNightModeThemeColor(blue)
                    .secondaryDayModeThemeColor(blue)
                    .secondaryNightModeThemeColor(blue),
            )
        }
        navStep("navUi") { navigationView.setNavigationUiEnabled(true) }
        navStep("header") { navigationView.setHeaderEnabled(false) }
        navStep("speedometer") { navigationView.setSpeedometerEnabled(true) }
        navStep("speedLimit") { navigationView.setSpeedLimitIconEnabled(true) }
        navStep("tripProgress") { navigationView.setTripProgressBarEnabled(true) }
        navStep("etaCard") { navigationView.setEtaCardEnabled(true) }
        navStep("recenter") { navigationView.setRecenterButtonEnabled(false) }
        navStep("reportIncident") { navigationView.setReportIncidentButtonEnabled(false) }
        // The Google Maps speedometer, same colours as the phone (white circle / black
        // digits, Google red when over the limit; dark pill + white digits at night).
        // Parameter order: bg day/minor, bg night/minor, text day/minor, text
        // night/minor, then the same four for the over-limit severity.
        navStep("speedometerStyle") {
            navigationView.setSpeedometerUiOptions(
                SpeedometerUiOptions(
                    0xFFFFFFFF.toInt(),
                    0xFF303134.toInt(),
                    0xFF202124.toInt(),
                    0xFFE8EAED.toInt(),
                    0xFFEA4335.toInt(),
                    0xFFC5221F.toInt(),
                    0xFFFFFFFF.toInt(),
                    0xFFFFFFFF.toInt(),
                ),
            )
        }
    }

    /** Activity onStart: the panel becomes visible. */
    fun start() {
        if (!created || closed || started) return
        started = true
        navStep("onStart") { navigationView.onStart() }
    }

    /** Activity onResume: navigation callbacks run. */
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

    /** Activity onPause: stop drawing and guidance updates. */
    fun pause() {
        if (!created || closed || !resumed) return
        resumed = false
        navStep("onPause") { navigationView.onPause() }
    }

    /** Activity onStop: the panel is hidden. */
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
    fun zoomIn() {
        navStep("zoomIn") { mapRef?.moveCamera(CameraUpdateFactory.zoomIn()) }
    }

    fun zoomOut() {
        navStep("zoomOut") { mapRef?.moveCamera(CameraUpdateFactory.zoomOut()) }
    }

    /** Re-centre on the rider: the Kove panel camera can drift after a reroute.
     *  `myLocation` NPEs in the SDK when no fix is known yet, so it is guarded. */
    fun centerOnUser() {
        val loc = runCatching { mapRef?.myLocation }.getOrNull() ?: return
        navStep("centrar") {
            mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 16f))
        }
    }

    fun save(out: Bundle) {
        if (created) navStep("onSaveInstanceState") { navigationView.onSaveInstanceState(out) }
    }

    fun close() {
        if (!created || closed) return
        closed = true
        if (resumed) navStep("onPause") { navigationView.onPause() }
        if (started) navStep("onStop") { navigationView.onStop() }
        navStep("onDestroy") { navigationView.onDestroy() }
        resumed = false
        started = false
        try {
            windowManager.removeView(root)
        } catch (_: Exception) {}
        KoveState.tftWindow.value = "cerrada"
        KoveLog.add("TFT", "ventana del mapa cerrada")
    }

    /** Diagnostic for the log: what the display reports. */
    fun describe(): String =
        "display ${display.displayId} · ${display.width}x${display.height}"
}
