package es.penlopjo

import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.OsmRoute
import es.penlopjo.kovenav.core.OsmSteps
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.OsmValhalla
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Valhalla reply is decoded as the same [OsmPlan] the OSRM path produced.
 *
 * The fixture is the **measured** shape of the public reply
 * (`tmp/probes/2026-11-21-osm-offroad`): `shape` lives inside each leg (not at the top), the
 * maneuver carries `type` as an int, `length` in km, `time` in seconds, `begin_shape_index` /
 * `end_shape_index` pointing into the leg shape, and the Spanish `instruction` only when the
 * request asked `language = es`. A decoder that reads `distance` in meters, as OSRM answers,
 * divides the route by 1000; a decoder that looks for the geometry in a per-step `geometry`
 * field paints nothing on the map, and the log says nothing.
 *
 * The polyline of the fixture is the 4 points of the bench fixture ride
 * (`40.0000,-3.0000 → 40.0090,-3.0000 → 40.0090,-2.9950 → 40.0120,-2.9950`) encoded with
 * 6 digits, the Valhalla precision.
 */
class OsmValhallaTest {

    // The shape is the 6-digit polyline of the same 4 points, so the decode test reads the
    // string the public server sends, and no hard-coded fixture goes stale.
    private val pts = listOf(40.0 to -3.0, 40.009 to -3.0, 40.009 to -2.995, 40.012 to -2.995)
    private val shape = OsmRoute.encode(pts, 6)

    private fun reply(status: Int = 0, rough: Boolean = true, alternates: String? = null): String {
        val msg = if (status == 0) "Found route" else "No route from 40.0000 -3.0000 to 40.0120 -2.9950"
        // Todo T3.3: el bloque `alternates` va tras el `trip` (la forma de la respuesta de
        // Valhalla); el servidor público no lo contesta (medido), pero el decodificador se prueba.
        val altBlock = alternates?.let { ",\"alternates\":$it" } ?: ""
        return """
            {"trip":{"status":$status,"status_message":"$msg","units":"km","language":"es",
             "summary":{"length":2.0,"time":360},
             "legs":[{"shape":"$shape","summary":{"length":2.0,"time":360},
              "maneuvers":[
                {"type":1,"begin_shape_index":0,"end_shape_index":1,"length":1.0,"time":60,
                 "street_names":"","instruction":"Empieza la ruta","travel_type":"drive"},
                {"type":10,"begin_shape_index":1,"end_shape_index":3,"length":1.0,"time":300,
                 "street_names":["Calle de X"],"instruction":"Gira a la derecha en Calle de X",
                 "travel_type":"drive","exit_number":0${if (rough) ",\"rough\":true" else ""}
                }]}]}$altBlock}
        """.trimIndent()
    }

    /** Un alternativo con la forma de `trip` (TripPath): pierna con `shape` y `summary` arriba. */
    private fun alternate(lengthKm: Double, timeS: Int, shapeStr: String): String =
        """{"status":0,"summary":{"length":$lengthKm,"time":$timeS},
             "legs":[{"shape":"$shapeStr","summary":{"length":$lengthKm,"time":$timeS},"maneuvers":[]}]}"""

    /** Todo T3.3: la respuesta contesta `alternates` (TripPath con la forma de `trip`): cada uno
     *  decodifica sus totales, su carretera y su curvidad. El público no contesta ninguno
     *  (medido), pero el decodificador está listo y se prueba con la forma de la API. */
    @Test
    fun `the alternates decode their totals road and curviness`() {
        val altShape = OsmRoute.encode(listOf(40.0 to -3.0, 40.009 to -3.0, 40.009 to -2.995), 6)
        val plan = OsmValhalla.decode(reply(alternates = "[${alternate(1.5, 200, altShape)}]"))
        assertNotNull(plan)
        assertEquals(1, plan!!.alternates.size)
        assertEquals(1500, plan.alternates[0].meters)
        assertEquals(200, plan.alternates[0].seconds)
        assertEquals(3, plan.alternates[0].pts.size)
        assertNotNull(plan.alternates[0].curviness)
        assertTrue(plan.alternates[0].curviness!! >= 0.0)
    }

    /** Sin `alternates` (la respuesta medida del público) la lista queda vacía, y el plan lleva
     *  su propia puntuación de curvidad (la fila de la carta OFFROAD la lee). */
    @Test
    fun `a reply without alternates has none and the plan carries its curviness`() {
        val plan = OsmValhalla.decode(reply())
        assertNotNull(plan)
        assertEquals(0, plan!!.alternates.size)
        assertNotNull(plan.curviness)
        assertTrue(plan.curviness!! >= 0.0)
    }

    /** Un alternativo malformado (sin carretera) se salta, no se adivina: la carta pinta lo que
     *  el router contestó de verdad. */
    @Test
    fun `a malformed alternate is skipped not guessed`() {
        val bad = """{"status":0,"summary":{"length":1.0,"time":100},"legs":[]}"""
        val goodShape = OsmRoute.encode(listOf(40.0 to -3.0, 40.009 to -3.0), 6)
        val plan = OsmValhalla.decode(reply(alternates = "[$bad,${alternate(0.8, 90, goodShape)}]"))
        assertNotNull(plan)
        assertEquals(1, plan!!.alternates.size)
        assertEquals(800, plan.alternates[0].meters)
    }

    @Test
    fun `the reply decodes the steps, km, and seconds of the measured shape`() {
        val plan = OsmValhalla.decode(reply())
        assertEquals(2, plan!!.steps.size)
        assertEquals(2000, plan.totalMeters)     // `length` is km, OSRM answers meters
        assertEquals(360, plan.totalSeconds)
        assertEquals(1000, plan.steps[0].meters)
        assertEquals("depart", plan.steps[0].type)
        assertEquals("turn", plan.steps[1].type)
        assertEquals("right", plan.steps[1].modifier)
        assertEquals(2.0, plan.steps[1].kmEnd, 1e-6)
    }

    @Test
    fun `the geometry of a step is the slice of the leg shape`() {
        val plan = OsmValhalla.decode(reply())!!
        // The 6-digit string is decoded at the precision Google writes (the last unit is 1e-6 of a
        // degree, so a coordinate is read within one metre), and the sizes are the rule: the leg
        // has the whole road, and the two steps split it with no gap.
        assertEquals(4, plan.pts.size)
        assertEquals(2, plan.steps[0].pts.size)   // begin_shape_index 0 .. end_shape_index 1
        assertEquals(3, plan.steps[1].pts.size)   // 1 .. 3
        assertEquals(40.0, plan.pts[0].first, 1e-5)
        assertEquals(-3.0, plan.pts[0].second, 1e-5)
        assertEquals(4, plan.cum.size)            // the progress bar of the route
        // step 0 is 0..1 (2 points), step 1 starts at 1, so the road is 2 + 3 - 1 = 4: the slice
        // covers the leg with no gap and no repeated point.
        assertEquals(4, plan.steps[0].pts.size + plan.steps[1].pts.size - 1)
    }

    @Test
    fun `the Spanish the server wrote is the text the rider reads`() {
        val plan = OsmValhalla.decode(reply())!!
        assertEquals("Gira a la derecha en Calle de X", plan.steps[1].text)
        // The voice and the card read the same builder, so the instruction of Valhalla is not
        // re-spelled from the type int.
        assertEquals("Gira a la derecha en Calle de X", OsmSteps.instr(plan.steps[1]))
        assertEquals("Empieza la ruta", OsmSteps.instr(plan.steps[0]))
    }

    @Test
    fun `the rough km of the road is summed for the row`() {
        val withRough = OsmValhalla.decode(reply(rough = true))!!
        assertEquals(1.0f, withRough.roughKm)
        val flat = OsmValhalla.decode(reply(rough = false))!!
        assertEquals(0.0f, flat.roughKm)
    }

    @Test
    fun `no route answers null, not an empty plan`() {
        assertNull(OsmValhalla.decode(reply(status = 7)))
        assertTrue(KoveLog.dump().contains("el router no ha encontrado ruta"))
    }

    @Test
    fun `the ask is the motorcycle profile in Spanish`() {
        val body = OsmValhalla.bodyOf(listOf(40.0 to -3.0, 40.012 to -2.995))
        // The profile is the knob the public server answers (measured: the excludes do not).
        assertTrue("motorcycle: $body", body.contains("\"costing\":\"motorcycle\""))
        // OFFROAD no es autovía: el servidor contesta `use_highways=false` (sondeo 2026-12-29).
        assertTrue("no autovias: $body", body.contains("\"use_highways\":false"))
        assertTrue("Spanish", body.contains("\"language\":\"es\""))
        assertTrue("km", body.contains("\"units\":\"km\""))
        assertTrue("3 alternatives asked", body.contains("\"max_alternates\":3"))
        // The stop order is the route order, and both coordinates are named: `lat,lon` in an
        // array is the OSRM classic, Valhalla asks objects.
        val asked = body.substringAfter("\"locations\":[").substringBefore("]")
        assertTrue(asked.startsWith("{\"lat\":40.0,\"lon\":-3.0}"))
        assertTrue(asked.contains("{\"lat\":40.012,\"lon\":-2.995}"))
    }

    @Test
    fun `the tile of the fixture road is the road the decoder reads`() {
        // The polyline is asked with 6 digits (the Valhalla precision); `OsmRoute.polyline` is
        // the owner of the scaling, so the decoder reads the same points the map paints.
        val pts = OsmRoute.polyline(shape, 6)
        assertEquals(4, pts.size)
        assertEquals(40.0, pts[0].latitude, 1e-6)
        assertEquals(-3.0, pts[0].longitude, 1e-6)
    }

    /** Todo T3.1: la petición y la respuesta de `/height` **medidas** en el servidor público
     *  (2026-12-23): la forma plana (sin `range`) contesta el array `height` con una altitud por
     *  punto; un error contesta `error` y el decodificador responde `null` **con línea de log**
     *  (el rider sabe por qué no hay perfil, no un silencio). */
    @Test
    fun `the height ask is the lat lon shape the server reads`() {
        val body = OsmValhalla.heightBodyOf(listOf(40.0 to -1.0, 40.01 to -1.01))
        assertEquals("""{"shape":[{"lat":40.0,"lon":-1.0},{"lat":40.01,"lon":-1.01}]}""", body)
    }

    @Test
    fun `the measured height reply decodes one value per point`() {
        // Respuesta medida en el servidor público (2026-12-23, tres puntos cerca de Soria).
        val text =
            """{"shape":[{"lat":40.0,"lon":-1.0},{"lat":40.005,"lon":-1.0},{"lat":40.01,"lon":-1.005}],"height":[1443,1261,1199]}"""
        assertEquals(listOf(1443.0, 1261.0, 1199.0), OsmValhalla.decodeHeights(text))
    }

    @Test
    fun `the height error answers null, not empty heights`() {
        // El error medido del servidor público (400 «Failed to parse shape»).
        val text =
            """{"error_code":134,"error":"Failed to parse shape","status_code":400,"status":"Bad Request"}"""
        assertNull(OsmValhalla.decodeHeights(text))
        assertTrue(KoveLog.dump().contains("el servidor de altitud dijo: Failed to parse shape"))
        assertNull(OsmValhalla.decodeHeights("no es JSON"))
        assertNull(OsmValhalla.decodeHeights("""{"shape":[]}"""))
    }
}
