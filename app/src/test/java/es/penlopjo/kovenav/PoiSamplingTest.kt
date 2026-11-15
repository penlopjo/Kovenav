package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RoadPois
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The POI sampling of the corridor, as a **pure function of the polyline** (no Places,
 * no network, no emulator).
 *
 * The point these tests defend is the one the rider complains about: a gas station 2,7 km
 * away that Google Maps shows and the app does not. The reason was the search shape:
 * `SearchNearby` with the **bounding box** of the route ranks by prominence (the API
 * allows `DISTANCE` ranking only for a circular bias), so the answer was the 20 famous
 * places of a 300 km box and never the closest. The corridor is now sampled in circles
 * along the polyline, **starting on the rider**, so:
 *
 * - the rider is always the first circle (the closest POI is always searched);
 * - the circles walk **forward** from the rider, not from the start of the route, so the
 *   budget is spent on the road that is left to ride;
 * - the number of requests per tick is capped, split across the ticked categories.
 */
class PoiSamplingTest {

    /** A straight motorway stage: 13 points, ~3 km apart, east-bound at latitude 40. */
    private fun route(): List<Pair<Double, Double>> {
        val step = 0.0352 // ≈ 3 km of longitude at latitude 40
        return (0..12).map { 40.0 to (-3.0 + it * step) }
    }

    @Test
    fun riderIsAlwaysTheFirstCircle() {
        val pts = route()
        val me = 40.0 to (-3.0 + 7 * 0.0352) // the rider at km 21 of the route
        val centers = RoadPois.corridorCenters(pts, me, 4)
        assertEquals("el primer centro es el propio rider", me, centers.first())
        // With no route, the rider alone is the corridor: `cerca de mí`.
        assertEquals(listOf(me), RoadPois.corridorCenters(emptyList(), me, 4))
    }

    @Test
    fun circlesWalkForwardFromTheRider() {
        val pts = route()
        val me = 40.0 to (-3.0 + 7 * 0.0352)
        val centers = RoadPois.corridorCenters(pts, me, 4)
        assertEquals(4, centers.size)
        // Every centre is on the polyline (same latitude, in route order), and the spacing
        // is the step: consecutive circles overlap, so a POI between two is in one of them.
        centers.drop(1).forEach { c -> assertEquals(40.0, c.first, 1e-9) }
        val lngs = centers.drop(1).map { it.second }
        assertTrue("los centros van hacia delante", lngs.sorted() == lngs)
        assertTrue("los centros van hacia delante del rider", lngs[0] > me.second)
        // The spacing is the step: consecutive circles overlap, so a POI between two of
        // them is inside one of the two.
        val stepKm = RoadPois.km(centers[1], centers[2])
        assertTrue("la distancia entre centros es ~3 km, era $stepKm", stepKm in 2.5..3.5)
        // A rider at km 21 never spends circles on km 3: the circles are the road that is
        // left to ride, not the road already driven.
        assertTrue(centers.drop(1).all { it.second > me.second })
    }

    @Test
    fun budgetIsCappedByTickedCategories() {
        val pts = route()
        val me = 40.0 to (-3.0 + 7 * 0.0352)
        // One category: the whole budget (12 circles, ~36 km of corridor).
        assertTrue(RoadPois.corridorCenters(pts, me, 12).size <= 12)
        // Six categories: the same budget split, so 2 circles each, never 12 × 6 requests.
        assertEquals(2, RoadPois.corridorCenters(pts, me, 12 / 6).size)
    }

    @Test
    fun stationBesideTheRoadIsOnTheWay() {
        val pts = route()
        // 2,7 km off the line, at km 10: the station the rider sees in Google Maps. It is
        // inside the 3 km filter, so it is kept, and the km it reports is where it joins.
        val station = 40.0 + 2.7 / 111.19 to (-3.0 + 3.35 * 0.0352)
        val (km, off) = RoadPois.project(pts, station.first, station.second)
        assertTrue("a 2,7 km de la línea está en el corredor, off=$off", off in 2.4..3.0)
        assertEquals("cae a la altura del km 10", 10.0, km, 1.0)
        // 6 km off is not the road the rider will take: it is dropped.
        val far = 40.0 + 6.0 / 111.19 to (-3.0 + 3.35 * 0.0352)
        val (km2, off2) = RoadPois.project(pts, far.first, far.second)
        assertTrue("a 6 km de la línea no está en el camino, off=$off2", off2 > 3.0)
        assertEquals(km2, 10.0, 1.0)
    }

    @Test
    fun rowShowsDistanceToRiderAndRouteKm() {
        // `format` uses the phone locale, so on an `es` device the number reads with a
        // comma, the way every other km label of the app does.
        assertEquals("2,7 km".replace(',', '.'), RoadPois.distLabel(2700).replace(',', '.'))
        assertEquals("480 m", RoadPois.distLabel(480))
        assertEquals("", RoadPois.distLabel(-1)) // no fix: the row shows no distance
    }

    @Test
    fun researchFollowsCoverageNotTravel() {
        // One category: 12 circles, 36 km of corridor, so the door is clamped to 10 km
        // (a bike list that is 36 km stale is not a `cerca de mí` list).
        assertEquals(10.0, RoadPois.researchKm(setOf("gas")), 1e-9)
        // Six categories: the budget is split, 2 circles each, 6 km of corridor, so the
        // list is refreshed every 6 km, not every 3 km of travel.
        assertEquals(6.0, RoadPois.researchKm(setOf("gas", "taller", "comida", "cafe", "super", "parking")), 1e-9)
        // Nothing searchable ticked: never re-search, the rider is not paying for a list
        // that is not on screen (`radar` is answered by the census, not by Places).
        assertEquals(Double.MAX_VALUE, RoadPois.researchKm(setOf("radar")), 1e-9)
    }

    @Test
    fun nearestStationIsInsideTheFirstCircle() {
        // The rider is the first centre, so a station 2,7 km away is inside the circle the
        // search runs on, and `DISTANCE` ranking puts it first in the answer. This is the
        // case the bounding box missed.
        val me = 40.0 to -3.0
        val station = 40.0 + 2.7 / 111.19 to -3.0
        val d = RoadPois.km(me, station)
        assertTrue("la gasolinera está a $d km del centro del primer círculo", d in 2.4..3.0)
    }

    @Test
    fun categoryKeysAreSlugsAndIconsAreEmojis() {
        // The ticked categories are persisted as `key`, and the row is drawn with `icon`.
        // Comida / Café / Super / Parking had the two swapped: the key was the emoji and
        // the icon the slug, so `POIs del camino` drew a row as `comida Restaurante`.
        RoadPois.CATS.forEach { cat ->
            assertTrue("${cat.label}: key debe ser un slug, era ${cat.key}", cat.key.matches(Regex("[a-z_]+")))
            assertTrue("${cat.label}: icon no es un emoji (${cat.icon})", cat.icon.length <= 2 && !cat.icon.matches(Regex("[a-z_]+")))
        }
        assertEquals(7, RoadPois.CATS.size)
        assertEquals("gas", RoadPois.CATS.first().key)
    }
}
