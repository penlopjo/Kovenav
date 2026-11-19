package es.penlopjo.kovenav

import es.penlopjo.kovenav.nav.OsmRouter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The router ask is asserted on the **URL text**, not on a socket: the order of the
 * coordinates is the classic OSRM bug (sending `lat,lon` answers a road that starts in the
 * water), and the two knobs of the reply (`steps` and `overview=full` + `polyline`) are what
 * make the answer decodable by `OsmSteps`. A URL the decoder cannot read is a route that
 * never appears on the map, and the log says nothing.
 */
class OsmRouterTest {

    @Test
    fun `coordinates are lon,lat (the OSRM order)`() {
        val url = OsmRouter.urlOf(listOf(40.0 to -3.0, 40.009 to -2.995))
        assertTrue("lon first: $url", url.contains("-3.0,40.0;"))
        assertTrue("the second stop is lon,lat too", url.contains("-2.995,40.009"))
    }

    @Test
    fun `the knobs of a decodable reply are asked`() {
        val url = OsmRouter.urlOf(listOf(40.0 to -3.0, 40.009 to -2.995))
        assertTrue("steps asked: $url", url.contains("steps=true"))
        assertTrue("the whole road, not only the road of each step", url.contains("overview=full"))
        assertTrue("5-digit polyline", url.contains("geometries=polyline"))
    }

    @Test
    fun `the path is the driving endpoint of the chosen server`() {
        val url = OsmRouter.urlOf(listOf(40.0 to -3.0), "https://router.mio/es")
        assertTrue(url.startsWith("https://router.mio/es/route/v1/driving/"))
    }

    @Test
    fun `the default server is the public bike profile`() {
        val url = OsmRouter.urlOf(listOf(40.0 to -3.0, 40.009 to -2.995))
        assertTrue("OSRM bike: $url", url.startsWith("https://routing.openstreetmap.de/routed-bike"))
    }

    @Test
    fun `the fixture road is the road the decoder reads`() {
        // The same 4 points of the fixture ride: the URL asked, and the reply of that ask is
        // the fixture text `OsmStepsTest` decodes. The assertion is that the ask is a legal
        // OSRM URL of the points the decoder is tested on.
        val pts = listOf(
            40.0000 to -3.0000,
            40.0090 to -3.0000,
            40.0090 to -2.9950,
            40.0120 to -2.9950,
        )
        val url = OsmRouter.urlOf(pts)
        val asked = url.substringAfter("driving/").substringBefore("?").split(";")
        assertEquals(4, asked.size)
        assertEquals("-3.0,40.0", asked[0])
        assertEquals("-2.995,40.012", asked[3])
    }
}
