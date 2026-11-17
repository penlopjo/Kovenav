package es.penlopjo.kovenav.core

import android.content.Context
import com.google.android.gms.maps.model.LatLng
import java.util.Locale
import es.penlopjo.kovenav.ui.Prediction
import kotlin.math.cos
import kotlin.math.pow

/**
 * The centre of the map camera as a stop, and the pan step that reaches a point.
 *
 * Adding a point on the map is **only** a long press with a finger
 * (`MapPreviewCamera.wireLongPress`), and a rider with gloves has no finger: the map is the one
 * control of the bike screen with no door on the remote (P3 of `TODO-mando-ui.md`). So the door
 * is the ring plus one media key:
 *
 * - `● long` **cycles** the modes UI → modo mapa(zoom) → modo mapa(paneo) (see
 *   [RemoteControlManager.mode]): the cycle **enters** modo mapa(paneo) from wherever the rider
 *   is — there is no `✥` tile —, and **in modo mapa(paneo)** ▲▼◀▶ move the camera [PAN_FRACTION] of
 *   the visible screen per press, so the rider walks the centre onto a station without touching the phone;
 * - `●` **in modo mapa(paneo)** drops that centre as a stop (`RemoteControlManager.addCentre`), on
 *   the phone and on the panel, reading the camera of the screen that owns it.
 *
 * There is **no tile** for entering paneo nor for adding: entering paneo is the mode cycle of
 * `● long`, and the press that adds is `●` **in modo mapa(paneo)**, the mode the rider is already
 * in (the `✥` tile was measured as one more button in a column that already had eight, and it
 * went out). The `＋` of the **rows** (a corridor POI, a
 * search result) is a different control and lives on.
 *
 * The pan is **just the centre plus a value that depends on the zoom**: `360 / 2^zoom` is the
 * height of the visible screen in degrees, so a step is ~150 m at the riding zoom 16 and ~1.2 km
 * at zoom 11 — and the zoom that gives the value is the **live zoom of the camera at the press**
 * ([CameraMirror.phonePanBy] / [TftWindow.panBy] read the `cameraPosition` then and there), never
 * a mirror snapshot: those can carry the zoom a screen was left with when it slept (a zoom 4,8
 * read from one would step ~3,7°, the map going *miles de km* per press). The camera panned is
 * the camera of the screen that owns it, so the phone and the Kove panel walk the same fraction
 * of their own screen, and the mirror carries the framing to the other screen as it does with a
 * zoom.
 *
 * The pan keeps the **metres** of the step, not the degrees of longitude: a degree of longitude
 * is shorter in metres as the rider goes north, so the longitude step is divided by `cos(lat)`,
 * and the centre never wraps around the world (a camera at 179,9° E that pans east must not
 * jump to −180°).
 */
object MapCentre {

    /** One pan step: a quarter of the visible screen. A whole screen at zoom 16 is ~600 m, so a
     *  step is ~150 m: the distance the rider can see a station and walk the camera to it with
     *  the ▲▼ auto-repeat of the QXS-001 (~6 presses per second). */
    const val PAN_FRACTION = 0.25f

    /** The degrees of latitude a pan step moves at [zoom]. */
    fun panDeg(zoom: Float, fraction: Float = PAN_FRACTION): Float =
        (360.0 / 2.0.pow(zoom.toDouble()) * fraction).toFloat()

    /** The centre after a pan, the rule of the press: **add to the lat/lng of the centre of the
     *  map a value that depends on the zoom it has**. ▲ (dRow = +1) moves the camera north, ▶
     *  (dCol = +1) east; the longitude step keeps the metres of the step (`cos(lat)`), and the
     *  centre stays in the world. [zoom] is the **live** zoom of the camera at the moment of the
     *  press — not the zoom of a mirror snapshot, which can be stale (a camera left at zoom 4,8
     *  would give a step of ~3,7°, hundreds of km per press). */
    fun panTarget(lat: Double, lng: Double, zoom: Float, dRow: Int, dCol: Int, fraction: Float = PAN_FRACTION): LatLng {
        val d = panDeg(zoom, fraction)
        val newLat = (lat + dRow * d).coerceIn(-85.0, 85.0)
        val newLng = lng + dCol * d / cos(Math.toRadians(newLat))
        // The pan must not wrap: a camera at 179,9° E that pans east goes to −180° and the map
        // jumps to the other side of the globe, which is a framing the rider cannot read.
        return LatLng(newLat, ((newLng + 540.0) % 360.0) - 180.0)
    }

    /** A camera snapshot already in hand (the tests, a published camera): same math, the zoom
     *  of the snapshot. A pan **press** reads the live camera instead (see [CameraMirror.phonePanBy]
     *  and [TftWindow.panBy]). */
    fun panTarget(s: CamSnap, dRow: Int, dCol: Int, fraction: Float = PAN_FRACTION): LatLng =
        panTarget(s.lat, s.lng, s.zoom, dRow, dCol, fraction)

    /** The centre as a waypoint, with the **same** synthetic id the long press of the map drops
     *  (`coord:lat,lng`): the phone and the panel write one kind of stop, `coordPin()` answers
     *  its coordinates, and the SDK takes it as a plain LatLng (`NavDestination` with no place
     *  id), because there is no Places place for a point of the map. */
    fun pinOf(lat: Double, lng: Double): Prediction = Prediction(
        // El id es una **clave**, no una palabra: `"%.5f"` sigue el locale del teléfono, y en un
        // móvil español escribe `coord:40,00000,-1,50000`, que `coordPin()` no puede partir (su
        // `split(",")` da 4 trozos → null), así que la parada pierde sus coordenadas al exportar
        // el GPX y al guiar. La clave se escribe con `Locale.US`; el `secondary` se deja local, que
        // es la palabra que el rider lee.
        placeId = "coord:%.5f,%.5f".format(Locale.US, lat, lng),
        primary = "centro del mapa",
        secondary = "%.5f, %.5f".format(lat, lng),
    )

    /**
     * `●` in modo mapa(paneo): the centre of the camera goes **into** the route at the
     * km it projects to, with the same rule as `＋` on a POI row (not appended at the end), and
     * the guided route is recomputed by [RouteOps.insertStopInRoute].
     *
     * [s] is the camera of the screen that pressed: the phone's own camera when the phone is
     * awake, the panel camera when the phone sleeps. With no camera snapshot the press answers
     * in the log, because a press that added nothing and stayed silent is the dead remote.
     */
    fun addCentre(ctx: Context, s: CamSnap?, tag: String) {
        if (s == null) {
            KoveLog.add("ruta", "sin cámara: el centro no se añadió (la cámara de $tag no está publicada)")
            return
        }
        val p = pinOf(s.lat, s.lng)
        RouteStore.rememberCoord(p.placeId, s.lat, s.lng)
        RouteOps.insertStopInRoute(ctx, p)
        KoveLog.add("ruta", "centro de la cámara añadido desde $tag: ${p.secondary}")
    }
}
