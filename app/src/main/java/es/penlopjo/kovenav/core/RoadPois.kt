package es.penlopjo.kovenav.core

import com.google.android.libraries.places.api.model.Place
import es.penlopjo.kovenav.ui.PlacesSearch
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/** One POI that lies on the way, with where it falls along the route. */
data class RoadPoi(
    val placeId: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val kind: String,
    val icon: String,
    /** Kilometres of route at the point closest to this POI. */
    val kmAlong: Double,
    /**
     * Straight-line metres from the rider when the search ran (-1 = no fix). This is the
     * number Google Maps puts next to a POI: the rider reads `2,7 km`, not `km 40 of the
     * route`. Without it a station that is 2.7 km from the rider reads as a POI of a
     * 40 km corridor and cannot be told from one 30 km away.
     */
    val distRiderM: Int = -1,
)

/**
 * The POIs **of the route**, not of the rider's surroundings: what the rider will pass,
 * so a stop can be dropped in the middle of the ride (a gas station, a coffee, a radar).
 *
 * The corridor is **sampled in circles along the polyline, starting on the rider**: the
 * first circle is the rider's own position, and the rest are laid every 3 km forward
 * along the route. A POI is kept if it is within 3 km of the polyline: the projection
 * (`project`) is what says it is really on the way. The result is ordered by `kmAlong`,
 * which is also the order the waypoint is inserted in, so a POI added at km 40 lands
 * between the waypoints that bracket km 40, not at the end of the route.
 *
 * **Why circles and not the bounding box of the route** (the bug this replaces): Places
 * API (New) `SearchNearby` ranks by `DISTANCE` **only for a circular bias** — with a
 * rectangle the ranking falls back to prominence, so the 20 results of a 300 km route box
 * are the 20 most famous places in the box, and the station 2.7 km from the rider is not
 * among them. A circle returns the 20 closest to its centre, so the nearest POI is always
 * in the answer, and the circle chain is what covers the corridor a rider will ride.
 *
 * Each ticked category is **one billable `SearchNearby` per circle**, so the search runs
 * on the tick, never on a timer, and the circles of one refresh are capped
 * ([MAX_CIRCLES]) and split across the ticked categories: `Gasolinera` alone gets 12
 * circles (~36 km of corridor), six categories get 2 circles each. The console must have
 * Search Nearby enabled, or the log says the request was refused.
 */
object RoadPois {

    /** A category the rider can tick in the route card. */
    data class Cat(val label: String, val key: String, val icon: String, val type: Place.Type?)

    /**
     * What can be ticked. The commercial ones are Places `Place.Type`s.
     *
     * `Radar` has **no Places type** (the Places API has no speed-camera category), so it
     * is ticked with `type = null`: [refresh] skips it, and the radar rows come from
     * [RadarStore], the OSM census (`highway=speed_camera`), which is searched on the
     * same route corridor. The old "no source" note was a query bug: `node(w)` returns
     * only nodes that are members of a way, and speed cameras are stand-alone nodes.
     */
    val CATS = listOf(
        Cat("Gasolinera", "gas", "⛽", Place.Type.GAS_STATION),
        Cat("Taller", "taller", "🔧", Place.Type.CAR_REPAIR),
        Cat("Comida", "comida", "🍽", Place.Type.RESTAURANT),
        Cat("Café", "cafe", "☕", Place.Type.CAFE),
        Cat("Super", "super", "🛒", Place.Type.SUPERMARKET),
        Cat("Parking", "parking", "🅿", Place.Type.PARKING),
        Cat("Radar", "radar", "📷", null),
    )

    /** `2,7 km` / `480 m` for the POI rows; empty when the distance is unknown. */
    fun distLabel(meters: Int): String = when {
        meters < 0 -> ""
        meters < 950 -> "$meters m"
        else -> "%.1f km".format(meters / 1000.0)
    }

    /**
     * One `SearchNearby` per (ticked category × circle of the corridor), merged when all
     * of them have answered. [me] is the road-snapped position of the rider: it is the
     * **first** circle, so the closest POI is always searched, route or no route.
     */
    fun refresh(points: List<Pair<Double, Double>>, cats: Set<String>, me: Pair<Double, Double>?, search: PlacesSearch, cb: (List<RoadPoi>) -> Unit) {
        KoveRuntime.roadPois.value = emptyList()
        val wanted = CATS.filter { cats.contains(it.key) }
        val hasRoute = points.size >= 2
        if (wanted.isEmpty() || (!hasRoute && me == null)) {
            cb(emptyList())
            return
        }
        // `radar` is in this list: it is not a Places category, [RadarStore] answers it
        // on the same corridor, so `refresh` just does not search it.
        val noSource = wanted.filter { it.type == null }
        noSource.forEach { KoveLog.add("pois", "${it.label}: no se busca en Places (la respuesta viene de ${it.key} en RadarStore)") }
        val searchable = wanted.filter { it.type != null }
        if (searchable.isEmpty()) {
            cb(emptyList())
            return
        }
        // The circle budget of one refresh, split across the ticked categories: the cost
        // is bounded by [MAX_CIRCLES] `SearchNearby` per tick, not by the length of the
        // route, so ticking more categories buys less corridor each, never more requests.
        val cap = (MAX_CIRCLES / searchable.size).coerceAtLeast(1)
        val centers = corridorCenters(points, me, cap)
        val requests = centers.size * searchable.size
        KoveLog.add("pois", "$requests SearchNearby · ${centers.size} círculo(s) de ${RADIUS_KM} km · ${searchable.size} categoría(s)")
        val found = Collections.synchronizedList(mutableListOf<RoadPoi>())
        val pending = AtomicInteger(requests)
        searchable.forEach { cat ->
            centers.forEach { c ->
                // The REST type name is lowercase (`gas_station`), not the enum spelling.
                search.nearby(cat.type!!.name.lowercase(), c, RADIUS_KM) { raw ->
                    raw.forEach { r ->
                        val (kmA, off) = if (hasRoute) project(points, r.lat, r.lng) else 0.0 to 0.0
                        val dist = if (me == null) -1 else (km(me, r.lat to r.lng) * 1000).toInt()
                        // With a route, `off` says it is on the way; without one, the
                        // circle around the rider is the whole filter (Google Maps `cerca de mí`).
                        if (off <= MAX_OFF_KM) {
                            found.add(RoadPoi(r.id, r.name, r.lat, r.lng, cat.key, cat.icon, kmA, dist))
                        }
                    }
                    if (pending.decrementAndGet() == 0) {
                        val merged = found
                            .sortedWith(compareBy({ it.kmAlong }, { it.distRiderM }))
                            .distinctBy { it.placeId }
                        KoveLog.add("pois", "${merged.size} POI(s) en el camino · $requests petición(es)")
                        cb(merged)
                    }
                }
            }
        }
    }

    /**
     * How far the rider has to move for the list on screen to stop being the closest set:
     * the corridor the circles of one refresh cover. [MapPreviewActivity] uses it as the
     * door of the re-search, so **the cost is bounded by the coverage**: one category is
     * 12 circles (36 km of corridor, so a re-search every 10 km), six categories are 2
     * circles each (6 km, so a re-search every 6 km). Without this, 12 requests were
     * spent every 3 km of travel, which is 12 times the requests the coverage needs.
     */
    fun researchKm(cats: Set<String>): Double {
        val searchable = CATS.count { it.type != null && cats.contains(it.key) }
        if (searchable == 0) return Double.MAX_VALUE // nothing ticked: never re-search
        val cap = (MAX_CIRCLES / searchable).coerceAtLeast(1)
        // Clamped both ways: a 36 km coverage does not mean a list that is stale for 36 km
        // on a bike, and a coverage of 2 km is not worth a request every 2 km.
        return (cap * STEP_KM).coerceIn(3.0, 10.0)
    }

    /**
     * The circle centres of a refresh: **the rider first**, then one point of the
     * polyline every [STEP_KM] forward from where the rider projects on the route, up to
     * [cap], and the destination last so the end of the corridor is not left unsearched.
     *
     * With no route the answer is the rider alone, and the ticked categories become a
     * `cerca de mí` search. Public: [corridorCenters] is what the JVM test runs, the
     * sampling is a pure function of the polyline.
     */
    fun corridorCenters(points: List<Pair<Double, Double>>, me: Pair<Double, Double>?, cap: Int): List<Pair<Double, Double>> {
        val out = mutableListOf<Pair<Double, Double>>()
        if (me != null) out.add(me)
        if (points.size < 2) return out
        val cum = cumulative(points)
        // The search walks **forward** from the rider, not from the start of the route: a
        // rider at km 80 of a 200 km route gets the circles of km 83, 86, 89..., not of
        // km 3, 6, 9..., which are behind them and will never be ridden again.
        val start = if (me != null) projectFull(points, me.first, me.second).first else 0.0
        var k = start + STEP_KM
        while (out.size < cap && k < cum.last()) {
            out.add(pointAtKm(points, cum, k))
            k += STEP_KM
        }
        if (out.size < cap) out.add(points.last())
        return out
    }

    /** The point of the polyline that falls at [km] of the route (circle centre). */
    internal fun pointAtKm(points: List<Pair<Double, Double>>, cum: List<Double>, km: Double): Pair<Double, Double> {
        val i = (cum.indexOfFirst { it >= km }).coerceAtLeast(0)
        val a = points[i]
        val b = points[minOf(i + 1, points.lastIndex)]
        val seg = cum[minOf(i + 1, cum.lastIndex)] - cum[i]
        val t = if (seg > 1e-9) ((km - cum[i]) / seg).coerceIn(0.0, 1.0) else 0.0
        return (a.first + t * (b.first - a.first)) to (a.second + t * (b.second - a.second))
    }

    /** Where a point falls on the polyline: `(km along the route, km off the line)`. */
    fun project(points: List<Pair<Double, Double>>, lat: Double, lng: Double): Pair<Double, Double> {
        val (km, off, _) = projectFull(points, lat, lng)
        return km to off
    }

    /**
     * The same projection, and the **bearing of the segment the point projects onto**:
     * a radar's `direction` tag is a bearing, and to know whether the camera looks at
     * the rider it has to be compared with the bearing of the road it stands on.
     *
     * Returns `(km along, km off, bearing of that segment, degrees 0..360)`.
     */
    fun projectFull(points: List<Pair<Double, Double>>, lat: Double, lng: Double): Triple<Double, Double, Double> {
        var bestOff = Double.MAX_VALUE
        var bestKm = 0.0
        var bestBearing = 0.0
        var acc = 0.0
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            val dLat = b.first - a.first
            val dLng = b.second - a.second
            val len = dLat * dLat + dLng * dLng
            val t = if (len > 1e-12) {
                (((lat - a.first) * dLat + (lng - a.second) * dLng) / len).coerceIn(0.0, 1.0)
            } else {
                0.0
            }
            val p = (a.first + t * dLat) to (a.second + t * dLng)
            // Two distances, not one: `along` is how far the **foot of the projection** is
            // from the start of the segment (that is the km of the route the POI sits at),
            // `off` is the **perpendicular** distance from the POI to the segment (how far
            // off the road it is). The version of this function that used `km(a, p)` for
            // both made the corridor filter meaningless: a gas station 500 m off the road
            // reported `off` = the length of the segment it projects on (42 km on a motorway
            // stage), so it was thrown away as "too far from the route", and a POI 20 km
            // away on the side was kept. The two numbers measure different things.
            val along = km(a, p)
            val off = km(p, lat to lng)
            if (off < bestOff) {
                bestOff = off
                bestKm = acc + along
                bestBearing = bearing(a, b)
            }
            acc += km(a, b)
        }
        return Triple(bestKm, bestOff, bestBearing)
    }

    /** Compass bearing of a segment (0 = north), the same bearing OSM's `direction` uses. */
    fun bearing(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val φ1 = Math.toRadians(a.first)
        val φ2 = Math.toRadians(b.first)
        val Δλ = Math.toRadians(b.second - a.second)
        val y = Math.sin(Δλ) * Math.cos(φ2)
        val x = Math.cos(φ1) * Math.sin(φ2) - Math.sin(φ1) * Math.cos(φ2) * Math.cos(Δλ)
        return (Math.toDegrees(Math.atan2(y, x)) + 360.0) % 360.0
    }

    /** Cumulative kilometres at each route point, to insert a POI in route order. */
    fun cumulative(points: List<Pair<Double, Double>>): List<Double> {
        val out = mutableListOf(0.0)
        for (i in 1 until points.size) {
            out.add(out.last() + km(points[i - 1], points[i]))
        }
        return out
    }

    /**
     * Straight-line km, good enough at the scale of a ride (no arcs across continents).
     *
     * The equirectangular approximation: the longitude step is scaled by `cos(lat)`, and
     * the **scaled** value is what is squared. The previous form squared `dLng` and multiplied
     * by `cos(lat)`, which inflates every east-west leg by `1/sqrt(cos(lat))` (+14 % at
     * latitude 40): the km of the POI rows, the radar ordering, and the 1000/500/200 m
     * bands of the radar alerts all read off this function, so a "500 m" alert fired at
     * ~570 m real. The standard form is `sqrt(dLat² + (dLng·cos)²)`.
     */
    fun km(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val dLat = Math.toRadians(b.first - a.first)
        val dLng = Math.toRadians(b.second - a.second)
        val x = dLng * Math.cos(Math.toRadians((a.first + b.first) / 2))
        return 6371.0 * Math.sqrt(dLat * dLat + x * x)
    }

    /** Circle radius of a `SearchNearby`, in km. The Places API (New) cap is 50 km. It is
     *  deliberately tight: a 3 km circle around a motorway picks up villages, business parks and
     *  side roads that the rider will never pass. */
    private const val RADIUS_KM = 1.5
    /** Spacing of the circle centres along the polyline: consecutive circles overlap, so
     *  a POI between two of them is inside one of the two. The spacing follows the radius, so
     *  coverage is continuous without widening the corridor. */
    private const val STEP_KM = 1.5
    /** `SearchNearby` requests per refresh, split across the ticked categories. */
    private const val MAX_CIRCLES = 12
    /**
     * Farther off the line than this, the POI is not in the **list of stops the rider can insert**: it is
     * tighter than [RADIUS_KM], so a POI found in a 1,5 km circle on a service road 2 km away is not a stop
     * of this ride.
     *
     * It is **wider** than the cut of the rail (`RouteLine.MAX_OFF_KM`, lo que se ve desde el manillar, A32),
     * y a posta: la lista de paradas admite una gasolinera a la que se llega por un camino lateral, y el raíl
     * sólo pinta lo que el rider ve desde la carretera. **No** igualar los dos cortes: con la cota del raíl en
     * el corredor, la fila de chips pierde la parada que el rider sí puede elegir. */
    private const val MAX_OFF_KM = 1.0
}
