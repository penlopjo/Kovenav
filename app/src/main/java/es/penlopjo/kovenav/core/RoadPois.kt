package es.penlopjo.kovenav.core

import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.places.api.model.Place
import com.google.android.libraries.places.api.model.RectangularBounds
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
)

/**
 * The POIs **of the route**, not of the rider's surroundings: what the rider will pass,
 * so a stop can be dropped in the middle of the ride (a gas station, a coffee, a radar).
 *
 * The corridor is the route's bounding box with a 7 km margin, and a POI is kept only if
 * it is within 2 km of the polyline: the box is cheap to compute and the projection
 * (`project`) is what says it is really on the way. The result is ordered by `kmAlong`,
 * which is also the order the waypoint is inserted in, so a POI added at km 40 lands
 * between the waypoints that bracket km 40, not at the end of the route.
 *
 * Each ticked category is **one billable `SearchNearby`** (Places API (New)), ranked by
 * distance, so the search runs on the tick, never on a timer. The console must have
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
        Cat("Comida", "🍽", "comida", Place.Type.RESTAURANT),
        Cat("Café", "☕", "cafe", Place.Type.CAFE),
        Cat("Super", "🛒", "super", Place.Type.SUPERMARKET),
        Cat("Parking", "🅿", "parking", Place.Type.PARKING),
        Cat("Radar", "radar", "📷", null),
    )

    /** One search per ticked category, merged when all of them have answered. */
    fun refresh(points: List<Pair<Double, Double>>, cats: Set<String>, search: PlacesSearch, cb: (List<RoadPoi>) -> Unit) {
        KoveRuntime.roadPois.value = emptyList()
        val wanted = CATS.filter { cats.contains(it.key) }
        if (points.size < 2 || wanted.isEmpty()) {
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
        val box = corridor(points)
        val found = Collections.synchronizedList(mutableListOf<RoadPoi>())
        val pending = AtomicInteger(searchable.size)
        searchable.forEach { cat ->
            search.nearby(cat.type!!, box) { raw ->
                raw.forEach { r ->
                    val (km, off) = project(points, r.lat, r.lng)
                    if (off <= MAX_OFF_KM) {
                        found.add(RoadPoi(r.id, r.name, r.lat, r.lng, cat.key, cat.icon, km))
                    }
                }
                if (pending.decrementAndGet() == 0) {
                    val merged = found.sortedBy { it.kmAlong }.distinctBy { it.placeId }
                    KoveLog.add("pois", "${merged.size} POI(s) en el camino · ${searchable.size} categoría(s) buscadas")
                    cb(merged)
                }
            }
        }
    }

    /** The route's bounding box + 7 km, the corridor a rider can realistically reach. */
    private fun corridor(points: List<Pair<Double, Double>>): RectangularBounds {
        val lats = points.map { it.first }
        val lngs = points.map { it.second }
        // `RectangularBounds` takes corner `LatLng`s, not four numbers.
        return RectangularBounds.newInstance(
            LatLng(lats.min() - MARGIN_DEG, lngs.min() - MARGIN_DEG),
            LatLng(lats.max() + MARGIN_DEG, lngs.max() + MARGIN_DEG),
        )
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
    private fun km(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
        val dLat = Math.toRadians(b.first - a.first)
        val dLng = Math.toRadians(b.second - a.second)
        val x = dLng * Math.cos(Math.toRadians((a.first + b.first) / 2))
        return 6371.0 * Math.sqrt(dLat * dLat + x * x)
    }

    private const val MARGIN_DEG = 0.06
    private const val MAX_OFF_KM = 2.0
}
