package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OsmValhalla
import es.penlopjo.kovenav.nav.OsmRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The OFFROAD ask is asserted on the **request text**, not on a socket: the public Valhalla
 * instance is the server the app asks (`OsmRouter.DEFAULT_HOST`), the body is the JSON that
 * server measures (`tmp/probes/2026-11-21-osm-offroad`), and `costing` is the only knob the
 * public instance answers. A body that sends `lat,lon` in an array is the OSRM classic and
 * answers a road that starts in the water; a body that sends the excludes the server ignores
 * is a knob that lies to the rider.
 */
class OsmRouterTest {

    @Test
    fun `the default server is the public Valhalla instance`() {
        assertTrue("valhalla: ${'$'}{OsmRouter.DEFAULT_HOST}", OsmRouter.DEFAULT_HOST.startsWith("https://valhalla1.openstreetmap.de"))
    }

    @Test
    fun `the locations are named lat and lon, in route order`() {
        val body = OsmValhalla.bodyOf(listOf(40.0 to -3.0, 40.009 to -2.995, 40.012 to -2.995))
        val asked = body.substringAfter("""\"locations\":["""").substringBefore("]")
        val parts = asked.split("},")
        assertEquals(3, parts.size)
        assertTrue("first stop: ${'$'}{parts[0]}", parts[0].contains("\"lat\":40.0") && parts[0].contains("\"lon\":-3.0"))
        assertTrue("last stop", parts[2].contains("\"lat\":40.012") && parts[2].contains("\"lon\":-2.995"))
    }

    @Test
    fun `the OFFROAD profile is bicycle, the language Spanish, the units km`() {
        val body = OsmValhalla.bodyOf(listOf(40.0 to -3.0, 40.012 to -2.995))
        assertTrue("bicycle: ${'$'}{body}", body.contains("\"costing\":\"bicycle\""))
        // OFFROAD lee como camino: el perfil de moto (aunque mande use_highways=false) se leía
        // como carretera para el rider (campo 2026-12-29), y bicycle es el perfil más quieto
        // que contesta el servidor (sondeo Fuensaldaña→Traspinedo 2026-12-29).
        assertTrue("sin opciones de moto: ${'$'}{body}", !body.contains("use_highways"))
        assertTrue("Spanish", body.contains("\"language\":\"es\""))
        assertTrue("km", body.contains("\"units\":\"km\""))
    }

    @Test
    fun `el perfil motorcycle explicito sigue pidiendo use_highways false`() {
        val body = OsmValhalla.bodyOf(listOf(40.0 to -3.0, 40.012 to -2.995), "motorcycle")
        assertTrue("no autovias: ${'$'}{body}", body.contains("\"use_highways\":false"))
    }

    @Test
    fun `the alternatives are asked, one row is allowed to become N`() {
        // The public instance answers one route today (measured), and the structure of the card
        // row (`card/alt::<n>`) is the door the N of the SDK sweep will ride through.
        val body = OsmValhalla.bodyOf(listOf(40.0 to -3.0, 40.012 to -2.995))
        assertTrue("3 asked: ${'$'}{body}", body.contains("\"max_alternates\":3"))
    }

    @Test
    fun `a card under the cap travels whole`() {
        val pts = (1..10).map { 40.0 + it / 100.0 to -3.0 }
        assertEquals(pts, OsmValhalla.capLocations(pts))
    }

    @Test
    fun `a dense card keeps first, last and evenly spread middles`() {
        // Field 2026-12-28: 97 stops answered `400 Exceeded max locations: 10` on the public
        // instance. The cap keeps the corridor (first + last) and spreads the middle stops.
        val pts = (0 until 97).map { 41.0 + it / 1000.0 to -4.0 - it / 1000.0 }
        val capped = OsmValhalla.capLocations(pts)
        assertEquals(OsmValhalla.MAX_LOCATIONS, capped.size)
        assertEquals(pts.first(), capped.first())
        assertEquals(pts.last(), capped.last())
        assertEquals(capped.size, capped.distinct().size)
        val idx = capped.map { p -> pts.indexOf(p) }
        assertEquals(0, idx.first())
        assertEquals(96, idx.last())
        assertTrue("ordered: $idx", idx.zipWithNext().all { (a, b) -> a < b })
        val gaps = idx.zipWithNext { a, b -> b - a }
        assertTrue("spread: $gaps", gaps.all { it >= 5 && it <= 20 })
    }

    @Test
    fun `the cap with room for two keeps the ends`() {
        val pts = (0 until 9).map { 40.0 + it / 100.0 to -3.0 }
        assertEquals(listOf(pts.first(), pts.last()), OsmValhalla.capLocations(pts, max = 2))
    }
}
