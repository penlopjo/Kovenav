package es.penlopjo.kovenav.mirror

import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.gms.maps.model.RoundCap
import com.google.android.gms.maps.model.SquareCap
import androidx.compose.ui.graphics.toArgb
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.createBitmap
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.MapTrack
import es.penlopjo.kovenav.core.MapTrackStore
import es.penlopjo.kovenav.core.MapTracks
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.ui.TrackStyles
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.RouteYellow
import es.penlopjo.kovenav.ui.theme.RouteCasing
import es.penlopjo.kovenav.ui.theme.TrailGray
import es.penlopjo.kovenav.ui.theme.CartBrownDark
import es.penlopjo.kovenav.ui.theme.CartCyan
import es.penlopjo.kovenav.ui.theme.CartWhite
import es.penlopjo.kovenav.ui.theme.RadarPale

/**
 * Draws the planned route: a line through the waypoints, one pin per stop, and the
 * camera framed on the whole route. Once the Navigation SDK starts guiding it paints
 * its own route line over the roads, so this overlay is the planning preview, and it
 * steps aside when guidance runs ([draw] clears itself and stops framing).
 *
 * The line is drawn the way CartoDroid draws it: the yellow road of
 * `NAVIGATIONLINE_STROKE_COLOR_TOP` (`#FFFFFF00`, 8 dp) over the black casing of
 * `NAVIGATIONLINE_STROKE_COLOR_BOTTOM` (`#FF000000`, 14 dp), rounded joints,
 * non-geodesic (a geodesic line arcs across the screen on long
 * routes, which no maps app does), round start cap and the arrow as end cap.
 *
 * The pins are a numbered pin per intermediate stop, cyan (CartoDroid `colorAccent`) for
 * the start, dark brown (`colorPrimaryDark`) for the destination, yellow for the numbers.
 * The letter goes in dark brown over yellow, which is the pair CRTDRD uses for a
 * selected feature. They are drawn as bitmaps here (see
 * `pinBitmap`): the Maps SDK bundled in the Navigation SDK has no `PinConfig` in
 * `AdvancedMarkerOptions`, and a bitmap needs no special renderer, so the same pin
 * shows on the phone **and** on the virtual TFT display.
 *
 * The Kove panel reserves its top and bottom strips for the bike HUD, so the camera
 * bounds get padding: without it the first and last marker hide under the HUD.
 */
class MapRouteOverlay(private val map: GoogleMap) {

    private var line: Polyline? = null
    private var casing: Polyline? = null
    private var traveled: Polyline? = null
    private val trackLines = mutableListOf<Polyline>()
    private val markers = mutableListOf<Marker>()
    private val radarMarkers = mutableListOf<Marker>()

    /** [points] are ordered `(lat, lng)` pairs, [names] the stop labels. */
    fun draw(points: List<Pair<Double, Double>>, names: List<String>) {
        clear()
        if (points.isEmpty()) {
            KoveLog.add("route", "no hay coordenadas: la ruta no se dibuja")
            return
        }
        val pts = points.map { LatLng(it.first, it.second) }
        pts.forEachIndexed { i, ll ->
            val label = names.getOrNull(i).orEmpty()
            val title = when {
                pts.size == 1 -> label
                i == 0 -> "Salida · $label"
                i == pts.size - 1 -> "Destino · $label"
                else -> "${i + 1}. $label"
            }
            addPin(ll, title, pts.size, i)
        }
        if (pts.size >= 2) {
            // Casing under, road over: CartoDroid's line (`NAVIGATIONLINE_STROKE_COLOR_BOTTOM`
            // black, `NAVIGATIONLINE_STROKE_COLOR_TOP` yellow), not Google blue.
            addPolyline(pts, CASING_WIDTH, casingColor(), CASING_Z, JointType.ROUND, RoundCap(), RoundCap())
            line = addPolyline(pts, ROUTE_WIDTH, routeColor(), ROUTE_Z, JointType.ROUND, RoundCap(), SquareCap())
        }
        // El encuadre automático del dibujo cede a la petición de track del rider
        // (campo 2026-12-28): pintar las paradas no debe robarle la cámara a la track
        // que pidió encuadrar mientras la carta la lleve visible sin carretera calculada.
        if (!trackFrameHolds()) frame(pts)
    }

    /**
     * La última petición de encuadre del rider fue una track y la carta la lleva visible sin
     * carretera calculada: las puertas automáticas (dibujo de paradas, bandas, cambios de ruta)
     * **ceden** la cámara a esa petición ([MapCentre.holdsTrackFrame], campo 2026-12-28). La
     * puerta explícita («Ver ruta») y el rider que esconde la track o calcula ruta no pasan por aquí.
     */
    fun trackFrameHolds(): Boolean = MapCentre.holdsTrackFrame(
        KoveState.routesFrame.value.second,
        MapTrackStore.tracks.value.any { it.visible && it.points.size > 1 },
        KoveState.routeEnvelope.value.isEmpty(),
    )

    /**
     * The radars of the corridor as pins: a yellow circle (the attention colour of the
     * phone radar card) with the speed limit in dark brown, so the
     * rider can see the cameras of the route **before** getting on the bike, and tell
     * where the ride is going to be tight.
     *
     * Drawn in planning only: while guiding the SDK owns the map
     * ([releaseForGuidance]), and the radar ahead lives in the phone card. The pins are
     * painted on the phone **and** on the virtual TFT display, since they are bitmaps
     * (see [pinBitmap]), and a radar that looks the other way is drawn paler: the rider
     * sees that it is not a risk on this ride.
     */
    fun paintRadars(radars: List<RadarOnRoute>) {
        radarMarkers.forEach { it.remove() }
        radarMarkers.clear()
        if (KoveState.navRunning.value) return
        radars.forEach { r ->
            val glyph = r.radar.limitKmh?.toString() ?: "R"
            val background = if (r.facing) ROUTE_COLOR else RADAR_GRAY_PALE
            try {
                map.addMarker(
                    MarkerOptions()
                        .position(LatLng(r.radar.lat, r.radar.lng))
                        .title(
                            "Radar ${r.radar.limitKmh?.toString() ?: "¿"} · km ${"%.1f".format(r.kmAlong)} " +
                                "· ${r.radar.label}".trimEnd(' '),
                        )
                        .icon(BitmapDescriptorFactory.fromBitmap(pinBitmap(glyph, background, inkOn(background))))
                        .anchor(0.5f, 0.5f),
                )?.let { radarMarkers.add(it) }
            } catch (e: Exception) {
                KoveLog.add("radar", "marcador de radar rechazado por el mapa: ${e.message}")
            }
        }
        if (radarMarkers.isNotEmpty()) {
            KoveLog.add("radar", "${radarMarkers.size} pines de radar en el mapa")
        }
    }

    /** Adds one pin: cyan start, dark brown destination, yellow numbers in between. */
    private fun addPin(ll: LatLng, title: String, size: Int, index: Int) {
        val isStart = size > 1 && index == 0
        val isEnd = index == size - 1
        val glyphText = when {
            isStart -> "A"
            isEnd -> "Z"
            else -> (index + 1).toString()
        }
        val background = if (isStart) PIN_START else if (isEnd) PIN_END else ROUTE_COLOR
        try {
            map.addMarker(
                MarkerOptions()
                    .position(ll)
                    .title(title)
                    .icon(BitmapDescriptorFactory.fromBitmap(pinBitmap(glyphText, background, inkOn(background))))
                    .anchor(0.5f, 0.5f),
            )?.let { markers.add(it) }
        } catch (e: Exception) {
            KoveLog.add("route", "marcador $index rechazado por el mapa: ${e.message}")
        }
    }

    /**
     * The numbered pin, drawn here (a filled circle with the letter in the ink of the
     * fill): the bundled Maps SDK has no `PinConfig` in `AdvancedMarkerOptions`, and
     * the pair is CartoDroid's — dark brown letters over the yellow road, white over
     * cyan and brown. Drawing a bitmap needs no
     * special renderer, so it works on the phone **and** on the virtual TFT display.
     */
    private fun pinBitmap(label: String, color: Int, ink: Int): Bitmap {
        val s = PIN_PX
        val bmp = createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.color = color
        canvas.drawCircle(s / 2f, s / 2f, s / 2f - 2f, fill)
        // Google's pin has a dark ring around the fill.
        fill.style = Paint.Style.STROKE
        fill.strokeWidth = 4f
        fill.color = 0x40000000
        canvas.drawCircle(s / 2f, s / 2f, s / 2f - 2f, fill)
        val text = Paint(Paint.ANTI_ALIAS_FLAG)
        text.color = ink
        text.textAlign = Paint.Align.CENTER
        text.textSize = s * 0.44f
        text.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val y = s / 2f - (text.fontMetrics.descent + text.fontMetrics.ascent) / 2f
        canvas.drawText(label, s / 2f, y, text)
        return bmp
    }

    /** The ink of a letter over a fill: white letters on cyan and brown, the dark brown of
     *  `colorPrimaryDark` over yellow (white on `#FFFF00` is 1.7:1). */
    private fun inkOn(color: Int): Int =
        if (color == ROUTE_COLOR) CartBrownDark.toArgb() else CartWhite.toArgb()

    private fun addPolyline(
        pts: List<LatLng>,
        width: Float,
        color: Int,
        zIndex: Float,
        joint: Int,
        start: com.google.android.gms.maps.model.Cap,
        end: com.google.android.gms.maps.model.Cap,
        dash: List<com.google.android.gms.maps.model.PatternItem>? = null,
    ): Polyline? = try {
        val opts = PolylineOptions()
            .addAll(pts)
            .width(width)
            .color(color)
            .zIndex(zIndex)
            .jointType(joint)
            .startCap(start)
            .endCap(end)
        // Discontinuo de la track (campo 2026-12-29): la ruta va llena, la track rayada.
        dash?.let { opts.pattern(it) }
        map.addPolyline(
            opts
                // A geodesic line bends along the earth's curve: on a long route the
                // line arcs away from the road. Google Maps draws straight segments.
                .geodesic(false),
        )
    } catch (e: Exception) {
        KoveLog.add("route", "polilínea rechazada por el mapa: ${e.message}")
        null
    }

    /**
     * The trail the rider has already driven, in CartoDroid's unselected road gray
     * (`disabled_text`, `#6E6E6E`). The SDK paints the
     * remaining route in yellow; it does not paint what has been driven, so the map
     * forgets the ride behind the rider. This is the gray trail CRTDRD keeps.
     */
    fun paintTraveled(pts: List<LatLng>) {
        traveled?.remove()
        traveled = null
        if (pts.size < 2) return
        val gray = TrailGray.toArgb()
        traveled = addPolyline(pts, TRAVELED_WIDTH, gray, TRAVELED_Z, JointType.ROUND, RoundCap(), RoundCap())
    }

    /**
     * Las capas GPX del rider (Todo Fase D, D5): una polilínea por track **visible**, debajo de la
     * carretera activa (el z-index queda entre la estela y el casing, para que la ruta por la que
     * el rider es guiado mande sobre las tracks de comparación). El estilo sale de [TrackStyles],
     * la mesa que lee también la TFT (norma dura 3: las dos superficies pintan lo mismo).
     *
     * `clear()` **no** toca las tracks: la ruta se redibuja sin borrar las capas del rider, y las
     * tracks se redibujan sola cuando [MapTrackStore.tracks] cambia (el colector de
     * `MapPreviewActivity`).
     */
    fun drawTracks(tracks: List<MapTrack>) {
        trackLines.forEach { it.remove() }
        trackLines.clear()
        tracks.filter { it.visible && it.points.size >= 2 }.forEach { t ->
            val pts = MapTracks.drawnPoints(t).map { LatLng(it.first, it.second) }
            val w = TrackStyles.widthDp(t.style.width)
            val line = addPolyline(
                pts, w, TrackStyles.argb(t.style),
                TRACK_Z, JointType.ROUND, RoundCap(), RoundCap(),
                dash = TrackStyles.dash(w).let { f ->
                    listOf(
                        com.google.android.gms.maps.model.Dash(f[0]),
                        com.google.android.gms.maps.model.Gap(f[1]),
                    )
                },
            )
            line?.let { trackLines.add(it) }
        }
    }

    /** The casing is CartoDroid's black road casing (`NAVIGATIONLINE_STROKE_COLOR_BOTTOM`),
     *  in both modes: the pair does not change with the map style. */
    private fun casingColor(): Int = RouteCasing.toArgb()

    private fun routeColor(): Int = RouteYellow.toArgb()

    /**
     * Frame the camera on the whole route, with padding for the Kove HUD strips.
     *
     * It is **skipped while guiding**: the follow camera owns the frame, and
     * re-framing on every waypoint change pulls the camera out to show the whole
     * route, which is exactly what a maps app never does mid-navigation. The
     * rider asks for the overview explicitly ([frameNow]) instead.
     */
    fun frame(
        pts: List<LatLng>,
        marginFraction: Float = 0.18f,
        minDeg: Double = 0.02,
    ) {
        if (KoveState.navRunning.value) {
            KoveLog.add("route", "guiando: la cámara la manda el seguidor, no se reencuadra")
            return
        }
        if (pts.isEmpty()) return
        // The rectangle grown around the points: the margin fraction is asked by the caller, because
        // it depends on what the points **are** — the road the SDK drew needs 5 %, the straight line
        // of the stops needs 18 % (see [MapCentre.frameOf]).
        val bounds = MapCentre.frameOf(pts, marginFraction, minDeg)
        try {
            map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, PADDING_PX))
            KoveLog.add("route", "la cámara encuadra ${pts.size} punto(s) con margen ${(marginFraction * 100).toInt()}%")
        } catch (e: Exception) {
            // The panel surface is not sized yet (right after getMapAsync): keep the
            // default camera, the next route change frames it.
            KoveLog.add("route", "encuadrar la ruta rechazado por el mapa: ${e.message}")
        }
    }

    /**
     * The rider's "overview" (Google Maps' pinch-to-route / route card): the pins of the stops and
     * the **road** the SDK published for the route it computed (`Navigator.routeSegments`). The road
     * is the envelope, so the frame is the real geometry with a small margin; when the SDK has not
     * answered segments (no route, or the segments lag behind the status answer), the frame falls
     * back to the stops with the wide margin.
     */
    fun frameNow() {
        val road = KoveState.routeEnvelope.value
        val pts = markers.map { it.position } + road
        if (pts.isEmpty()) return
        frame(
            pts,
            marginFraction = if (road.isNotEmpty()) 0.05f else 0.18f,
            minDeg = if (road.isNotEmpty()) 0.004 else 0.02,
        )
    }

    /** El encuadre al importar una track (Todo Fase D, D5): el envolvente de las tracks visibles,
     *  no el de la ruta — una track es contexto, no carretera. El campo 2026-12-28 pidió encuadrar
     *  la track importada y la puerta caía al encuadre de la ruta (vacía o ajena): ahora la
     *  razón `track …` de [KoveState.lastFrameReason] manda aquí. */
    fun frameTracks() {
        val all = MapTrackStore.tracks.value
        val b = MapTracks.bounds(all)
        if (b == null) {
            KoveLog.add("route", "encuadre de track rechazado: sin track visible con puntos (${all.size} en el store)")
            return
        }
        KoveLog.add("route", "encuadre de track: envolvente ${b.minLat},${b.minLng} → ${b.maxLat},${b.maxLng}")
        frame(
            listOf(
                LatLng(b.minLat, b.minLng),
                LatLng(b.maxLat, b.maxLng),
            ),
            marginFraction = 0.08f,
            minDeg = 0.004,
        )
        reassertTracksFrame()
    }

    /**
     * Durante seis segundos después del encuadre de la track, si algo **aparcó la cámara en el
     * rider** (el `NavigationView` de la SDK centrea al rider en su «ready» sin línea de log, campo
     * 2026-12-28: la track encuadrada fue reemplazada por el primer plano del rider en una
     * carrera de milisegundos) se reencuadra la track con su línea y el repostado termina.
     *
     * Es un buzón, no el reposo de la cámara: el NavigationView pisa `setOnCameraIdleListener`
     * al nacer y ni un reposo llegó después del encuadre (campo 2026-12-28). El predicado es puro
     * ([MapCentre.cameraParkedOnRider]): el reencuadre propio baja del zoom de aparcado y el
     * repostado siguiente no vuelve a llamar; si la track deja de sostener la cámara, el buzón
     * se calla solo.
     */
    private fun reassertTracksFrame() {
        var ticks = 0
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        handler.post(
            object : Runnable {
                override fun run() {
                    ticks++
                    if (trackFrameHolds()) {
                        val cp = runCatching { map.cameraPosition }.getOrNull()
                        val b = MapTracks.bounds(MapTrackStore.tracks.value)
                        if (cp != null && b != null && MapCentre.cameraParkedOnRider(cp.zoom.toDouble(), b)) {
                            KoveLog.add("route", "algo volvió a centrar el rider sobre la carta: se reencuadra la track")
                            frame(
                                listOf(
                                    LatLng(b.minLat, b.minLng),
                                    LatLng(b.maxLat, b.maxLng),
                                ),
                                marginFraction = 0.08f,
                                minDeg = 0.004,
                            )
                            return
                        }
                    }
                    if (ticks < 12) handler.postDelayed(this, 500)
                }
            },
        )
    }

    fun clear() {
        line?.remove()
        line = null
        casing?.remove()
        casing = null
        traveled?.remove()
        traveled = null
        markers.forEach { it.remove() }
        markers.clear()
    }

    /** The route line is the SDK's own once guidance runs: clear it and let the SDK draw. */
    fun releaseForGuidance() {
        clear()
        KoveLog.add("route", "la guía pintó su ruta: el overlay manual se retira")
    }

    private companion object {
        /** Breathing margin inside the already-padded visible map area (setPadding owns the HUD/card bands). */
        const val PADDING_PX = 24
        // ARGB (the alpha byte is not optional): `0x4285F4` has alpha 0, and a Paint /
        // Polyline with alpha 0 draws nothing, so these constants had to be widened to
        // 8 digits to make the pins and the route line actually visible.
        // The three line widths are the design table, not local numbers: the painted bike-screen frame
        // (`TftRoutePaint`) draws the same road with the same tokens, and the table is where the two
        // surfaces cannot drift (`KoveStroke`).
        val ROUTE_WIDTH = KoveStroke.ROUTE
        val CASING_WIDTH = KoveStroke.ROUTE_CASING
        const val ROUTE_Z = 2f
        const val CASING_Z = 1f
        /** The gray trail sits under the route line. */
        const val TRAVELED_Z = 0f
        /** Las capas GPX (D5) van debajo del casing de la carretera activa y encima de la estela:
         *  la ruta por la que el rider es guiado manda sobre las tracks de comparación. */
        const val TRACK_Z = 0.5f
        val TRAVELED_WIDTH = KoveStroke.TRAIL
        val ROUTE_COLOR = RouteYellow.toArgb()
        /** The start pin is CartoDroid's accent cyan, the destination its dark brown. */
        val PIN_START = CartCyan.toArgb()
        val PIN_END = CartBrownDark.toArgb()
        /** Pin size in pixels: the phone pins and the TFT panel pins are drawn at the
         *  same size, so both screens show the same pin. */
        const val PIN_PX = 100
        /** The radar pin is the yellow of the road (the same attention colour the phone radar card
         *  uses), and the pale gray of `RadarPale` when the camera looks the other way. */
        val RADAR_GRAY_PALE = RadarPale.toArgb()
    }
}
