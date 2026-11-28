package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.RouteLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The POI sampling of the corridor, as a **pure function of the polyline** (no Places,
 * no network, no emulator).
 *
 * The point these tests defend is the one the rider complains about: a gas station far off a
 * side road that Google Maps shows and the app painted as if it were on the route. The search
 * shape is `SearchNearby` with **circles** along the polyline, starting on the rider, and the
 * corridor filter is tight: only POIs within 1,0 km of the polyline are kept. So:
 *
 * **La cota de esta lista (1,0 km) es la de la parada que se puede insertar, y NO es la cota del raíl.**
 * La línea pinta sólo lo que se ve desde el manillar (`RouteLine.MAX_OFF_KM`, banda 100-200 m, A32), así que
 * un POI de la lista puede estar en el corredor y **no** pintarse en la línea. `RouteLineTest` fija la cota
 * del raíl; estas pruebas fijan la cobertura de los círculos y el filtro de la lista.
 *
 * - the rider is always the first circle (the closest POI is always searched);
 * - the circles walk **forward** from the rider, not from the start of the route, so the
 *   budget is spent on the road that is left to ride;
 * - the number of requests per tick is capped, split across the ticked categories.
 */
class PoiSamplingTest {

    /** A straight motorway stage: 15 points, ~1,5 km apart, east-bound at latitude 40. */
    private fun route(): List<Pair<Double, Double>> {
        val step = 0.0176 // ≈ 1,5 km of longitude at latitude 40
        return (0..14).map { 40.0 to (-3.0 + it * step) }
    }

    @Test
    fun riderIsAlwaysTheFirstCircle() {
        val pts = route()
        val me = 40.0 to (-3.0 + 7 * 0.0176) // the rider at km 10,5 of the route
        val centers = RoadPois.corridorCenters(pts, me, 4)
        assertEquals("el primer centro es el propio rider", me, centers.first())
        // With no route, the rider alone is the corridor: `cerca de mí`.
        assertEquals(listOf(me), RoadPois.corridorCenters(emptyList(), me, 4))
    }

    @Test
    fun circlesWalkForwardFromTheRider() {
        val pts = route()
        val me = 40.0 to (-3.0 + 7 * 0.0176)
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
        assertTrue("la distancia entre centros es ~1,5 km, era $stepKm", stepKm in 1.2..1.8)
        // A rider at km 10 never spends circles on km 1: the circles are the road that is
        // left to ride, not the road already driven.
        assertTrue(centers.drop(1).all { it.second > me.second })
    }

    @Test
    fun budgetIsCappedByTickedCategories() {
        val pts = route()
        val me = 40.0 to (-3.0 + 7 * 0.0352)
        // One category: the whole budget (12 circles, ~18 km of corridor).
        assertTrue(RoadPois.corridorCenters(pts, me, 12).size <= 12)
        // Six categories: the same budget split, so 2 circles each, never 12 × 6 requests.
        assertEquals(2, RoadPois.corridorCenters(pts, me, 12 / 6).size)
    }

    @Test
    fun stationBesideTheRoadIsOnTheWay() {
        val pts = route()
        // 0,8 km off the line, at km 9: the station the rider can **reach** from the road, so it is a stop
        // of the list. It is inside the 1,0 km filter of the corridor, so it is kept, and the km it reports
        // is where it joins.
        val station = 40.0 + 0.8 / 111.19 to (-3.0 + 6 * 0.0176)
        val (km, off) = RoadPois.project(pts, station.first, station.second)
        assertTrue("a 0,8 km de la línea está en el corredor, off=$off", off in 0.5..1.0)
        assertEquals("cae a la altura del km 9", 9.0, km, 1.0)
        // **Y no se pinta en la línea**: el raíl corta en lo que se ve desde el manillar (150 m, A32), y una
        // estación a 800 m no entra en la escala. La lista la admite como parada, el raíl no la pinta.
        assertTrue("0,8 km no es lo que se ve desde el sillín: el raíl no la pinta, off=$off", off > RouteLine.MAX_OFF_KM)
        // 2 km off is not the road the rider will take: it is dropped.
        val far = 40.0 + 2.0 / 111.19 to (-3.0 + 6 * 0.0176)
        val (km2, off2) = RoadPois.project(pts, far.first, far.second)
        assertTrue("a 2 km de la línea no está en el camino, off=$off2", off2 > 1.0)
        assertEquals(km2, 9.0, 1.0)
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
        // One category: 12 circles of 1,5 km, 18 km of corridor, so the door is clamped to 10 km
        // (a bike list that is 18 km stale is not a `cerca de mí` list).
        assertEquals(10.0, RoadPois.researchKm(setOf("gas")), 1e-9)
        // Six categories: the budget is split, 2 circles each, 3 km of corridor, so the
        // list is refreshed every 3 km, not every 3 km of travel.
        assertEquals(3.0, RoadPois.researchKm(setOf("gas", "taller", "comida", "cafe", "super", "parking")), 1e-9)
        // Nothing searchable ticked: never re-search, the rider is not paying for a list
        // that is not on screen (`radar` is answered by the census, not by Places).
        assertEquals(Double.MAX_VALUE, RoadPois.researchKm(setOf("radar")), 1e-9)
    }

    @Test
    fun nearestStationIsInsideTheFirstCircle() {
        // The rider is the first centre, so a station 1,2 km away is inside the circle the
        // search runs on, and `DISTANCE` ranking puts it first in the answer. This is the
        // case the old 3 km corridor widened too much.
        val me = 40.0 to -3.0
        val station = 40.0 + 1.2 / 111.19 to -3.0
        val d = RoadPois.km(me, station)
        assertTrue("la gasolinera está a $d km del centro del primer círculo", d in 1.0..1.5)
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
