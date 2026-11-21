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
    fun `the profile is motorcycle, the language Spanish, the units km`() {
        val body = OsmValhalla.bodyOf(listOf(40.0 to -3.0, 40.012 to -2.995))
        assertTrue("motorcycle: ${'$'}{body}", body.contains("\"costing\":\"motorcycle\""))
        assertTrue("Spanish", body.contains("\"language\":\"es\""))
        assertTrue("km", body.contains("\"units\":\"km\""))
    }

    @Test
    fun `the alternatives are asked, one row is allowed to become N`() {
        // The public instance answers one route today (measured), and the structure of the card
        // row (`card/alt::<n>`) is the door the N of the SDK sweep will ride through.
        val body = OsmValhalla.bodyOf(listOf(40.0 to -3.0, 40.012 to -2.995))
        assertTrue("3 asked: ${'$'}{body}", body.contains("\"max_alternates\":3"))
    }
}
