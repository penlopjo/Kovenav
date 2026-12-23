package es.penlopjo.kovenav.mirror

import android.content.Context
import android.content.res.Configuration
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.CamSnap
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.AdaptiveZoom
import es.penlopjo.kovenav.core.RideZoom
import es.penlopjo.kovenav.core.RouteStore
import kotlinx.coroutines.CoroutineScope
import kotlin.math.max
import kotlin.math.log2

/**
 * The panel with **no window**: the same view tree [TftPanelOverlay] the rider sees on the
 * TFT, plus the camera the handlebar moves, painted by [TftFrameSource] on the encoder
 * surface.
 *
 * This is the path that keeps the bike screen alive with the phone in the pocket. The
 * measured facts it replaces: `screencap` of the virtual `KoveNavTft` was 100 % black
 * pixels 12 s after `POWER` while the log kept saying `pantalla TFT ON (pinta)`;
 * `lockCanvas` on the encoder input surface returned `null` (the surface belongs to the
 * compositor); `ImageReader` published no image when the app painted. With no display and no
 * compositor in the chain, the app owns the surface and paints with the phone asleep.
 *
 * The camera is plain numbers. In the display mode the panel camera lives inside the panel
 * `NavView`, and every press moves a real GoogleMap; here the camera is a snapshot this class
 * keeps, stepped with the same math [MapCentre] gives the phone, and published through
 * [CameraMirror.publishPanel], so the ownership rule (the panel drives while the phone
 * sleeps, the phone takes the camera back on waking) is written once, in [CameraMirror].
 *
 * The view tree needs the TFT density, not the phone's: `createConfigurationContext(320 dpi)`
 * gives density 2,0, which is what the panel scale is calibrated against.
 *
 * **Physical test required**: the letters, the ring and the tiles of this tree land on the
 * Kove screen (600x1024 at 320 dpi). The bench proved the pixels arrive; letter size under
 * sunlight and the ring under gloves are measured on the bike.
 */
class TftPaintPanel(base: Context, scope: CoroutineScope) : CameraMirror.PanelMirror, TftPanelControl {

    /** The TFT metrics for the view tree: density 2,0 (320 dpi), not the phone's. */
    private val ctx = base.createConfigurationContext(
        Configuration().apply { densityDpi = MirrorService.TFT_DPI },
    )

    /** The planning UI as a view tree the frame source draws. It carries the ring. */
    val panel = TftPanelOverlay(ctx).apply { wireUi(scope) }

    /** The ring screen door, the same host `TftWindow` creates for its window. */
    private val ringHost = RemoteUiScreen(RemoteUiFocus.OWNER_TFT, panel, ctx, scope)

    init {
        // The tree of this class is mounted **without a window**: the frame source draws it into a
        // bitmap, so `isAttachedToWindow` is false for every control. `RingMount` answers with the
        // mounted tree, and the flag is the door that says the tree is alive. The field of 2026-11-24
        // measured the absence of this door: `syncRing` vació las llaves de la TFT
        // (`mando: modo UI: pantalla de la moto no registra controles en pantalla`) y `paintRing` no
        // pintó ningún anillo, y el jinete leyó *no se marcan los iconos activos en modo UI*.
        panel.ring.treeLive = true
        KoveLog.add(
            "TFT",
            "árbol del pintado montado sin ventana: las llaves de la TFT entran en el anillo por la " +
                "puerta del árbol, no por la adjunción de una ventana",
        )
    }

    private var cam: CamSnap? = null
    private val motionHandler = Handler(Looper.getMainLooper())
    private var motion: Runnable? = null
    private var motionTarget: CamSnap? = null
    private var followUpdates = 0
    private var motionSteps = 0
    private var motionSnaps = 0
    private var repeatedTargets = 0
    private var longestMotionGap = 0L
    private var lastMotionStepAt = 0L
    private var lastPhonePushAt = 0L

    /** The paint loop is kicked when the camera moves: a handlebar press must reach the encoder on the
     *  next millisecond, not on the next 33 ms tick. The service installs the door (the loop lives
     *  there), and the step calls it. */
    var onCamera: (() -> Unit)? = null

    /** The camera the frame source paints. Null until the first camera arrives. */
    fun camera(): CamSnap? = cam

    /**
     * The first framing of the paint path, taken from the shared position. Without a camera the tile
     * engine has nothing to ask (`pantalla 0 · z 0 · conexiones 0`, `última tesela ninguna`) and the
     * frame the encoder sends is the panel over a black map — which is what the rider calls
     * `pantalla negra`. The service seeds it when the paint path starts, so the bike screen has a map
     * from the first frame even with the mirror camera off and the phone awake.
     */
    fun seedCamera() {
        if (cam != null) return
        val previous = CameraMirror.panelCam.value ?: CameraMirror.phoneCam.value
        if (previous != null) {
            step(previous.lat, previous.lng, previous.zoom, previous.bearing, previous.tilt)
            KoveLog.add("map", "el pintado recupera la cámara anterior de la TFT")
            return
        }
        val pos = KoveState.position.value ?: run {
            KoveLog.add("map", "el panel no tiene cámara: el GPS aún no ha llegado")
            return
        }
        step(pos.latitude, pos.longitude, CameraMirror.CENTER_ZOOM, 0f, CameraMirror.FOLLOW_TILT)
        KoveLog.add(
            "map",
            "el panel pinta su propia cámara en el rider (zoom ${"%.1f".format(CameraMirror.CENTER_ZOOM)})",
        )
    }

    /** A camera published by the phone: adopt it, and publish it back so the mirror converges.
     *  [CameraMirror.publishPanel] pushes to the phone only while the panel owns, so this is no echo. */
    override fun applyMirror(s: CamSnap) {
        stopMotion()
        cam = s
        // La copia del móvil a la TFT es una puerta del rider (norma dura 5): sin esta línea el
        // campo no puede distinguir «la TFT copió y mandó mal» de «la copia nunca llegó».
        KoveLog.add(
            "espejo",
            "la TFT copia la cámara del móvil (zoom ${"%.1f".format(s.zoom)}, rumbo ${"%.0f".format(s.bearing)})",
        )
        CameraMirror.publishPanel(s, false)
    }

    /** The panel's own follow, painted by hand: heading-up like Google Maps — the map turns with
     *  the rider only when the bike moves, because a stopped bike with a wandering GPS bearing
     *  would spin the map. */
    override fun followTo(loc: Location) {
        setFollowAnchor(true)
        followUpdates++
        val prev = cam
        val bearing = if (loc.speed > 1.5f) ((loc.bearing % 360f) + 360f) % 360f else (prev?.bearing ?: 0f)
        val targetZoom = AdaptiveZoom.zoom(prev?.zoom ?: RideZoom.NORMAL_ZOOM, loc.speed)
        val target = CamSnap(loc.latitude, loc.longitude, targetZoom,
            bearing, CameraMirror.FOLLOW_TILT, CameraMirror.FROM_PANEL)
        if (motion != null && target == motionTarget) {
            repeatedTargets++
            return
        }
        stopMotion()
        if (prev == target) return
        if (prev == null || !PaintCameraMotion.shouldAnimate(prev, target)) {
            motionSnaps++
            step(target.lat, target.lng, target.zoom, target.bearing, target.tilt)
            return
        }
        val start = SystemClock.elapsedRealtime()
        lastMotionStepAt = 0L
        val animation = object : Runnable {
            override fun run() = tftTrace("KoveNav TFT motion step") {
                val now = SystemClock.elapsedRealtime()
                if (lastMotionStepAt != 0L) longestMotionGap = max(longestMotionGap, now - lastMotionStepAt)
                lastMotionStepAt = now
                motionSteps++
                val fraction = (now - start).toFloat() / PaintCameraMotion.DURATION_MS
                val next = PaintCameraMotion.interpolate(prev, target, fraction)
                if (fraction < 1f) motionHandler.postDelayed(this, MirrorService.PAINT_INTERVAL_MS)
                else {
                    motion = null
                    motionTarget = null
                }
                val pushPhone = fraction >= 1f || now - lastPhonePushAt >= 300L
                if (pushPhone) lastPhonePushAt = now
                step(next.lat, next.lng, next.zoom, next.bearing, next.tilt, pushPhone)
            }
        }
        motion = animation
        motionTarget = target
        motionHandler.post(animation)
    }

    internal fun motionDiagnostics(): String {
        val result = "posiciones $followUpdates · pasos $motionSteps · saltos $motionSnaps · " +
            "destinos repetidos $repeatedTargets · mayor intervalo $longestMotionGap ms"
        followUpdates = 0
        motionSteps = 0
        motionSnaps = 0
        repeatedTargets = 0
        longestMotionGap = 0L
        return result
    }

    override fun zoomIn() = stepZoom(1f)
    override fun zoomOut() = stepZoom(-1f)

    override fun centerOnUser() {
        stopMotion()
        RideZoom.clearManual()
        val pos = KoveState.position.value ?: run {
            KoveLog.add("map", "◎ en la TFT sin posición: el GPS aún no ha llegado")
            return
        }
        val prev = cam
        setFollowAnchor(true)
        val zoom = AdaptiveZoom.zoomForCenter(prev?.zoom ?: RideZoom.NORMAL_ZOOM)
        step(pos.latitude, pos.longitude, zoom, prev?.bearing ?: 0f, prev?.tilt ?: CameraMirror.FOLLOW_TILT)
        KoveLog.add("map", "la TFT centra en el rider (zoom ${"%.1f".format(zoom)})")
    }

    override fun northUp() {
        stopMotion()
        val c = cam ?: return
        step(c.lat, c.lng, c.zoom, 0f, c.tilt)
        KoveLog.add("map", "la cámara de la TFT vuelve al norte")
    }

    /**
     * `Ver ruta` in the paint mode: the camera that frames the route. The SDK `overview()` needs
     * a live navigator and an activity, so this uses the bounds [MapCentre.frameOf] grows around
     * the envelope and the stops, and the zoom that puts that span inside the screen.
     */
    override fun frameNow() {
        stopMotion()
        val pts = framePoints()
        if (pts.isEmpty()) {
            KoveLog.add("route", "la TFT no encuadra: no hay ruta ni stops")
            return
        }
        setFollowAnchor(false)
        val hasRoad = KoveState.routeEnvelope.value.isNotEmpty()
        val b = MapCentre.frameOf(
            pts,
            marginFraction = if (hasRoad) 0.05f else 0.18f,
            minDeg = if (hasRoad) 0.004 else 0.02,
        )
        val sw = b.southwest
        val ne = b.northeast
        val span = max(ne.latitude - sw.latitude, norm(ne.longitude - sw.longitude))
        val z = zoomForSpan(span.toFloat())
        val c = cam
        step((ne.latitude + sw.latitude) / 2.0, (ne.longitude + sw.longitude) / 2.0, z, c?.bearing ?: 0f, c?.tilt ?: CameraMirror.FOLLOW_TILT)
        KoveLog.add("route", "la TFT encuadra ${pts.size} punto(s) (zoom ${"%.1f".format(z)}, span ${"%.4f".format(span)})")
    }

    override fun panBy(dRow: Int, dCol: Int) {
        stopMotion()
        val c = cam ?: run {
            KoveLog.add("map", "paneo de la TFT sin cámara: la primera cámara aún no ha llegado")
            return
        }
        val t = MapCentre.panTarget(c, dRow, dCol)
        KoveLog.add(
            "map",
            "paneo del panel (zoom ${"%.1f".format(c.zoom)}) → ${"%.5f".format(t.latitude)}, ${"%.5f".format(t.longitude)}",
        )
        step(t.latitude, t.longitude, c.zoom, c.bearing, c.tilt)
    }

    override fun describe(): String =
        "pintado por la app ${MirrorService.TFT_WIDTH}x${MirrorService.TFT_HEIGHT} · zoom ${"%.1f".format(cam?.zoom ?: 0f)}"

    override fun close() {
        stopMotion()
        CameraMirror.detachPanel(this)
        if (KoveRuntime.panel === this) KoveRuntime.panel = null
        // The tree is no longer mounted: its keys leave the ring, so `●` cannot press a chip of a
        // screen that is gone, and `paintRing` paints nothing on a tree that is not drawn.
        panel.ring.treeLive = false
        ringHost.close()
    }

    // ---------------------------------------------------------------- the steps

    private fun stepZoom(dz: Float) {
        stopMotion()
        RideZoom.markManual(SystemClock.elapsedRealtime())
        val c = cam ?: run {
            KoveLog.add("map", "zoom en la TFT sin cámara: la primera cámara aún no ha llegado")
            return
        }
        step(c.lat, c.lng, (c.zoom + dz).coerceIn(3f, 21f), c.bearing, c.tilt)
    }

    private fun step(lat: Double, lng: Double, zoom: Float, bearing: Float, tilt: Float, pushPhone: Boolean = true) {
        cam = CamSnap(lat, lng, zoom, ((bearing % 360f) + 360f) % 360f, tilt, CameraMirror.FROM_PANEL)
        CameraMirror.publishPanel(cam, true, pushPhone)
        onCamera?.invoke()
    }

    private fun stopMotion() {
        motion?.let { motionHandler.removeCallbacks(it) }
        motion = null
        motionTarget = null
    }

    private fun setFollowAnchor(follow: Boolean) {
        if (panel.followAnchor == follow) return
        panel.followAnchor = follow
        KoveLog.add("mapa", if (follow) "la TFT vuelve al tercio inferior del mapa visible" else "la TFT encuadra la ruta en el centro visible")
        panel.invalidateTagged("centro-del-mapa")
    }

    /** The points to frame: the road the SDK published, plus the stops on screen. Same rule as the
     *  phone's framing — the envelope fits with a small margin, the stops alone need a bigger one. */
    private fun framePoints(): List<LatLng> =
        KoveState.routeEnvelope.value + RouteStore.pointsOf(RouteStore.load(panel.context)).map {
            LatLng(it.first, it.second)
        }

    /** One screen at zoom z covers `360 / 2^z` degrees of latitude, so the zoom that fits a span
     *  is `log2(360 / span)`, clamped to the map zooms. */
    private fun zoomForSpan(span: Float): Float =
        (log2(360.0 / max(span.toDouble(), 0.001))).toFloat().coerceIn(3f, 21f)

    private fun norm(d: Double): Double = ((d + 540.0) % 360.0) - 180.0
}
