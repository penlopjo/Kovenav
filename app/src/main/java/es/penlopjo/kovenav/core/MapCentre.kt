package es.penlopjo.kovenav.core

import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import es.penlopjo.kovenav.ui.Prediction
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.pow

/**
 * The pan step that reaches a point: no key of the remote drops the camera centre as a stop.
 *
 * Adding a point on the map is **only** a long press with a finger
 * (`MapPreviewCamera.wireLongPress`), and a rider with gloves has no finger: the map is the one
 * control of the bike screen with no door on the remote (P3 of `TODO-mando-ui.md`) — and no
 * media key of the remote adds either. The remote only says **where the map looks**:
 *
 * - `● long` **cycles** the modes UI → modo mapa(zoom) → modo mapa(paneo) (see
 *   [RemoteControlManager.mode]): the cycle **enters** modo mapa(paneo) from wherever the rider
 *   is — there is no `✥` tile —, and **in modo mapa(paneo)** ▲▼◀▶ move the camera [PAN_FRACTION] of
 *   the visible screen per press, so the rider walks the centre onto a station without touching the phone;
 * - `●` **in modo mapa(paneo)** no longer drops anything: it answers in the log so it does not
 *   look like a dead remote. Adding a point keeps being the finger's door or the `＋` of the rows.
 *
 * There is **no tile** and **no media key** for adding: entering paneo is the mode cycle of
 * `● long`, and `●` **in modo mapa(paneo)** no longer adds (the remote press that added has been
 * taken out, and the `✥` tile was measured as one more button in a column that already had eight,
 * and it went out). The `＋` of the **rows** (a corridor POI, a search result) is a different
 * control and lives on.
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
        // El id es una **clave** y se escribe con `Locale.US` en un solo sitio
        // (`GpxKml.coordId`, con su comentario del bug del locale español): la parada y el
        // punto del mapa llevan la misma clave, y `coordPin()` la parte en las dos.
        placeId = GpxKml.coordId(lat, lng),
        primary = "centro del mapa",
        secondary = "%.5f, %.5f".format(lat, lng),
    )

    /** The longitude kept in the world: a bound grown west of −180° must not land on the other
     *  side of the globe (the same rule as [panTarget]). */
    private fun norm(lng: Double): Double = ((lng + 540.0) % 360.0) - 180.0

    /**
     * The top camera padding, in px: the base room the SDK cards need, **plus** the top band the
     * phone screen is hanging things from ([MapTopBand.bandPx]) with a gap, plus the status bar.
     *
     * `GoogleMap.setPadding` defines the **visible area** the camera draws in, and
     * `newLatLngBounds` centers the route bounds in that area, so the top padding is the door that
     * puts the route in the **lower part** of the map: with the `🛣` panel open at the top, the old
     * padding kept centering the route at the middle of the screen, inside the panel's own rows.
     * Without a band, the base stays: the route centers in the middle of what is left, and the tile
     * column and the cards are paid on their own sides.
     */
    fun topPaddingPx(bandPx: Int, basePx: Int, sysBarPx: Int, gapPx: Int = 24): Int =
        maxOf(basePx, bandPx + gapPx) + sysBarPx

    /**
     * The bottom camera padding, in px: the room the SDK footer needs (168 dp + the nav bar,
     * measured on the phone), and the room the phone hangs from the bottom ([MapBottomBand.topPx])
     * on a screen of [screenPx], with a gap. The **max** of the two: the planning route card hangs
     * on the left, at the bottom of the map column, and the padding is the door that keeps the
     * framed route **out of the card** — without it, the line the rider asked to see whole is
     * painted behind a card of stops.
     *
     * `screenPx - topPx` is measured in root coordinates, so it already covers the nav bar area
     * (the window is edge-to-edge); the base is the side that pays the bar, so the two are added
     * on their own terms, not doubled.
     *
     * The room is **capped at half the screen**: a bottom container taller than that means the
     * route cannot be framed on this screen at all, and a padding that swallows the visible area
     * makes `newLatLngBounds` answer a degenerate zoom (the camera packs the whole route into a
     * strip of pixels the rider cannot read).
     */
    fun bottomPaddingPx(topPx: Int, screenPx: Int, basePx: Int, sysBarPx: Int, gapPx: Int = 24): Int {
        val base = basePx + sysBarPx
        if (topPx < 0) return base
        return maxOf(base, minOf(screenPx - topPx + gapPx, screenPx / 2))
    }

    /** The y (px) the visible area centers at, with [topPx] and [bottomPx] of padding on a screen
     *  of [heightPx]. This is where a route framed with `newLatLngBounds` lands, and the number the
     *  tests assert: with a top band, the center is **below the middle of the screen**. */
    fun visibleCenterY(topPx: Int, bottomPx: Int, heightPx: Int): Int =
        topPx + (heightPx - topPx - bottomPx) / 2

    /**
     * The left camera padding, in px: the **measured** right edge of what the phone hangs from the
     * left edge ([MapLeftBand.edgePx], today the route line) with a gap, and the safe inset
     * [sysBarPx]. The **max** of the two: with no rail the inset is the padding (the old behaviour,
     * the tile column pays its own side), and with the rail open the padding is the door that keeps
     * a framed route **out of the labels** the rider is reading — `newLatLngBounds` centers the
     * bounds in the padded area, so the left half of a 100 km route landed behind the rail.
     */
    fun leftPaddingPx(edgePx: Int, sysBarPx: Int, gapPx: Int = 24): Int =
        maxOf(sysBarPx, if (edgePx <= 0) 0 else edgePx + gapPx)

    /** The x (px) the visible area centers at, with [leftPx] and [rightPx] of padding on a screen
     *  of [widthPx]. With the rail open the center moves **right**, and a framed route lands in the
     *  area the rider sees, not under the labels. */
    fun visibleCenterX(leftPx: Int, rightPx: Int, widthPx: Int): Int =
        leftPx + (widthPx - leftPx - rightPx) / 2

    /** **El centro del área que el rider ve, en px del lienzo.** Las bandas son medidas (norma dura 4): la de
     *  arriba `topPx`, la de abajo `bottomPx`, la columna de tejas `rightPx`, el raíl `leftPx`. La cámara,
     *  la flecha del rider y la bandera de llegada se pintan **en ese centro**, no en `(w/2, h/2)`: pintar
     *  en el centro del lienzo mete la flecha bajo la banda de datos y saca la bandera del marco (medido en
     *  campo el 2026-11-27: `la flecha sigue saliendo por debajo del marco` y `no se muestra la bandera de
     *  llegada`). */
    fun visibleCentre(topPx: Int, bottomPx: Int, leftPx: Int, rightPx: Int, w: Int, h: Int): IntArray {
        val cy = topPx + (h - topPx - bottomPx) / 2
        return intArrayOf(visibleCenterX(leftPx, rightPx, w), cy)
    }

    /** The rider stays near the bottom of the unobstructed map while guiding. */
    fun riderCentre(topPx: Int, bottomPx: Int, leftPx: Int, rightPx: Int, w: Int, h: Int): IntArray {
        val bottom = (h - bottomPx).coerceIn(0, h)
        val top = topPx.coerceIn(0, bottom)
        val right = (w - rightPx).coerceIn(0, w)
        val left = leftPx.coerceIn(0, right)
        return intArrayOf(left + (right - left) / 2, top + (bottom - top) * 7 / 8)
    }

    /** A bottom card only limits the rider when it intersects the marker's horizontal footprint. */
    fun riderBottomPx(
        bottomPx: Int,
        heightPx: Int,
        riderX: Int,
        markerHalfWidthPx: Int,
        cards: List<IntArray>,
    ): Int {
        val halfWidth = markerHalfWidthPx.coerceAtLeast(0)
        return cards.fold((bottomPx + halfWidth).coerceIn(0, heightPx)) { current, rect ->
            require(rect.size == 4)
            if (rect[0] < riderX + halfWidth && rect[2] > riderX - halfWidth) {
                maxOf(current, (heightPx - rect[1] + halfWidth).coerceIn(0, heightPx))
            } else current
        }
    }

    /** Padding that places the SDK camera target at the same rider centre. */
    fun riderPadding(topPx: Int, bottomPx: Int, leftPx: Int, rightPx: Int, w: Int, h: Int, anchorBottomPx: Int = bottomPx): IntArray {
        val center = riderCentre(topPx, anchorBottomPx, leftPx, rightPx, w, h)
        val right = rightPx.coerceIn(0, w)
        val left = leftPx.coerceIn(0, w - right)
        val bottom = bottomPx.coerceIn(0, h)
        val top = (2 * center[1] - h + bottom).coerceIn(0, h - bottom)
        return intArrayOf(left, top, right, bottom)
    }

    /**
     * The height the left rail gets, in px: the room **between** the two measured walls — the bottom
     * of the top band ([topBandPx]) and the top edge of the bottom band ([bottomTopPx]) — with a gap
     * at each end. With the route card closed (`-1`), the bottom wall falls back to `screenBottomPx`,
     * so hiding the chart gives the line the whole room below the guidance band. 0 when the walls
     * close in: a rail of 40 dp is not a line a rider reads at 60 km/h, so the surface is not painted.
     */
    fun railHeightPx(topBandPx: Int, bottomTopPx: Int, gapPx: Int = 24, screenBottomPx: Int = 0): Int {
        val bottom = if (bottomTopPx > 0) bottomTopPx else screenBottomPx
        return (bottom - topBandPx - 2 * gapPx).coerceAtLeast(0)
    }


    /**
     * The frame that puts a **whole route** inside the visible part of the map: the bounds of its
     * points, **expanded** by [marginFraction] of the larger span, with a floor of [minDeg]
     * (≈2,2 km) so a two-point route on the same street still gets a frame the rider can read.
     *
     * Why expanded, and not the exact route: the public Navigation SDK publishes **no** route
     * geometry — the app gets the km and the minutes of the route it computed, plus the traveled
     * points, never the polyline the SDK drew — so the rectangle the app knows is the rectangle of
     * the stops. A road route arcs around a city, leaves the straight line of the stops by a few
     * km, and follows a parallel service road; the growth is what keeps that arc inside the frame,
     * and the camera padding (`applyMapPadding`) is what keeps the frame inside what the rider can
     * see (the pill, the tile column and the cards are outside the padded area).
     *
     * One point: the span is 0, so the floor is the margin, and the frame is the riding zoom.
     */
    fun frameOf(pts: List<LatLng>, marginFraction: Float = 0.18f, minDeg: Double = 0.02): LatLngBounds {
        require(pts.isNotEmpty()) { "la ruta no tiene puntos: no hay cuadro que encuadrar" }
        val b = LatLngBounds.builder()
        pts.forEach { b.include(it) }
        val bb = b.build()
        val latSpan = bb.northeast.latitude - bb.southwest.latitude
        val lngSpan = bb.northeast.longitude - bb.southwest.longitude
        val margin = maxOf(latSpan, lngSpan) * marginFraction
        val m = if (margin < minDeg) minDeg else margin
        return LatLngBounds(
            LatLng((bb.southwest.latitude - m).coerceIn(-85.0, 85.0), norm(bb.southwest.longitude - m)),
            LatLng((bb.northeast.latitude + m).coerceIn(-85.0, 85.0), norm(bb.northeast.longitude + m)),
        )
    }

    /** The zoom that fits a whole route in the visible pixels of the phone's OSM map
     *  (field 2026-12-28: `Calcular` gave the road but the Mapsforge map stayed at its fixed z15
     *  over the rider, and the corridor was outside the frame). Pure, because a camera is a
     *  consequence, never a cause: the surface calls it with the measured view and the bounds of
     *  the envelope, and the answer is a zoom level.
     *
     *  Web Mercator: a zoom [z] shows `156543.03 * cos(lat) / 2^z` metres per pixel, so the zoom
     *  that makes the larger span of the route fit in `viewPx * (1 - marginFraction)` pixels is
     *  the log2 of the quotient. The span never goes below [minDeg] (~2,2 km, the floor of
     *  [frameOf]): a two-stop route on the same street still gets a readable frame, not a zoom
     *  into the neighbour's kitchen. Clamped to [minZoom]/[maxZoom]. */
    fun osmFitZoom(
        latSpanDeg: Double,
        lngSpanDeg: Double,
        centerLatDeg: Double,
        viewPx: Int,
        minZoom: Int,
        maxZoom: Int,
        marginFraction: Double = 0.15,
        minDeg: Double = 0.02,
    ): Int {
        require(viewPx > 0) { "la ventana del mapa aún no se ha medido: no hay píxeles que encuadrar" }
        val latSpan = maxOf(latSpanDeg, minDeg) * 111_320.0
        val lngSpan = maxOf(lngSpanDeg, minDeg) * 111_320.0 * cos(Math.toRadians(centerLatDeg))
        val spanM = maxOf(latSpan, lngSpan)
        val mpp = spanM / (viewPx * (1.0 - marginFraction))
        val z = ln(156_543.03392804097 * cos(Math.toRadians(centerLatDeg)) / mpp) / ln(2.0)
        return Math.round(z).toInt().coerceIn(minZoom, maxZoom)
    }

    /** The offset in degrees that moves the centre of the camera onto the centre of the area the
     *  rider sees (hard rule 4: the bands are measured walls). The pixel centre of the `MapView` is
     *  not the centre of the frame: the left rail covers [edgeLeftPx], the top band covers
     *  [edgeTopPx] and the cards cover [edgeBottomPx], so the visible centre sits
     *  `(edgeLeftPx/2, (edgeTopPx - edgeBottomPx)/2)` pixels away from the pixel centre. Pixels
     *  become degrees at the zoom the frame just chose, the same conversion the pan uses. */
    /**
     * La última petición de encuadre del rider fue una **track** y la carta todavía la lleva
     * visible sin carretera calculada: las puertas automáticas de encuadre (bandas medidas, cambios
     * de ruta al abrir el mapa) **ceden** la cámara a esa petición en vez de robarla con el
     * encuadre de las paradas. Campo 2026-12-28: importar una track pidió encuadrarla y la puerta
     * «mapa listo» reencuadraba las paradas encima, ganando la última llamada.
     *
     * Regla pura: razón de la última petición + tracks visibles + envolvente de carretera vacío.
     * En cuanto la ruta tiene carretera calculada (o el rider esconde la track), las puertas
     * automáticas vuelven a mandar como siempre.
     */
    fun holdsTrackFrame(lastRequest: String, tracksVisible: Boolean, roadEmpty: Boolean): Boolean =
        lastRequest.startsWith("track ") && tracksVisible && roadEmpty

    /**
     * La cámara quedó **aparcada en el rider** después de un encuadre de track: zoom por encima
     * del zoom de aparcado. El `NavigationView` de la SDK centrea al rider en su «ready» sin línea
     * de log (campo 2026-12-28: la track encuadrada fue reemplazada por el primer plano del rider
     * en una carrera de milisegundos), así que la capa de tracks reencuadra una vez si encuentra
     * esto. El zoom manda porque el rider **está dentro** de la envolvente de su propia track:
     * el encuadre de un corredor de 16 km baja del zoom de aparcado y el primer plano del rider
     * no. Sin envolvente no hay nada que comparar y no se reencuadra.
     */
    fun cameraParkedOnRider(
        zoom: Double,
        bounds: MapTracks.Bounds?,
        parkZoom: Double = 14.0,
    ): Boolean = bounds != null && zoom > parkZoom

    /** El paso del seguidor de la carta OSM en cada fix (queja del rider 2026-12-29: «cuando
     *  hago pan el seguidor se para hasta que le vuelvo a dar al botón»). El pan **pausa** al
     *  seguidor y vuelve solo en cuanto la moto se aleja del punto donde se pausó: parado, la
     *  carta no se vuelve bajo el dedo; en moto, vuelve al rider en el siguiente fix. `◎` rearma
     *  siempre (la puerta manda). Los umbrales son metros: entrar en pausa cuando el centro de la
     *  carta ya está lejos del rider (un pan de verdad, no el temblor del GPS) y reanudar cuando
     *  la moto se ha andado un punto pequeño desde el pausa. */
    enum class OsmFollowStep { FOLLOW_RIDER, HOLD_PAN, RESUME }

    fun osmFollowStep(
        paused: Boolean,
        centerFromRiderM: Double,
        pausePointFromRiderM: Double,
        pauseEnterM: Double = 40.0,
        resumeMoveM: Double = 5.0,
    ): OsmFollowStep = when {
        !paused -> if (centerFromRiderM > pauseEnterM) OsmFollowStep.HOLD_PAN else OsmFollowStep.FOLLOW_RIDER
        pausePointFromRiderM > resumeMoveM -> OsmFollowStep.RESUME
        else -> OsmFollowStep.HOLD_PAN
    }

    fun osmCentreShiftDeg(
        edgeLeftPx: Int,
        edgeTopPx: Int,
        edgeBottomPx: Int,
        viewWPx: Int,
        viewHPx: Int,
        zoom: Int,
        centerLatDeg: Double,
    ): Pair<Double, Double> {
        require(viewWPx > 0 && viewHPx > 0) { "la ventana del mapa aún no se ha medido: no hay píxeles que encuadrar" }
        val mpp = 156_543.03392804097 * cos(Math.toRadians(centerLatDeg)) / Math.pow(2.0, zoom.toDouble())
        val dyPx = (edgeTopPx - edgeBottomPx) / 2.0
        val dxPx = edgeLeftPx / 2.0
        val cosLat = cos(Math.toRadians(centerLatDeg))
        return Pair(dyPx * mpp / 111_320.0, -dxPx * mpp / (111_320.0 * cosLat))
    }

}
