package es.penlopjo.kovenav

import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.OsmRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The OSM router reply, decoded on the JVM:
 *
 * - **polyline precision 5 and 6** (`geometry=polyline` is 5, `polyline6` is 6): the strings are
 *   the output of a reference encoder over known points, so decoding them has to give exactly
 *   those points. Reading a 6-digit route with precision 5 divides every coordinate by 10, and a
 *   route of 6 km becomes 600 m — the rider sees no road, so the precision is part of the test.
 * - **GeoJSON order is `[lon, lat]`**: a decoder that reads `lat, lon` puts a route of Andorra in
 *   the Indian Ocean. The pairs must land in the order they appear (the direction of the route is
 *   what the bearing of the camera and the corridor of the stops use).
 * - **the format is picked by the text**: `{`/`[` is JSON, `<` is XML (the GPX/KML door reads it
 *   on its own side), anything else is a polyline string.
 * - **publishing an imported route raises the framing counter**: a router road is drawn with the
 *   5 % margin (the points are the road), and the counter is a press, so importing twice frames
 *   twice. `MapCentre.frameOf` sees the whole line, not only the two ends.
 */
class OsmRouteTest {

    private fun nearly(a: Double, b: Double, eps: Double = 1e-6) = kotlin.math.abs(a - b) < eps

    @Test fun polyline_precision5_is_the_route_the_router_answered() {
        val s = "{uq{FgbgLgh@{w@jbBbsCzlzsGwzzhF"
        val pts = OsmRoute.polyline(s, 5)
        assertEquals(4, pts.size)
        val want = listOf(
            LatLng(41.3835, 2.1714),
            LatLng(41.3901, 2.1805),
            LatLng(41.3742, 2.1568),
            LatLng(-3.9861, 40.4742),
        )
        pts.forEachIndexed { i, p ->
            assertTrue("punto $i lat", nearly(p.latitude, want[i].latitude))
            assertTrue("punto $i lng", nearly(p.longitude, want[i].longitude))
        }
    }

    @Test fun polyline_precision6_keeps_the_decimals() {
        val s = "aez|mAoapcCg{KuuP~mppuAujg`hA"
        val pts = OsmRoute.polyline(s, 6)
        assertEquals(3, pts.size)
        assertTrue("6 dígitos", nearly(pts[0].latitude, 41.383521, 1e-7))
        assertTrue("6 dígitos en el fin", nearly(pts[2].longitude, 40.474190, 1e-7))
        // La misma cadena leída con precisión 5 multiplica por 10 cada coordenada: la prueba deja
        // escrito que la precisión se paga en la escala (un camino de 6 km se ve como uno de 60 km).
        // El LatLng del SDK recorta la latitud al polo, así que el número con escala se comprueba
        // en los deltas, no en el LatLng: el síntoma en el campo es una ruta que sube a lat 90.
        val scaled = OsmRoute.polyline(s, 5)
        val raw = OsmRoute.deltasOf(s)
        val f5 = Math.pow(10.0, 5.0)
        assertTrue("p5: el delta leído / escala da la latitud x10: delta=${raw[0]} / $f5 = ${raw[0] / f5} (esperado ${pts[0].latitude * 10.0})",
            nearly(raw[0] / f5, pts[0].latitude * 10.0, 1e-6))
        assertTrue("el LatLng recortado avisa: ${scaled[0]}", scaled[0].latitude == 90.0)
    }

    @Test fun geojson_reads_lon_first() {
        val json = """
            {"type":"Feature","properties":{"name":"camino"},"geometry":{"type":"LineString",
            "coordinates":[[2.1714,41.3835],[2.1805,41.3901],[2.1568,41.3742]]}}
        """.trimIndent()
        val pts = OsmRoute.geoJson(json)
        assertEquals(3, pts.size)
        assertEquals(41.3835, pts[0].latitude, 1e-9)
        assertEquals(2.1714, pts[0].longitude, 1e-9)
        assertEquals(41.3742, pts[2].latitude, 1e-9)
    }

    @Test fun geojson_multiline_and_altitude_keep_the_order() {
        val json = """
            {"type":"MultiLineString","coordinates":[[[2.17,41.38,120],[2.18,41.39,122]],
            [[2.19,41.40,118],[2.20,41.41,115]]]}
        """.trimIndent()
        val pts = OsmRoute.geoJson(json)
        assertEquals(4, pts.size)
        assertEquals(listOf(41.38, 41.39, 41.40, 41.41), pts.map { it.latitude })
    }

    @Test fun decode_picks_the_format_by_the_text() {
        val json = OsmRoute.decode("""{"type":"LineString","coordinates":[[2.17,41.38]]}""", "ruta.geojson")
        assertEquals(1, json.size)
        val poly = OsmRoute.decode("{uq{FgbgLgh@{w@jbBbsCzlzsGwzzhF", "ruta.polyline")
        assertEquals(4, poly.size)
        val xml = OsmRoute.decode("<gpx><trk><trkpt lat=\"41.38\" lon=\"2.17\"/></trk></gpx>", "ruta.gpx")
        assertTrue("el XML es la puerta de GpxKml", xml.isEmpty())
        assertTrue("vacío no pinta nada", OsmRoute.decode("   ", "vacio.txt").isEmpty())
    }

    @Test fun polyline6_in_the_name_decodes_with_six_digits() {
        val pts = OsmRoute.decode("aez|mAoapcCg{KuuP~mppuAujg`hA", "ruta.polyline6")
        assertEquals(3, pts.size)
        assertTrue("el nombre manda la precisión", nearly(pts[0].latitude, 41.383521, 1e-7))
    }

    @Test fun publishing_a_router_road_frames_it_with_the_road_margin() {
        val before = KoveState.routesFrame.value
        val pts = listOf(LatLng(40.0, -3.0), LatLng(40.4, -4.0), LatLng(40.2, -3.5))
        OsmRoute.publish(pts, "test")
        assertEquals(pts, KoveState.routeEnvelope.value)
        assertEquals(before.first + 1, KoveState.routesFrame.value.first)
        // La línea del router es la carretera: el arco está dentro del marco con margen corto.
        val box = MapCentre.frameOf(pts, 0.05f, 0.004)
        assertTrue("la curva del router está en el marco", box.contains(LatLng(40.21, -3.52)))
        assertEquals(listOf(40.0 to -3.0, 40.4 to -4.0, 40.2 to -3.5), OsmRoute.points(pts))
        OsmRoute.publish(emptyList(), "test vacío")
        assertEquals(pts, KoveState.routeEnvelope.value)   // publicar nada no borra la ruta
        assertEquals(before.first + 1, KoveState.routesFrame.value.first)
    }
}
