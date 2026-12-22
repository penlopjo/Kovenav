package es.penlopjo.kovenav.core

import android.content.Context
import com.google.android.gms.maps.model.LatLng

/** The next radar ahead of the rider, the card the phone map shows. */
data class RadarAhead(
    val id: Long,
    /** `Radar 50 · A-6 km 171` (OSM label when there is one). */
    val label: String,
    val limitKmh: Int?,
    /** Metres of route left to the camera. */
    val meters: Int,
    /** False when OSM says the camera looks the other way: it does not see this ride. */
    val facing: Boolean,
)

/** A fired alert: the band crossed (1000 / 500 / 200 m), for the card, the voice, the log. */
data class RadarAlert(
    val id: Long,
    val label: String,
    val limitKmh: Int?,
    val meters: Int,
    val band: Int,
)

/**
 * The radar watch: the 1 Hz turn-by-turn loop feeds it the **road-snapped position**,
 * and it turns the radars of the corridor into alerts on approach.
 *
 * How the distance is measured: the position is projected on the route polyline
 * ([RoadPois.project]), which gives the km of the route the rider is at, so the
 * distance to a radar is `radar.kmAlong − kmPos` in **route** metres, not as the crow
 * flies. On a parallel service road the crow-flies distance says "radar at 200 m"
 * when the camera is 4 km ahead on the autovía; the projection does not lie.
 *
 * Bands, each announced **once per radar per ride** (the map, the voice and the buzz
 * are a bike, so repeating them is noise):
 * - **1000 m** → the card appears (informational), no sound.
 * - **500 m** → voice: `Radar 50, 500 metros`. Google Maps says it the same way, and
 *   the rider has 500 m to lift the throttle on a Kove.
 * - **200 m** → voice `Radar 50, 200 metros, inmediato` + the buzz (gloves, the phone
 *   in a pocket: the buzz is what gets noticed).
 *
 * A radar OSM tags with a bearing that points away from the road's bearing is skipped
 * ([RadarOnRoute.facing] = false): a camera looking at the opposite carriageway is not
 * a risk on this ride, and alerting for it trains the rider to ignore the alerts.
 *
 * The voice and the buzz go through [RideAlerter] (Todo T0.5, extracted **without changing
 * this behaviour**): the voice is queued **after** the SDK's guidance voice (never flushing
 * it: the SDK's turn voice is more important than the radar voice), only with the voice
 * guidance switch on, and once per radar per band; the buzz needs `VIBRATE`.
 */
object RadarWatch {

    /** The route polyline and its radars, as RadarStore computed them for this route. */
    private var routePts: List<Pair<Double, Double>> = emptyList()
    private var radars: List<RadarOnRoute> = emptyList()
    private var appContext: Context? = null
    /** The polyline the corridor was last searched for, so the 1 Hz loop does not re-search. */
    private var corridorFor = ""

    /** radar id → the deepest band already announced, so each radar alerts once per band. */
    private val announced = HashMap<Long, Int>()

    /** Built at app launch: keeps the context the corridor search needs. The voice and the
     *  buzz live in [RideAlerter] (Todo T0.5), built next to this one at launch. */
    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** The route changed: the alert memory is dropped, the watch restarts on the new corridor. */
    fun setRoute(points: List<Pair<Double, Double>>, radarList: List<RadarOnRoute>) {
        routePts = points
        radars = radarList
        announced.clear()
        // The same camera on a new route is a new episode: the alerter's memory goes too
        // (Todo T0.5), or the radar would stay silent on the second ride of the same camera.
        RideAlerter.resetEpisodes()
        KoveState.radarAhead.value = null
        KoveState.radarAlert.value = null
        val facing = radarList.count { it.facing }
        KoveLog.add(
            "radar",
            "vigilancia: ${radarList.size} radares en la ruta · $facing mirando · bandas 1000/500/200 m",
        )
    }

    /**
     * The corridor the watch alerts on, loaded from the app's **own route store**
     * ([RouteStore]): guidance can start from the phone UI (`MainActivity` calls
     * `navigate` directly, no map screen open), and that path never runs the map's POI /
     * radar refresh. The route signature is the polyline: a new route re-searches, the
     * same route does not re-search every second of a 4-hour ride.
     */
    private fun ensureCorridor() {
        if (routePts.size >= 2) return
        val ctx = appContext ?: return
        // la carretera del SDK (la poligonal que publican las sondas de `Calcular` y la ruta guiada) es
        // la que paga los círculos cuando la carta tiene **una sola parada**: la recta de paradas es un
        // punto, y los círculos alrededor de ese punto no tocan la carretera, así que el censo no
        // encuentra ningún radar y la línea pintaba 0 marcas
        val pts = RouteRoad.of(
            RouteStore.pointsOf(RouteStore.load(ctx)),
            KoveState.routeEnvelope.value,
        )
        if (pts.size < 2) {
            KoveState.radarAhead.value = null
            return
        } 
        val sig = pts.joinToString(",") { "${it.first},${it.second}" }
        if (sig == corridorFor) return
        corridorFor = sig
        RadarStore.refresh(ctx, pts) { list -> setRoute(pts, list) }
    }

    /** One 1 Hz step, called from the turn-by-turn loop with the road-snapped position. */
    fun tick(pos: LatLng?) {
        if (!KoveState.radarWatchOn.value) {
            KoveState.radarAhead.value = null
            return
        }
        ensureCorridor()
        if (pos == null || routePts.size < 2 || radars.isEmpty()) {
            KoveState.radarAhead.value = null
            return
        }
        val (kmPos, offPos, _) = RoadPois.projectFull(routePts, pos.latitude, pos.longitude)
        // More than 1 km off the line: the rider is off route and the SDK is rerouting,
        // so the corridor the radars sit on is not the one being ridden right now.
        if (offPos > 1.0) {
            KoveState.radarAhead.value = null
            return
        }
        val next = radars
            .filter { it.facing && it.kmAlong > kmPos }
            .minByOrNull { it.kmAlong }
        if (next == null) {
            KoveState.radarAhead.value = null
            return
        }
        val meters = ((next.kmAlong - kmPos) * 1000).toInt()
        if (meters > 1000) {
            KoveState.radarAhead.value = null
            return
        }
        val label = radarLabel(next)
        KoveState.radarAhead.value = RadarAhead(next.radar.id, label, next.radar.limitKmh, meters, true)
        val band = when {
            meters <= 200 -> 200
            meters <= 500 -> 500
            else -> 1000
        }
        if (band <= (announced[next.radar.id] ?: 0)) return
        announced[next.radar.id] = band
        KoveState.radarAlert.value = RadarAlert(next.radar.id, label, next.radar.limitKmh, meters, band)
        KoveLog.add("radar", "radar a $meters m (banda $band) · $label")
        if (band == 200) RideAlerter.buzz()
        if (band >= 500) {
            // Once per radar per band: the episode key is the memory `announced` keeps, and
            // `RideAlerter` repeats neither the episode nor a muted voice (Todo T0.5).
            RideAlerter.speak(
                if (band == 200) "$label, inmediato" else "$label, $meters metros",
                "radar:${next.radar.id}:$band",
            )
        }
    }

    /** The text the card, the voice and the log all use. */
    private fun radarLabel(r: RadarOnRoute): String {
        val limit = r.radar.limitKmh?.let { "Radar $it" } ?: "Radar"
        return if (r.radar.label.isBlank()) limit else "$limit · ${r.radar.label}"
    }
}
