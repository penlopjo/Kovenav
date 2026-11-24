package es.penlopjo.kovenav.core

import android.location.Location
import android.os.SystemClock
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.FollowMyLocationOptions
import com.google.android.gms.maps.model.LatLng
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.abs

/**
 * The map camera as numbers that can be compared. `CameraPosition` has no usable
 * equality, and the mirror has to answer "is this camera already the same?" twenty
 * times a second, so the snapshot is plain numbers plus who moved it.
 */
data class CamSnap(
    val lat: Double,
    val lng: Double,
    val zoom: Float,
    val bearing: Float,
    val tilt: Float,
    /** The screen that moved the camera: [FROM_PHONE] / [FROM_PANEL]. Echo suppression. */
    val from: Int,
)

/**
 * One camera, two screens: the phone map and the TFT panel show the **same camera**.
 *
 * The TFT is not a touch screen, so the only doors are the phone screen (while it is
 * awake) and the handlebar keys. That is what fixes the ownership rule:
 *
 * - [OWNER_PHONE]: the rider pans/zooms on the phone, and the panel copies the camera
 *   within ~100 ms, so the TFT shows what the phone is doing while a route is built;
 * - [OWNER_PANEL]: the phone sleeps (screen off, in a pocket). The panel drives its own
 *   camera from the shared position, and the keys act on it. A phone nobody can see
 *   must not drag a live map with the camera it had when it went to sleep.
 *
 * **Echo suppression is a stamp, not a flag.** Every snapshot records the screen that
 * moved the camera, and a screen never applies a snapshot it published. A mirrored move
 * makes the receiving map publish its own camera, so without the stamp the two maps push
 * each other at 60 Hz forever (the map jittered on both screens).
 *
 * **Only the owner moves the other screen.** The panel publishes its camera at 1 Hz (its
 * own follow, the SDK navigation camera), and that camera reaches the phone map **only
 * while the panel owns it** (the phone sleeping). With the phone owning, the panel is the
 * copier and never pushes back: in the field the panel was pushing its own camera onto the
 * phone map, so the phone map the rider was looking at moved by itself, the pan the rider
 * made was answered by the panel, and the SDK follow never settled on the rider.
 *
 * The panel does **not** use the SDK `followMyLocation`: the SDK follow camera re-centres
 * on the rider at 1 Hz and a mirrored move at 10 Hz fights it, so the panel camera
 * oscillated between the rider and the phone. The follow on the panel is painted by hand
 * ([followPanel]) and only runs while the panel owns the camera. The phone keeps the SDK
 * follow: it is the screen the rider touches, and Google Maps' own pause-on-pan behaviour
 * is what publishes the manual moves.
 *
 * **Physical test required**: the mirrored camera lands on the Kove TFT, whose top and
 * bottom strips are the bike HUD, so the panel camera has its own padding. Check the
 * mirrored framing against the real screen, not the emulator.
 */
object CameraMirror {

    const val FROM_PHONE = 1
    const val FROM_PANEL = 2
    const val OWNER_PHONE = 0
    const val OWNER_PANEL = 1

    /** ~10 Hz: a move every 100 ms reads as smooth; at 60 Hz it is only TCP noise. */
    private const val PUBLISH_MS = 90L
    // Epsilons the eye cannot see. A move below them is not sent, so the mirror stays
    // quiet when both maps already agree (this is what ends the echo).
    private const val EPS_POS = 1e-6 // ~0.11 m
    private const val EPS_ZOOM = 0.04f
    private const val EPS_ANGLE = 1.5f
    /** The SDK's TILTED perspective is ~45°; the hand-made follow keeps the same look. */
    const val FOLLOW_TILT = 45f
    /** The zoom a re-centre lands at (the phone's `FollowMyLocationOptions(16f)`). */
    const val CENTER_ZOOM = 16f

    /** The panel framing the phone is allowed to adopt on waking. The panel follow keeps
     *  the zoom it was handed, so a `zoom −` on the phone before the phone slept came back
     *  in the field log as a whole-country view on waking (`zoom 4,8`): the rider read it
     *  as the map moving by itself and losing them. Below this zoom the framing is not a
     *  map to ride on, so waking re-centres on the rider at [CENTER_ZOOM]. */
    const val MIN_ADOPT_ZOOM = 12f

    /** How far (in degrees, ~2 km at this scale) the panel camera may be from the rider
     *  for its framing to be adopted by the phone. */
    const val MAX_ADOPT_DEG = 0.02

    /** Which screen drives the camera. The phone takes it when its screen wakes. */
    val owner = MutableStateFlow(OWNER_PANEL)

    /** The cameras as published, for the log and the UI: one line per screen. */
    val phoneCam = MutableStateFlow<CamSnap?>(null)
    val panelCam = MutableStateFlow<CamSnap?>(null)

    /** When a camera move was published, in `elapsedRealtime()`. The encoder stamps the frame that
     *  carries it ([PresentationEncoder.lagLine]), so the field log shows the ms from the phone map
     *  moving to the frame leaving on the wire — the phone half of the lag the rider feels. */
    @Volatile var lastPublishAt = 0L
        private set

    /** What the panel must implement: apply a phone camera, and paint its own follow. */
    interface PanelMirror {
        fun applyMirror(s: CamSnap)
        fun followTo(loc: Location)
    }

    private var phoneMapRef: GoogleMap? = null
    private var panelRef: PanelMirror? = null
    private var followPanel = false
    private var lastPhone = 0L
    private var lastPanel = 0L

    /** The phone map joins the mirror (called when the map is ready). */
    fun attachPhone(map: GoogleMap) {
        phoneMapRef = map
        // A phone the rider can see owns the camera.
        owner.value = OWNER_PHONE
        phoneCam.value = snapOf(map)
        KoveLog.add("espejo", "el móvil manda la cámara (mapa unido al espejo)")
    }

    fun detachPhone() {
        phoneMapRef = null
        owner.value = OWNER_PANEL
    }

    /** The panel window joins the mirror. It follows only when no phone owns. */
    fun attachPanel(p: PanelMirror) {
        panelRef = p
        if (phoneMapRef == null) owner.value = OWNER_PANEL
        followPanel = owner.value == OWNER_PANEL
        KoveLog.add(
            "espejo",
            "panel unido: la cámara la manda ${if (owner.value == OWNER_PHONE) "el móvil" else "la TFT"}",
        )
    }

    fun detachPanel(p: PanelMirror) {
        if (panelRef === p) panelRef = null
    }

    fun phoneOwns(): Boolean = owner.value == OWNER_PHONE && phoneMapRef != null

    fun snapOf(map: GoogleMap): CamSnap? {
        val cp = runCatching { map.cameraPosition }.getOrNull() ?: return null
        val t = cp.target ?: return null
        return CamSnap(t.latitude, t.longitude, cp.zoom, cp.bearing, cp.tilt, 0)
    }

    fun cameraOf(s: CamSnap): CameraPosition = CameraPosition(
        LatLng(s.lat, s.lng),
        s.zoom.coerceIn(3f, 21f),
        s.tilt.coerceIn(0f, 75f),
        ((s.bearing % 360f) + 360f) % 360f,
    )

    /** Two cameras the rider cannot tell apart: the mirror is silent below this. */
    fun agrees(a: CamSnap?, b: CamSnap): Boolean {
        a ?: return false
        return abs(a.lat - b.lat) < EPS_POS &&
            abs(a.lng - b.lng) < EPS_POS &&
            abs(a.zoom - b.zoom) < EPS_ZOOM &&
            abs(a.bearing - b.bearing) < EPS_ANGLE &&
            abs(a.tilt - b.tilt) < EPS_ANGLE
    }

    /** A camera move on the phone: publish, and push the panel. `force` = camera idle. */
    fun publishPhone(s: CamSnap?, force: Boolean) {
        s ?: return
        if (!KoveState.mirrorOn.value) return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastPhone < PUBLISH_MS) return
        lastPhone = now
        lastPublishAt = now
        val stamped = s.copy(from = FROM_PHONE)
        phoneCam.value = stamped
        panelRef?.applyMirror(stamped)
    }

    /**
     * A camera move on the panel: publish it, and push the phone **only when the panel
     * owns the camera**.
     *
     * This is the rule the field test broke. With `owner == OWNER_PHONE`, the panel is the
     * copier: the phone is the screen the rider touches, and every panel camera (the panel
     * follow at 1 Hz, the SDK navigation camera on the panel) was being pushed onto the
     * phone map, so the visible map moved by itself, the pan the rider made was answered by
     * the panel, and the SDK follow never settled on the rider. When the panel owns, the
     * phone is sleeping (not visible), so pushing it keeps the framing the phone will adopt
     * on waking.
     */
    fun publishPanel(s: CamSnap?, force: Boolean) {
        s ?: return
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastPanel < PUBLISH_MS) return
        lastPanel = now
        lastPublishAt = now
        val stamped = s.copy(from = FROM_PANEL)
        // **The panel camera exists with the mirror camera off.** `mirrorOn` is the escape hatch of two
        // independent maps: the phone camera must not reach the panel, and the panel camera must not
        // reach the phone. It is not a rule about the bike screen having a map. Measured in the field
        // (2026-11-22 21:58, the chip `espejo de cámara apagado` left from 20:12): `publishPanel`
        // returned at the gate, `panelCam` stayed null, `TftFrameSource` had no camera to draw, the tile
        // engine never asked (`pantalla 0 · z 0 · conexiones 0`), and the Kove screen got 334 KB of
        // panel painted over a black map. The camera is published always; only the push is gated.
        panelCam.value = stamped
        if (panelPushesPhone(KoveState.mirrorOn.value, owner.value)) applyToPhone(stamped)
    }

    /** One rule, one place: the panel pushes the phone **only** when the mirror camera is on and the
     *  panel owns the camera. `CameraMirrorRuleTest` fixes the table. */
    fun panelPushesPhone(mirrorOn: Boolean, owner: Int): Boolean =
        mirrorOn && owner == OWNER_PANEL

    fun applyToPhone(s: CamSnap) {
        val map = phoneMapRef ?: return
        // The echo rule: the phone never applies its own snapshot.
        if (s.from == FROM_PHONE) return
        if (agrees(snapOf(map), s)) return
        runCatching { map.moveCamera(CameraUpdateFactory.newCameraPosition(cameraOf(s))) }
            .onFailure { e -> KoveLog.add("espejo", "el móvil no copió la cámara de la TFT: ${e.message}") }
            .onSuccess { lastPublishAt = SystemClock.elapsedRealtime() }
            .onSuccess { phoneCam.value = s.copy(from = FROM_PHONE) }
    }

    /**
     * The phone wakes (screen on, the map in front): it takes the camera back.
     *
     * The panel framing is adopted only when it is a framing the rider can ride on: near
     * the rider, and not zoomed out to a continent. In the field log, waking handed the
     * phone `zoom 4,8` and `zoom 13,3`, the zoom the panel had been left with, so the map
     * jumped away from the rider exactly when the rider looked at it. Below the limits,
     * waking re-centres on the rider at [CENTER_ZOOM] and the log says why.
     *
     * The SDK follow is re-armed at the zoom adopted, so waking continues the framing
     * instead of jumping back to 16.
     */
    fun onPhoneResume() {
        KoveState.phoneAwake.value = true
        owner.value = OWNER_PHONE
        followPanel = false
        val map = phoneMapRef ?: return
        val s = panelCam.value ?: return
        val pos = KoveState.position.value
        val near = pos == null ||
            abs(s.lat - pos.latitude) + abs(s.lng - pos.longitude) < MAX_ADOPT_DEG
        val usable = near && s.zoom >= MIN_ADOPT_ZOOM
        // **Snap, not a sweep.** The field log counted seven `duerme → adopta` cycles in two minutes
        // (the screen timeout in the pocket): each waking animated a one-second camera flight, the
        // flight published its camera at 10 Hz, and the panel copied every step of the flight. The
        // rider read that as the map moving by itself and arriving late on the TFT. Waking is a
        // state change, not a show: the framing is placed, and the frames that follow are the ride.
        val zoom = if (usable) s.zoom else CENTER_ZOOM
        val target = if (usable) LatLng(s.lat, s.lng)
        else pos?.let { LatLng(it.latitude, it.longitude) } ?: LatLng(s.lat, s.lng)
        runCatching {
            if (usable) map.moveCamera(CameraUpdateFactory.newCameraPosition(cameraOf(s)))
            else map.moveCamera(CameraUpdateFactory.newLatLngZoom(target, zoom))
        }.onFailure { e ->
            KoveLog.add("espejo", "el encuadre al despertar no se pudo poner: ${e.message}")
        }.onSuccess {
            KoveLog.add(
                "espejo",
                if (usable) "el móvil adopta la cámara de la TFT (zoom ${"%.1f".format(s.zoom)})"
                else "el móvil vuelve al rider: la cámara de la TFT no era adoptable (zoom " +
                    "${"%.1f".format(s.zoom)}, centro ${"%.5f".format(s.lat)},${"%.5f".format(s.lng)})",
            )
        }
        // The SDK follower is armed **apart** from the framing. With the phone asleep in the pocket the
        // navigator is not initialized, and `followMyLocation` answers `Navigator must be initialized`;
        // that is the SDK's beat (the navigator comes back with the activity), not a failed wake, so the
        // line names the follower. The framing the rider needs is the one put above.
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

    /** The phone sleeps (screen off, another app in front): the panel drives. */
    fun onPhonePause() {
        KoveState.phoneAwake.value = false
        owner.value = OWNER_PANEL
        followPanel = true
        // The map on the TFT is the window the service owns in [TftWindow], not the paused activity, so
        // the NavView stays resumed and can keep painting with the phone in the pocket. What kills the
        // picture is the **display state**: when the device goes idle Android puts the virtual display in
        // OFF, the surface receives nothing, and the log shows `frames` frozen with `vídeo=true`. The
        // `pantalla TFT` field of the `svc` line is the number that tells which of the two is happening.
        KoveLog.add(
            "espejo",
            "el móvil duerme: la TFT manda su cámara · la ventana del panel sigue viva (la manda el " +
                "servicio), así que si la TFT se queda negra la causa es la display en OFF, no la ventana",
        )
    }

    /**
     * The panel's own location feed. When the phone sleeps, its road-snapped listener is
     * paused with the activity, so the panel's feed keeps [KoveState.position] alive for
     * the radar watch, the progress bar and the cards, and paints the follow camera.
     */
    fun panelLocation(loc: Location?) {
        loc ?: return
        // The panel paints its own camera when it owns, **and** when the mirror camera is off: in that
        // case the phone camera is deliberately not shared, so a rider with the phone in the pocket (or
        // with the mirror chip off) has no other feed for the bike screen.
        if (owner.value != OWNER_PANEL && KoveState.mirrorOn.value) return
        val prev = KoveState.position.value
        if (prev == null || abs(prev.latitude - loc.latitude) + abs(prev.longitude - loc.longitude) > 1e-7) {
            KoveState.position.value = LatLng(loc.latitude, loc.longitude)
        }
        // The heading the fix carries turns the arrow of the panel map: the point is the road, the
        // arrow is the direction, and the panel feed is the only one the bike screen has when the
        // phone sleeps.
        KoveState.publishBearing(loc.bearing, loc.speed)
        if (followPanel || !KoveState.mirrorOn.value) panelRef?.followTo(loc)
    }

    /** Handlebar keys on the phone map, the owner: one zoom step. */
    fun phoneZoom(zoomIn: Boolean) {
        val map = phoneMapRef ?: return
        runCatching {
            map.animateCamera(if (zoomIn) CameraUpdateFactory.zoomIn() else CameraUpdateFactory.zoomOut())
        }.onFailure { e -> KoveLog.add("espejo", "zoom del móvil rechazado: ${e.message}") }
    }

    /** Handlebar ENTER on the phone map: re-centre on the shared position. */
    fun phoneCenter() {
        val map = phoneMapRef ?: return
        // The position is published from the raw GPS fix while planning (see
        // [MapPreviewCamera.enablePositionArrow]) and from the road-snapped feed while guiding, so
        // ENTER has a point to go to in both modes. The press used to leave no trace: the log
        // showed `tecla ENTER → centrarse en el usuario` with no camera line behind it.
        val pos = KoveState.position.value ?: run {
            KoveLog.add("map", "ENTER sin posición: el GPS aún no ha llegado")
            return
        }
        runCatching {
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(pos, CENTER_ZOOM))
            // The SDK follow is **re-armed** here, as `◎` does in [MapPreviewCamera.recenter]:
            // with the SDK recenter button off, this is the only door that can resume the
            // follower after a manual pan (modo paneo), and a centring that left the follow paused
            // would park the map on the point the rider panned to and never follow again.
            map.followMyLocation(GoogleMap.CameraPerspective.TILTED, FollowMyLocationOptions(CENTER_ZOOM))
        }
            .onSuccess { KoveLog.add("map", "ENTER centra el móvil y rearma el seguidor (zoom $CENTER_ZOOM)") }
            .onFailure { e -> KoveLog.add("espejo", "centrar el móvil rechazado: ${e.message}") }
    }

    /**
     * The pan door of the phone map (modo mapa(paneo), see [MapCentre]): the centre of the **live**
     * camera plus a value that depends on the zoom it has **now** — the step of a press never
     * comes from the mirror snapshot, which can carry the zoom of a screen that slept (a zoom 4,8
     * read there would step ~3,7°, the map going *miles de km* per press). The camera walks to
     * that centre keeping its zoom, bearing and tilt, because a pan that zoomed would change the
     * size of the next step. The move goes through the camera listeners, so the panel copies the
     * framing as it copies a zoom.
     */
    fun phonePanBy(dRow: Int, dCol: Int) {
        val map = phoneMapRef ?: run {
            KoveLog.add("espejo", "paneo del móvil sin mapa: la ref no está installed")
            return
        }
        val cp = runCatching { map.cameraPosition }.getOrNull() ?: return
        val target = MapCentre.panTarget(cp.target.latitude, cp.target.longitude, cp.zoom, dRow, dCol)
        runCatching {
            map.animateCamera(
                CameraPosition.Builder()
                    .target(target)
                    .zoom(cp.zoom)
                    .bearing(cp.bearing)
                    .tilt(cp.tilt)
                    .build()
                    .let { CameraUpdateFactory.newCameraPosition(it) },
            )
        }.onFailure { e -> KoveLog.add("espejo", "paneo del móvil rejected: ${e.message}") }
            .onSuccess {
                KoveLog.add(
                    "map",
                    "paneo del móvil (zoom ${"%.1f".format(cp.zoom)}) → ${"%.5f".format(target.latitude)}, ${"%.5f".format(target.longitude)}",
                )
            }
    }

    /** The owner in words, the line the rider reads in the layers panel. */
    fun ownerLine(): String =
        if (owner.value == OWNER_PHONE) "la cámara la manda el móvil" else "la cámara la manda la TFT"
}