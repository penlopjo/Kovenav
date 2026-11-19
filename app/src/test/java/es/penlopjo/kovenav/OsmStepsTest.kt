package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.OsmRoute
import es.penlopjo.kovenav.core.OsmStep
import es.penlopjo.kovenav.core.OsmSteps
import es.penlopjo.kovenav.core.RoadPois
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * The router reply as a road with an odometer. The assertions are geometry-first, because
 * **geometry is what the 1 Hz guide integrates** ([OsmGuideTest]): a `distance` that disagrees
 * with the points by more than the router's rounding is a progress bar that is a lie on the bike
 * screen.
 *
 * The fixture is built from points, not typed (`OsmFixtures`), so `distance` and geometry are the
 * same numbers by construction, and the exact values here are computed with [RoadPois.km] — the
 * same haversine the app uses — not written as literals.
 */
class OsmStepsTest {

    private fun kmOf(pts: List<Pair<Double, Double>>): Double {
        var km = 0.0
        for (i in 1 until pts.size) km += RoadPois.km(pts[i - 1], pts[i])
        return km
    }

    /** A step built by hand, to test the words and the icons without a reply. */
    private fun step(
        type: String,
        modifier: String,
        name: String = "",
        ref: String = "",
        dest: String = "",
        exit: Int = 0,
    ) = OsmStep(type, modifier, name, ref, dest, exit, 100, 10, 0.0, 0.1, listOf(40.0 to -3.0))

    private fun ride() = OsmSteps.decode(OsmFixtures.reply(OsmFixtures.ride))!!

    @Test fun the_reply_of_the_ride_has_4_steps_and_one_road() {
        val plan = ride()
        assertEquals(4, plan.steps.size)
        // Each step's geometry starts at its maneuver point, and consecutive steps share that
        // point: the road is the concatenation **without** the duplicate, so 4 steps of 2+2+2+1
        // points are 4 points, not 7. A duplicated point is a zero-length segment, and a
        // zero-length segment is a bearing of 0: the heading-up camera points north on a turn.
        assertEquals(4, plan.pts.size)
        assertEquals(OsmFixtures.ride.flatMap { it.pts }.distinct(), plan.pts)
        assertEquals(plan.pts.size, plan.cum.size)
    }

    @Test fun the_odometer_is_the_geometry_and_the_distance_field() {
        val plan = ride()
        val kmAlpha = kmOf(OsmFixtures.ride[0].pts)
        val kmBeta = kmOf(OsmFixtures.ride[1].pts)
        val kmGamma = kmOf(OsmFixtures.ride[2].pts)

        assertEquals(0.0, plan.steps[0].kmStart, 1e-9)
        assertEquals(kmAlpha, plan.steps[0].kmEnd, 0.002)
        assertEquals(kmAlpha, plan.steps[1].kmStart, 0.002)
        assertEquals(kmAlpha + kmBeta, plan.steps[2].kmStart, 0.002)
        assertEquals(kmAlpha + kmBeta + kmGamma, plan.cum.last(), 0.002)

        // The `distance` field is the rounded km of each step: the odometer of the field must sit
        // on the geometry, never more than a rounding away.
        val byField = plan.steps.map { it.meters / 1000.0 }.fold(0.0) { a, d -> a + d }
        assertTrue(
            "la suma de distancias ($byField) es la geometría (${plan.cum.last()})",
            abs(byField - plan.cum.last()) < 0.004,
        )
    }

    @Test fun the_words_of_the_spanish_maneuvers() {
        val plan = ride()
        assertEquals("Sigue por Calle de Alpha", OsmSteps.instr(plan.steps[0]))
        assertEquals("Gira a la derecha en Calle de Beta", OsmSteps.instr(plan.steps[1]))
        assertEquals("En la rotonda, toma la salida 2 en Aparcamientos de Gamma", OsmSteps.instr(plan.steps[2]))
        assertEquals("Llega a tu destino", OsmSteps.instr(plan.steps[3]))
    }

    @Test fun the_words_of_the_maneuvers_a_router_adds() {
        assertEquals("Gira a la izquierda en X", OsmSteps.instr(step("turn", "left", "X")))
        assertEquals("Gira a la izquierda en X", OsmSteps.instr(step("turn", "turn_left", "X")))
        assertEquals("Gira bruscamente a la izquierda en X", OsmSteps.instr(step("turn", "sharp left", "X")))
        assertEquals("Gira levemente a la derecha en X", OsmSteps.instr(step("turn", "slight_right", "X")))
        // A maneuver with no road and no sign says the action, never an empty "en ".
        assertEquals("Gira a la derecha", OsmSteps.instr(step("turn", "right")))
        // The sign places are the door when the street name is not there (the motorway case).
        assertEquals("Gira a la derecha hacia Madrid", OsmSteps.instr(step("turn", "right", "", "", "Madrid")))
        assertEquals("Gira a la derecha en C-310", OsmSteps.instr(step("turn", "right", "", "C-310")))
        // The name is what the rider matches against the street in front: it is the only road word.
        assertEquals("Gira a la derecha en C-310", OsmSteps.instr(step("turn", "right", "C-310", "N-340")))
        assertEquals("Al final de la calle, gira a la izquierda en X", OsmSteps.instr(step("end of road", "left", "X")))
        assertEquals("Haz un cambio de sentido en X", OsmSteps.instr(step("uturn", "uturn", "X")))
        assertEquals("Incorpórate a la derecha en A-2", OsmSteps.instr(step("merge", "slight right", "A-2")))
        assertEquals("Coge la salida a la derecha hacia Barcelona", OsmSteps.instr(step("on ramp", "right", "", "", "Barcelona")))
        assertEquals("Mantente a la izquierda en X", OsmSteps.instr(step("fork", "left", "X")))
        // A roundabout with no exit number says the direction, not an empty "salida ".
        assertEquals("En la rotonda, gira a la derecha en X", OsmSteps.instr(step("roundabout", "right", "X")))
        // `continue` and `new name` are the road the rider is on, not a turn.
        assertEquals("Continúa por C-310", OsmSteps.instr(step("continue", "straight", "C-310")))
        assertEquals("Continúa", OsmSteps.instr(step("continue", "straight")))
        assertEquals("Empieza la ruta", OsmSteps.instr(step("depart", "none")))
    }

    @Test fun the_kove_icons_of_the_ride() {
        val plan = ride()
        assertEquals(0, OsmSteps.icon(plan.steps[0]))     // depart: no arrow
        assertEquals(2, OsmSteps.icon(plan.steps[1]))     // right
        assertEquals(8, OsmSteps.icon(plan.steps[2]))     // roundabout
        assertEquals(11, OsmSteps.icon(plan.steps[3]))    // arrive
    }

    @Test fun the_kove_icons_of_the_rest_of_the_table() {
        // The ids the Kove HUD has slots for: 1 hard left, 2 hard right, 3 slight left,
        // 4 slight right, 7 u-turn, 8 roundabout, 11 destination, 0 nothing.
        assertEquals(1, OsmSteps.icon(step("turn", "sharp left", "X")))
        assertEquals(1, OsmSteps.icon(step("turn", "left", "X")))
        assertEquals(3, OsmSteps.icon(step("turn", "slight left", "X")))
        assertEquals(4, OsmSteps.icon(step("turn", "slight right", "X")))
        assertEquals(2, OsmSteps.icon(step("turn", "sharp right", "X")))
        assertEquals(7, OsmSteps.icon(step("turn", "uturn", "X")))
        assertEquals(7, OsmSteps.icon(step("uturn", "none", "X")))
        assertEquals(8, OsmSteps.icon(step("roundabout", "left", "X", exit = 3)))
        assertEquals(11, OsmSteps.icon(step("arrive", "none", "X")))
        assertEquals(0, OsmSteps.icon(step("continue", "slight left", "X")))
        assertEquals(0, OsmSteps.icon(step("new name", "none", "X")))
        assertEquals(0, OsmSteps.icon(step("depart", "none", "X")))
        assertEquals(2, OsmSteps.icon(step("on ramp", "right", "X")))
        // A `fork` is a direction to keep, so it gets the arrow of that direction.
        assertEquals(1, OsmSteps.icon(step("fork", "left", "X")))
    }

    @Test fun seconds_and_distance_of_the_whole_ride() {
        val plan = ride()
        assertEquals(1761, plan.totalMeters)
        assertEquals(220, plan.totalSeconds)
        assertEquals(OsmFixtures.ride.sumOf { it.seconds }, plan.totalSeconds)
        assertEquals(1001, plan.steps[0].meters)
        assertEquals(120, plan.steps[0].seconds)
        assertEquals(0, plan.steps[3].meters)
        assertEquals(0, plan.steps[3].seconds)
    }

    @Test fun polyline5_of_the_ride_round_trips_and_polyline6_is_the_lakes() {
        val pts = OsmFixtures.ride.flatMap { it.pts }.distinct()
        assertEquals(pts, OsmRoute.polyline(OsmFixtures.encoded(pts, 5), 5).map { it.latitude to it.longitude })
        assertEquals(pts, OsmRoute.polyline(OsmFixtures.encoded(pts, 6), 6).map { it.latitude to it.longitude })
        // The fixture encoder is the **reference** encoder: the 4 points `OsmRouteTest` pins
        // encode to the string that test asserts, so the fixture and the app's decoder are one
        // contract, proved by the test that already pins the decoder.
        assertEquals(
            "{uq{FgbgLgh@{w@jbBbsCzlzsGwzzhF",
            OsmFixtures.encoded(
                listOf(41.3835 to 2.1714, 41.3901 to 2.1805, 41.3742 to 2.1568, -3.9861 to 40.4742),
                5,
            ),
        )
        // `polyline6` is the 10^6 scale: reading a 6-digit road at 5 digits is the route at a
        // tenth of its size, which is a road the rider sees as a dot.
        val lakes = listOf(41.383521 to 2.171400, 41.390100 to 2.180500, 41.374200 to 40.474190)
        val p6 = OsmFixtures.encoded(lakes, 6)
        assertEquals(lakes, OsmRoute.polyline(p6, 6).map { it.latitude to it.longitude })
        // Read at 5 digits the same string is a tenth of the road: the scale is in the decoder,
        // not in the string, and this is the number the field check reads.
        val as5 = OsmRoute.polyline(p6, 5).map { it.latitude to it.longitude }
        assertEquals(3, as5.size)
        assertTrue("la escala manda", abs(as5[1].first - lakes[1].first) > 4.0)
    }

    @Test fun a_reply_that_is_not_an_osrm_route_is_not_read() {
        assertNull(OsmSteps.decode(OsmFixtures.reply(OsmFixtures.ride, ok = false)))
        assertNull(OsmSteps.decode(OsmFixtures.reply(OsmFixtures.ride, withSteps = false)))
        assertNull(OsmSteps.decode(""))
        assertNull(OsmSteps.decode("not json at all"))
        assertNull(OsmSteps.decode("<html>502 Bad Gateway</html>"))
        // A Valhalla reply (`trip`) has no `routes[0].legs[0].steps`, so it is not read as OSRM.
        assertNull(OsmSteps.decode("""{"trip":{"osm":{}}}"""))
        // legs with no steps: no road, so nothing is published.
        assertNull(OsmSteps.decode("""{"code":"Ok","routes":[{"distance":0,"duration":0,"legs":[{"steps":[]}]}]}"""))
        // No routes at all (the `NoRoute` case has a `code`, and this is the reply of a server
        // that answered an empty route).
        assertNull(OsmSteps.decode("""{"code":"Ok","routes":[]}"""))
    }

    @Test fun a_step_with_no_geometry_is_a_step_the_guide_cannot_project_onto() {
        val noGeo = OsmSteps.decode(
            """{"code":"Ok","routes":[{"distance":426,"duration":60,"legs":[{"steps":[
              {"distance":426,"duration":60,"name":"Calle de Beta","type":"turn","modifier":"right"}]}]}]}"""
        )!!
        assertEquals(1, noGeo.steps.size)
        // The odometer is the `distance` field, so the km are known, but the line has no point:
        // `OsmGuide.guide` answers null and the guide keeps the last card, not a card of a road
        // the projection cannot see.
        assertEquals(0, noGeo.pts.size)
        assertEquals(0.426, noGeo.steps[0].kmEnd, 1e-9)
        assertNull(OsmSteps.decode("""{"code":"Ok","routes":[{"distance":426,"duration":60,"legs":[]}]}"""))
    }

    @Test fun publishing_a_router_road_is_the_same_door_as_an_imported_gpx() {
        val plan = ride()
        OsmSteps.publish(plan, "OSM de la prueba")
        assertEquals(plan.pts, KoveState.routeEnvelope.value.map { it.latitude to it.longitude })
        OsmSteps.publish(OsmPlan(emptyList(), emptyList(), 0, 0, emptyList()), "nada")
        // Publicar nada no borra la ruta: el rider sigue viendo la carretera que tenía.
        assertEquals(plan.pts, KoveState.routeEnvelope.value.map { it.latitude to it.longitude })
        assertEquals(plan.pts.size, plan.pts.distinct().size)
    }
}
