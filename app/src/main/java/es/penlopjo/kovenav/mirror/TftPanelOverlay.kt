package es.penlopjo.kovenav.mirror

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RouteProgress
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.categoryLabel
import es.penlopjo.kovenav.ui.distanceLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The phone planning state, drawn on the Kove panel window with **plain Android views**.
 *
 * Why plain views: the panel window is a `TYPE_APPLICATION_OVERLAY` on a virtual display,
 * not an Activity window, so it has no `ViewTreeLifecycleOwner` in its view tree, and a
 * `ComposeView` cannot be composed against it (Compose needs a lifecycle, a saved-state
 * registry and a view-model store on the view tree). A `TextView` needs none of that: it
 * renders into the layer the encoder streams, like any other window content.
 *
 * It is **read-only**: the TFT has no touch, so the taps, the keyboard and the typing live
 * on the phone. This panel draws the **same state** the phone draws, from the same Flows,
 * so what the rider does on the phone shows on the screen of the bike as it happens: the
 * pill text, the autocomplete results, the ordered waypoints, the radar ahead, the
 * progress bar and the layers switches.
 *
 * The Kove HUD paints its own strips over the video (the turn arrow occupies
 * `TFT_HEIGHT / 8` = 128 px at the top, the bike data `TFT_HEIGHT / 4` = 256 px at the
 * bottom, see `TftWindow.configureMap`), so the overlay is padded **inside** the strip the rider can
 * see, the same geometry the panel camera is padded with.
 *
 * **Physical test required**: the paddings and the text sizes are read against the real
 * Kove screen (600x1024 at 320 dpi), not the emulator.
 */
class TftPanelOverlay(context: Context) : LinearLayout(context) {

    private val tvPill = tv(15f).apply { maxLines = 1 }
    private val tvResults = tv(13f).apply { maxLines = 6 }
    private val tvRoute = tv(13f).apply { maxLines = 10 }
    private val tvPois = tv(12f).apply { maxLines = 6 }
    private val tvRadar = tv(15f).apply { maxLines = 2 }
    private val tvBar = tv(12f).apply { maxLines = 3 }
    private val tvLayers = tv(11f).apply { maxLines = 3 }

    init {
        orientation = VERTICAL
        gravity = Gravity.TOP
        // The Kove HUD strips: the mirror content lives between them.
        setPadding(24, 128, 24, 256)
        addView(tvPill, row(6))
        addView(tvResults, row(6))
        addView(tvRoute, row(6))
        addView(tvPois, row(6))
        addView(tvRadar, row(6))
        addView(tvBar, row(6))
        addView(tvLayers, row(6))
    }

    private fun tv(sizeSp: Float) = TextView(context).apply {
        textSize = sizeSp
        // The chips need inner padding, so the letters do not touch the edges of the tile.
        setPadding(16, 8, 16, 8)
    }

    private fun row(marginPx: Int) = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
        // The lines of the mirror are stacked, each on its own chip: the gap is the
        // `spacingBy(6.dp)` the phone's Column uses between the cards.
        topMargin = marginPx
    }

    /**
     * Every flow event repaints the whole overlay from the **current** values, so no
     * combinator is needed and the panel always shows one consistent snapshot (a route
     * that is half-painted is the kind of thing the rider reads as a bug).
     */
    fun renderAll() {
        visibility = if (KoveState.tftUiMirror.value) VISIBLE else GONE
        if (visibility != VISIBLE) return

        val night = KoveState.nightMode.value
        val ink = if (night) 0xffe8eaed.toInt() else 0xff3c4043.toInt()
        val soft = if (night) 0xffb7bbc1.toInt() else 0xff5f6368.toInt()
        // Every line sits on a chip, the same tone the phone chips use: the text is painted
        // over a live map, and a white street under black letters is unreadable at the panel
        // density. The alpha (0xE6) keeps the map visible behind the tile.
        val chipBg = if (night) 0xe6202124.toInt() else 0xe6ffffff.toInt()
        listOf(tvPill, tvResults, tvRoute, tvPois, tvRadar, tvBar, tvLayers).forEach {
            it.setBackgroundColor(chipBg)
        }

        // The pill: the text the rider is typing on the phone, with the same placeholder
        // the phone shows when the pill is empty.
        val q = KoveState.searchQuery.value
        tvPill.text = if (q.isEmpty()) "Buscar lugar…" else q
        tvPill.setTextColor(ink)

        // The autocomplete results, in the order the phone lists them.
        val results = KoveRuntime.searchResults.value
        tvResults.text = results.take(6).joinToString("\n") { p -> resultLine(p) }
        tvResults.setTextColor(soft)

        // The route: the waypoints in ride order, the last one marked as destination.
        val route = KoveRuntime.route.value
        tvRoute.text = route.mapIndexed { i, p ->
            val mark = if (i == route.lastIndex) "★" else "${i + 1}."
            "$mark ${p.primary}"
        }.joinToString("\n")
        tvRoute.setTextColor(ink)

        // The POIs of the corridor in route order, and the radars that face the rider: the
        // same lists the phone's route card shows. A ticked category on the phone is a
        // billable `SearchNearby`, so what the panel draws is the answer the phone got.
        val cats = KoveRuntime.roadPoiCats.value
        val poiLines = KoveRuntime.roadPois.value
            .filter { cats.isEmpty() || cats.contains(it.kind) }
            .sortedBy { it.kmAlong }
            .take(6)
            .joinToString("\n") { "${it.icon} ${it.name} · ${"%.1f".format(it.kmAlong)} km" }
        val radarLines = KoveRuntime.radars.value
            .filter { it.facing }
            .sortedBy { it.kmAlong }
            .take(6)
            .joinToString("\n") {
                val lim = it.radar.limitKmh?.let { l -> "${l} km/h" } ?: "sin límite"
                "📷 ${it.radar.label} · $lim · ${"%.1f".format(it.kmAlong)} km"
            }
        tvPois.text = listOf(poiLines, radarLines).filter { it.isNotEmpty() }.joinToString("\n")
        tvPois.setTextColor(soft)
        // The `📍` of the phone is what opens these lists, so the panel draws them when the
        // phone has the POI UI open.
        tvPois.visibility = if (KoveState.poisOpen.value && route.isNotEmpty()) VISIBLE else GONE

        // The radar ahead: the same card the phone draws top-left, in one line.
        val ahead = KoveState.radarAhead.value
        tvRadar.text =
            if (KoveState.radarWatchOn.value && ahead != null) {
                val m = if (ahead.meters < 950) "${ahead.meters} m" else "%.1f km".format(ahead.meters / 1000.0)
                "📷 ${ahead.label} · ${ahead.limitKmh?.let { "${it} km/h" } ?: "sin límite"} · $m"
            } else {
                ""
            }
        tvRadar.setTextColor(0xffea4335.toInt())

        // The progress bar in words: the marks of a Kove ride (waypoints, gas, facing
        // radars) and the km ridden, on the same geometry the phone bar uses.
        val coords = RouteStore.coords.value
        val pts = route.mapNotNull { p -> coords[p.placeId] }
        val marks = RouteProgress.marks(route, coords, KoveRuntime.roadPois.value, KoveRuntime.radars.value)
        val total = RouteProgress.totalKm(coords, route)
        val pos = KoveState.position.value
        val km = pos?.let { RouteProgress.kmAt(pts, it.latitude, it.longitude) }
        tvBar.text =
            if (KoveState.navRunning.value && total > 0 && marks.isNotEmpty()) {
                val wp = marks.count { it.kind == RouteProgress.WP }
                val gas = marks.count { it.kind == RouteProgress.GAS }
                val rad = marks.count { it.kind == RouteProgress.RADAR }
                "ruta %.1f km · ${"%.1f".format(km ?: 0.0)} recorrido · $wp paradas · $gas gas · $rad radares"
            } else {
                ""
            }
        tvBar.setTextColor(soft)

        // The layers switches, read-only, and who drives the camera: the rider reads on
        // the TFT the same switches the phone has ticked, so a chip that looks off on the
        // bike screen is a chip that is off on the phone.
        val chip = { name: String, on: Boolean -> "$name:${if (on) "on" else "off"}" }
        val mapName = when (KoveState.mapType.value) {
            GoogleMap.MAP_TYPE_TERRAIN -> "Relieve"
            GoogleMap.MAP_TYPE_SATELLITE -> "Foto"
            else -> "Mapa"
        }
        val parts = mutableListOf(
            mapName,
            chip("Tráfico", KoveState.trafficEnabled.value),
            chip("Voz", KoveState.voiceGuidance.value),
            chip("Noche", night),
            chip("Radares", KoveState.radarWatchOn.value),
            chip("Espejo", KoveState.mirrorOn.value),
            chip("UI", KoveState.tftUiMirror.value),
            CameraMirror.ownerLine(),
            // The state of the radar dataset: the rider reads whether the alerts are backed
            // by today's census (the census ships in the APK and is refreshed by Overpass).
            RadarStore.census.value,
        )
        // The line of layers is the read-only version of the layers panel, so it is drawn
        // when the phone has the panel open (the chips row is the door that opens it).
        tvLayers.text = parts.joinToString(" · ")
        tvLayers.setTextColor(soft)
        tvLayers.visibility = if (KoveState.layersOpen.value) VISIBLE else GONE
    }

    /** One result line, the same fields the phone row shows: name · distance · category. */
    private fun resultLine(p: Prediction): String =
        listOf(p.primary, p.distanceLabel(), p.categoryLabel())
            .filter { it.isNotEmpty() }
            .joinToString(" · ")

    /** The collectors: each flow event repaints the panel with the current values. They
     *  run in the **mirroring service** scope (the window context has no lifecycle of its
     *  own), so the mirror lives exactly as long as the mirroring session: with them in
     *  the shell activity, the overlay text froze the moment the rider touched the phone
     *  UI and the shell was destroyed. */
    fun wireUi(scope: CoroutineScope?) {
        scope ?: return
        scope.launch { KoveState.tftUiMirror.collect { renderAll() } }
        scope.launch { KoveState.searchQuery.collect { renderAll() } }
        scope.launch { KoveRuntime.searchResults.collect { renderAll() } }
        scope.launch { KoveRuntime.route.collect { renderAll() } }
        scope.launch { KoveState.radarAhead.collect { renderAll() } }
        scope.launch { KoveState.radarWatchOn.collect { renderAll() } }
        scope.launch { KoveState.navRunning.collect { renderAll() } }
        scope.launch { KoveState.nightMode.collect { renderAll() } }
        scope.launch { KoveState.mapType.collect { renderAll() } }
        scope.launch { KoveState.trafficEnabled.collect { renderAll() } }
        scope.launch { KoveState.layersOpen.collect { renderAll() } }
        scope.launch { KoveState.poisOpen.collect { renderAll() } }
        scope.launch { KoveRuntime.roadPois.collect { renderAll() } }
        scope.launch { KoveRuntime.roadPoiCats.collect { renderAll() } }
        scope.launch { KoveRuntime.radars.collect { renderAll() } }
        scope.launch { KoveState.position.collect { renderAll() } }
        scope.launch { RouteStore.coords.collect { renderAll() } }
        scope.launch { CameraMirror.owner.collect { renderAll() } }
        scope.launch { RadarStore.census.collect { renderAll() } }
    }
}
