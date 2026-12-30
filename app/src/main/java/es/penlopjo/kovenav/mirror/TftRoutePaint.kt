package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.CamSnap
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapProject
import es.penlopjo.kovenav.core.MapTrackStore
import es.penlopjo.kovenav.core.MapTracks
import es.penlopjo.kovenav.core.PositionArrow
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RouteManeuvers
import es.penlopjo.kovenav.core.RouteRoad
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.ui.TrackStyles
import es.penlopjo.kovenav.ui.theme.RouteYellow
import es.penlopjo.kovenav.ui.theme.RouteCasing
import es.penlopjo.kovenav.ui.theme.TrailGray
import es.penlopjo.kovenav.ui.theme.CartCyan
import es.penlopjo.kovenav.ui.theme.CartBrownDark
import es.penlopjo.kovenav.ui.theme.CartWhite
import es.penlopjo.kovenav.ui.theme.CartDarkGray
import es.penlopjo.kovenav.ui.theme.PinShadow
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.GoogleBlue
import es.penlopjo.kovenav.ui.theme.RiderHalo
import es.penlopjo.kovenav.ui.theme.KoveStroke

/**
 * The route **on the painted frame**, with the phone asleep.
 *
 * [MapRouteOverlay] draws the route with `GoogleMap.addPolyline`, and paint mode has **no
 * `GoogleMap`**: the frame is a bitmap the app composes, so the road the SDK published
 * (`KoveState.routeEnvelope`, [es.penlopjo.kovenav.nav.NavCoordinator.routeEnvelopeOf]) has to be drawn
 * by the app with the same projection the tiles are painted with ([MapProject]). The black casing
 * under, the yellow road over, the gray trail behind the rider — the same three lines CartoDroid draws
 * (`NAVIGATIONLINE_STROKE_COLOR_BOTTOM` casing, `NAVIGATIONLINE_STROKE_COLOR_TOP` road,
 * `disabled_text` trail), at the same
 * widths, from the same table ([KoveStroke]), so the phone card, the phone map and the bike screen
 * cannot state three different road thicknesses.
 *
 * The lines are painted **inside** [MapProject.localTransform] (the tile layer's rotation), so the
 * yellow line lands on the road, not beside it. The pins, the chevron and every letter are painted
 * **outside** it: the HUD does not turn around the rider, and a number in a pin that rotates with the
 * map is unreadable at 60 km/h.
 *
 * While guiding, the SDK owns the road and the chevron points up (heading-up is the rule), so the
 * chevron is drawn at the screen centre as the rider. In planning the rider's last position is a dot,
 * not a chevron: planning does not have a heading.
 */
object TftRoutePaint {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    /**
     * The ring of a pin is painted with its **own** paint. The old code flipped the shared `line` to
     * `FILL` inside the pin loop and never gave it back, so the next frame drew the trail, the casing
     * and the yellow road **filled**: `canvas.drawPath(roadPath, paint)` with `FILL` closes the road by
     * the straight line from the last point to the first, and the rider read a **yellow polygon** on the
     * Kove, not a line. The road paint never changes style; a stroke is a stroke.
     */
    private val pinRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = PinShadow.toArgb()
    }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = CartWhite.toArgb()
    }
    /** The junction chip: the dark disc + ring a turn glyph sits on. Its own paints — the pin
     *  loop mutates the shared `fill`/`glyph`, and the chips must never inherit a pin's color. */
    private val maneuverChip = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = CartDarkGray.toArgb()
    }
    private val maneuverRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = CartWhite.toArgb()
    }
    private val maneuverGlyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        color = CartWhite.toArgb()
    }

    /**
     * The route paint is measured once per road, not once per frame. The paint path runs at 30 fps in
     * the pocket, so the line fires when the road size, the zoom or the mode change.
     * The field check reads `ruta N punto(s) … caja [x0,y0][x1,y1]` with the **stroke widths in px** and
     * the `dpPx` the panel gives: if the box falls off the screen the transform is the door; if the box
     * is on the screen and the yellow is not in the PNG, the paint style is the door. The polygon the
     * rider read was exactly this pair (a `FILL` style left by the pin loop + the closed road path), so
     * the line is the desk measurement that separates "the road is not on the screen" from
     * "the road is painted filled".
     */
    private var lastSig = ""
    private var lastSplitSig = ""

    private fun measureLine(w: Int, h: Int, road: List<LatLng>, trail: List<LatLng>, z: Int, cam: CamSnap, dpPx: Float, mode: String, cx: Float, cy: Float) {
        val sig = "$z:${road.size}:${trail.size}:$mode"
        if (sig == lastSig) return
        lastSig = sig
        if (road.isEmpty() && trail.isEmpty()) {
            KoveLog.add("pintado", "ruta: $mode · 0 punto(s) · nada que trazar")
            return
        }
        var x0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE
        var y0 = Float.MAX_VALUE
        var y1 = -Float.MAX_VALUE
        road.forEach { ll ->
            val p = MapProject.screenPx(ll.latitude, ll.longitude, z, cam.lat, cam.lng, w, h, cam.bearing, TftFrameScale.TILE_PX, cx, cy)
            x0 = minOf(x0, p[0]); x1 = maxOf(x1, p[0]); y0 = minOf(y0, p[1]); y1 = maxOf(y1, p[1])
        }
        val box = if (road.isEmpty()) "caja -" else "caja [${x0.toInt()},${y0.toInt()}][${x1.toInt()},${y1.toInt()}] (${(x1 - x0).toInt()} x ${(y1 - y0).toInt()} px)"
        KoveLog.add(
            "pintado",
            "ruta: $mode · ${road.size} punto(s) de carretera · ${trail.size} punto(s) de trail · $box · " +
                "amarillo ${KoveStroke.ROUTE.toInt()} dp = ${(KoveStroke.ROUTE * dpPx).toInt()} px · " +
                "caja ${KoveStroke.ROUTE_CASING.toInt()} dp = ${(KoveStroke.ROUTE_CASING * dpPx).toInt()} px · z $z · dpPx $dpPx",
        )
    }

    /**
     * Las capas GPX del rider (Todo Fase D, D5): un path por track **visible**, con la misma mesa
     * de estilos que la carta del móvil (`ui/TrackStyles`; norma dura 3: las dos superficies
     * pintan lo mismo). Los puntos se leen del store (el mismo Flow que el colector del móvil);
     * [MapTracks.drawnPoints] aplica la inversión (el interruptor ⇅).
     */
    private fun drawTracks(canvas: Canvas, z: Int, cam: CamSnap, dpPx: Float) {
        MapTrackStore.tracks.value.forEach { t ->
            if (!t.visible || t.points.size < 2) return@forEach
            val pts = MapTracks.drawnPoints(t).map { LatLng(it.first, it.second) }
            line.color = TrackStyles.argb(t.style)
            line.strokeWidth = TrackStyles.widthDp(t.style.width) * dpPx
            // Discontinuo: la track se lee como track, no como ruta (campo 2026-12-29).
            line.pathEffect = DashPathEffect(TrackStyles.dash(line.strokeWidth), 0f)
            canvas.drawPath(MapProject.localRoadPath(pts, z, cam.lat, cam.lng, TftFrameScale.TILE_PX), line)
            line.pathEffect = null
        }
    }

    /**
     * The three lines, the pins and the rider. `dpPx` is the frame dp→px factor (panel density times
     * [TftFrameScale.ELEMENT_SCALE], so a 44 dp tile is ~66 px on the bike screen — the same relative
     * size the phone draws): the widths come from [KoveStroke], so both surfaces pay one table.
     */
    fun draw(canvas: Canvas, cam: CamSnap, w: Int, h: Int, dpPx: Float, cx: Float = w / 2f, cy: Float = h / 2f) {
        val z = cam.zoom.toInt().coerceIn(3, 21)
        val road = KoveState.routeEnvelope.value
        val trail = KoveState.traveledRoute.value
        val stops = RouteStore.pointsOf(KoveRuntime.route.value).map { LatLng(it.first, it.second) }
        val mode = if (KoveState.navRunning.value) "guiando" else "planificando"
        measureLine(w, h, road.drop(1), trail, z, cam, dpPx, mode, cx, cy)

        // The road paint enters every beat as a stroke: the pin loop must not leave it as a fill for
        // the next beat (the yellow polygon the rider read), so the style is written here, not inherited.
        line.style = Paint.Style.STROKE

        // The lines live in the tile layer's rotation, together with the tiles.
        MapProject.localTransform(canvas, cam.bearing, cx, cy)
        val pos = KoveState.position.value
        val (traveledRoad, aheadRoad) = if (KoveState.navRunning.value && road.size >= 2 && pos != null) {
            RouteRoad.splitAtRider(road, pos.latitude, pos.longitude)
        } else {
            emptyList<LatLng>() to road
        }
        // Sonda de la línea que no pintaba (campo/banco 2026-12-29): una línea por cambio de
        // reparto (norma dura 5), para leer en el cuadro qué divide la carretera: road entero,
        // ahead/trail del split y el pos sobre el que se parte.
        val splitSig = "${road.size}:${aheadRoad.size}:${traveledRoad.size}:${mode}:${pos?.latitude}:${pos?.longitude}"
        if (splitSig != lastSplitSig) {
            lastSplitSig = splitSig
            KoveLog.add(
                "pintado",
                "ruta TFT: road ${road.size} · ahead ${aheadRoad.size} · trail ${traveledRoad.size} · " +
                    "modo $mode · pos ${pos?.latitude},${pos?.longitude} · z $z",
            )
        }
        if (trail.size >= 2) {
            line.color = TrailGray.toArgb()
            line.strokeWidth = KoveStroke.TRAIL * dpPx
            canvas.drawPath(MapProject.localRoadPath(trail, z, cam.lat, cam.lng, TftFrameScale.TILE_PX), line)
        }
        if (traveledRoad.size >= 2) {
            val pastPath = MapProject.localRoadPath(traveledRoad, z, cam.lat, cam.lng, TftFrameScale.TILE_PX)
            line.color = TrailGray.toArgb()
            line.strokeWidth = KoveStroke.TRAIL * dpPx
            canvas.drawPath(pastPath, line)
        }
        // Las capas GPX del rider (Todo Fase D, D5): debajo de la carretera activa, con la misma
        // mesa de estilos que la carta del móvil (`ui/TrackStyles`; norma dura 3: las dos
        // superficies pintan lo mismo). Se leen del store, el mismo Flow que el colector del móvil.
        drawTracks(canvas, z, cam, dpPx)
        if (aheadRoad.size >= 2) {
            val path = MapProject.localRoadPath(aheadRoad, z, cam.lat, cam.lng, TftFrameScale.TILE_PX)
            line.color = RouteCasing.toArgb()
            line.strokeWidth = KoveStroke.ROUTE_CASING * dpPx
            canvas.drawPath(path, line)
            // Guiding: the SDK draws the remaining line in its own blue (the awake screen), so the
            // asleep panel does the same; planning paints the app's CRTDRD yellow.
            line.color = if (KoveState.navRunning.value) GoogleBlue.toArgb() else RouteYellow.toArgb()
            line.strokeWidth = KoveStroke.ROUTE * dpPx
            canvas.drawPath(path, line)
        }
        canvas.restore()

        // The pins and the rider are painted in screen space: the letters do not rotate. The pins
        // are planning-only, like the awake path: while guiding the SDK owns the map and the overlay retires.
        val pinR = KoveSize.TILE * dpPx / 2f
        val showPins = !KoveState.navRunning.value
        if (showPins) stops.forEachIndexed { i, ll ->
            val p = MapProject.screenPx(ll.latitude, ll.longitude, z, cam.lat, cam.lng, w, h, cam.bearing, TftFrameScale.TILE_PX, cx, cy)
            val isStart = stops.size > 1 && i == 0
            val isEnd = i == stops.size - 1
            fill.color = if (isStart) CartCyan.toArgb() else if (isEnd) CartBrownDark.toArgb() else RouteYellow.toArgb()
            // The letter takes the ink of the fill: dark brown over yellow (white on
            // `#FFFF00` is 1.7:1), white over cyan and brown.
            glyph.color = if (isStart || isEnd) CartWhite.toArgb() else CartBrownDark.toArgb()
            canvas.drawCircle(p[0], p[1], pinR, fill)
            pinRing.strokeWidth = 4f * dpPx
            canvas.drawCircle(p[0], p[1], pinR, pinRing)
            glyph.textSize = pinR * 0.9f
            val y = p[1] - (glyph.fontMetrics.descent + glyph.fontMetrics.ascent) / 2f
            val label = when {
                isStart && stops.size > 1 -> "A"
                isEnd -> "Z"
                else -> (i + 1).toString()
            }
            canvas.drawText(label, p[0], y, glyph)
        }

        // The junctions of the route: the glyphs the SDK superimposes on the awake map's
        // navigation line. The paint path draws its own line, so it paints its own glyphs — the
        // same dark chip + arrow the pins use, outside the rotation (a rotated arrow is unreadable).
        val maneuvers = currentManeuvers(road, z, cam, cx, cy, w, h)
        if (maneuvers.isNotEmpty()) drawManeuvers(canvas, cam, z, cx, cy, w, h, dpPx, maneuvers)

        // The rider: heading-up means the chevron points up, and the road the rider is on comes
        // out of it. Guiding draws the chevron; planning draws the Google Maps blue dot the awake
        // TFT shows, so the two paths read the rider the same way. The chevron goes **where the GPS
        // projects**, not where the screen centre happens to be: heading-up with the camera on the
        // bike the projection is (cx, cy), but a paused camera (finger pan, `FollowPause`) leaves
        // the centre without the rider, and a centre-pinned chevron points at empty map
        // (rider 2026-12-30, TFT: «la flecha se sigue moviendo con el mapa y no se queda fijo en el
        // punto gps»). Without a fix it falls back to the centre.
        if (KoveState.navRunning.value) {
            val size = KoveSize.TILE * dpPx
            fill.color = CartCyan.toArgb()
            val rider = KoveState.position.value
            val at = rider?.let {
                MapProject.screenPx(
                    it.latitude, it.longitude, z, cam.lat, cam.lng, w, h,
                    cam.bearing, TftFrameScale.TILE_PX, cx, cy,
                )
            }
            val ax = at?.get(0) ?: cx
            val ay = at?.get(1) ?: cy
            val chevron = Path()
            PositionArrow.scaled(ax, ay - size / 2f, size).forEachIndexed { index, point ->
                if (index == 0) chevron.moveTo(point.first, point.second) else chevron.lineTo(point.first, point.second)
            }
            chevron.close()
            canvas.drawPath(chevron, whiteRing(dpPx))
            canvas.drawPath(chevron, fill)
        } else {
            // Planning: the rider is the Google Maps blue dot, wherever the live position projects —
            // not the screen centre (the camera frames the route, not the rider).
            val pos = KoveState.position.value
            if (pos != null) {
                val p = MapProject.screenPx(pos.latitude, pos.longitude, z, cam.lat, cam.lng, w, h, cam.bearing, TftFrameScale.TILE_PX, cx, cy)
                val dotR = KoveSize.TILE * dpPx * 0.32f
                // The accuracy halo the live map draws, so the dot does not read as a pin.
                fill.style = Paint.Style.FILL
                fill.color = RiderHalo.toArgb()
                canvas.drawCircle(p[0], p[1], dotR * 2.4f, fill)
                fill.color = GoogleBlue.toArgb()
                canvas.drawCircle(p[0], p[1], dotR, whiteRing(dpPx))
                canvas.drawCircle(p[0], p[1], dotR * 0.78f, fill)
            }
        }
    }


    private val maneuverBitmap = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(CartWhite.toArgb(), PorterDuff.Mode.SRC_IN)
    }
    private val maneuverVector = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = CartWhite.toArgb()
    }
    private val maneuverRect = RectF()

    /** A maneuver placed on the frame: the point of the road it lives on, the icon, and the SDK bitmap if any. */
    private data class DrawnManeuver(val lat: Double, val lng: Double, val icon: Int, val aheadKm: Double, val bitmap: Bitmap? = null)

    private var lastManeuversSig = ""

    /** The maneuvers the line draws: the OSM plan's junctions (planning and guiding), or —
     *  guided by the SDK — the one step being approached. Stale-safe: the OSM plan is read only
     *  when the route engine is OSM (the same door the phone reads it through), and the SDK step
     *  only while guiding. */
    private fun currentManeuvers(road: List<LatLng>, z: Int, cam: CamSnap, cx: Float, cy: Float, w: Int, h: Int): List<DrawnManeuver> {
        if (road.size < 2) return emptyList()
        val pairs = RouteRoad.pairsOf(road)
        val cum = RoadPois.cumulative(pairs)
        val totalKm = cum.last()
        if (totalKm <= 0.0) return emptyList()
        val pos = KoveState.position.value
        val kmNow = pos?.let { RoadPois.project(pairs, it.latitude, it.longitude).first }
        val osmEngine = RouteFamily.engineOf(KoveState.legalPathsOnly.value) == RouteFamily.Engine.OSM
        val sdkBitmap = if (!osmEngine && KoveState.navRunning.value) KoveState.tbt.value.maneuverIcon else null
        val all = if (osmEngine) {
            KoveState.osmPlan.value?.let { RouteManeuvers.ofOsmPlan(it) } ?: emptyList()
        } else if (KoveState.navRunning.value) {
            val tbt = KoveState.tbt.value
            listOfNotNull(RouteManeuvers.ofSdkStep(tbt.maneuver, tbt.distanceToStepMeters, kmNow, totalKm))
        } else emptyList()
        val visible = RouteManeuvers.ahead(all, kmNow, totalKm)
        val sig = visible.joinToString("|") { "${it.icon}@${it.kmAlong.toInt()}" }
        if (sig != lastManeuversSig) {
            lastManeuversSig = sig
            KoveLog.add(
                "pintado",
                "ruta: ${visible.size} giro(s) en la línea · " +
                    visible.joinToString(" · ") { "${RouteManeuvers.glyphOf(it.icon)} a ${aheadLabel(it.kmAlong - (kmNow ?: 0.0))}" },
            )
        }
        return visible.map { m ->
            val (lat, lng) = RoadPois.pointAtKm(pairs, cum, m.kmAlong.coerceIn(0.0, totalKm))
            DrawnManeuver(lat, lng, m.icon, m.kmAlong - (kmNow ?: 0.0), sdkBitmap)
        }
    }

    private fun drawManeuvers(canvas: Canvas, cam: CamSnap, z: Int, cx: Float, cy: Float, w: Int, h: Int, dpPx: Float,
                             maneuvers: List<DrawnManeuver>) {
        val chipR = KoveSize.TILE * dpPx * 0.3f
        for (m in maneuvers) {
            val p = MapProject.screenPx(m.lat, m.lng, z, cam.lat, cam.lng, w, h, cam.bearing, TftFrameScale.TILE_PX, cx, cy)
            if (p[0] < -chipR || p[0] > w + chipR || p[1] < -chipR || p[1] > h + chipR) continue
            maneuverRing.strokeWidth = 3f * dpPx / 2f
            canvas.drawCircle(p[0], p[1], chipR, maneuverChip)
            canvas.drawCircle(p[0], p[1], chipR, maneuverRing)
            val bmp = m.bitmap
            if (bmp != null && !bmp.isRecycled) {
                val half = chipR * 0.65f
                maneuverRect.set(p[0] - half, p[1] - half, p[0] + half, p[1] + half)
                canvas.drawBitmap(bmp, null, maneuverRect, maneuverBitmap)
            } else if (m.icon in setOf(1, 2, 3, 4, 7, 8)) {
                drawManeuverVector(canvas, p[0], p[1], chipR, dpPx, m.icon)
            } else {
                maneuverGlyph.textSize = chipR * 1.15f
                val y = p[1] - (maneuverGlyph.fontMetrics.descent + maneuverGlyph.fontMetrics.ascent) / 2f
                canvas.drawText(RouteManeuvers.glyphOf(m.icon), p[0], y, maneuverGlyph)
            }
        }
    }

    /** Crisp vector maneuver arrow on the dark junction chip when no SDK bitmap exists. */
    private fun drawManeuverVector(canvas: Canvas, cx: Float, cy: Float, chipR: Float, dpPx: Float, icon: Int) {
        if (icon == 8) {
            drawRoundabout(canvas, cx, cy, chipR, dpPx)
            return
        }
        maneuverVector.strokeWidth = (chipR * 0.16f).coerceAtLeast(1.8f * dpPx)
        val s = chipR * 0.50f
        val head = chipR * 0.24f
        when (icon) {
            1 -> { // left
                canvas.drawLine(cx + s * 0.35f, cy + s, cx + s * 0.35f, cy, maneuverVector)
                canvas.drawLine(cx + s * 0.35f, cy, cx - s, cy, maneuverVector)
                canvas.drawLine(cx - s, cy, cx - s + head, cy - head, maneuverVector)
                canvas.drawLine(cx - s, cy, cx - s + head, cy + head, maneuverVector)
            }
            2 -> { // right
                canvas.drawLine(cx - s * 0.35f, cy + s, cx - s * 0.35f, cy, maneuverVector)
                canvas.drawLine(cx - s * 0.35f, cy, cx + s, cy, maneuverVector)
                canvas.drawLine(cx + s, cy, cx + s - head, cy - head, maneuverVector)
                canvas.drawLine(cx + s, cy, cx + s - head, cy + head, maneuverVector)
            }
            3 -> { // slight left / fork left
                canvas.drawLine(cx + s * 0.2f, cy + s, cx + s * 0.2f, cy + s * 0.1f, maneuverVector)
                canvas.drawLine(cx + s * 0.2f, cy + s * 0.1f, cx - s * 0.8f, cy - s * 0.9f, maneuverVector)
                canvas.drawLine(cx - s * 0.8f, cy - s * 0.9f, cx - s * 0.8f + head * 1.1f, cy - s * 0.9f, maneuverVector)
                canvas.drawLine(cx - s * 0.8f, cy - s * 0.9f, cx - s * 0.8f, cy - s * 0.9f + head * 1.1f, maneuverVector)
            }
            4 -> { // slight right / fork right
                canvas.drawLine(cx - s * 0.2f, cy + s, cx - s * 0.2f, cy + s * 0.1f, maneuverVector)
                canvas.drawLine(cx - s * 0.2f, cy + s * 0.1f, cx + s * 0.8f, cy - s * 0.9f, maneuverVector)
                canvas.drawLine(cx + s * 0.8f, cy - s * 0.9f, cx + s * 0.8f - head * 1.1f, cy - s * 0.9f, maneuverVector)
                canvas.drawLine(cx + s * 0.8f, cy - s * 0.9f, cx + s * 0.8f, cy - s * 0.9f + head * 1.1f, maneuverVector)
            }
            7 -> { // u-turn
                val r = s * 0.55f
                canvas.drawLine(cx + r, cy + s, cx + r, cy - r * 0.2f, maneuverVector)
                maneuverRect.set(cx - r, cy - r * 1.2f, cx + r, cy + r * 0.8f)
                canvas.drawArc(maneuverRect, 0f, -180f, false, maneuverVector)
                canvas.drawLine(cx - r, cy - r * 0.2f, cx - r, cy + s * 0.7f, maneuverVector)
                canvas.drawLine(cx - r, cy + s * 0.7f, cx - r - head * 0.8f, cy + s * 0.7f - head * 0.8f, maneuverVector)
                canvas.drawLine(cx - r, cy + s * 0.7f, cx - r + head * 0.8f, cy + s * 0.7f - head * 0.8f, maneuverVector)
            }
        }
    }

    /** Crisp roundabout graphic (ring + bottom entry + top-right exit arrow) when no SDK bitmap exists. */
    private fun drawRoundabout(canvas: Canvas, cx: Float, cy: Float, chipR: Float, dpPx: Float) {
        val r = chipR * 0.30f
        maneuverVector.strokeWidth = (chipR * 0.14f).coerceAtLeast(1.5f * dpPx)
        canvas.drawCircle(cx, cy + r * 0.1f, r, maneuverVector)
        canvas.drawLine(cx, cy + r * 1.1f, cx, cy + chipR * 0.62f, maneuverVector)
        val ex = cx + r * 0.7f
        val ey = cy - r * 0.6f
        val tx = cx + chipR * 0.48f
        val ty = cy - chipR * 0.48f
        canvas.drawLine(ex, ey, tx, ty, maneuverVector)
        val head = r * 0.65f
        canvas.drawLine(tx, ty, tx - head, ty, maneuverVector)
        canvas.drawLine(tx, ty, tx, ty + head, maneuverVector)
    }

    private fun aheadLabel(kmAhead: Double): String = RoadPois.distLabel((kmAhead * 1000).toInt())

    private fun whiteRing(dpPx: Float): Paint {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * dpPx / 2f
        p.color = CartWhite.toArgb()
        return p
    }

}
