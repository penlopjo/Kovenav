package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.Json
import es.penlopjo.kovenav.core.JsonSmall
import es.penlopjo.kovenav.core.OsmGuide
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.OsmRoute
import es.penlopjo.kovenav.core.OsmStep
import es.penlopjo.kovenav.core.OsmSteps
import es.penlopjo.kovenav.core.RoadPois
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The decoder read against a **real OSRM reply** (the bike profile of `routing.openstreetmap.de`,
 * Valladolid → Madrid, trimmed to the first 13 steps + the arrival), which is the only reply the
 * tests can use that was not written by the test author.
 *
 * The fixture lives in `src/test/resources/osrm-valladolid-trim.json` (2026-11-20, benchmarked
 * from the PC with the app's `User-Agent`, HTTP 200, `code: Ok`, 416 steps, 207.892 m). The
 * numbers the assertions check were measured with the app's own reader, not typed from the docs.
 */
class OsmRealReplyTest {

    private fun reply(): String =
        checkNotNull(OsmRealReplyTest::class.java.classLoader.getResource("osrm-valladolid-trim.json"))
            .readText()

    /** Measured, not assumed: the app's `polyline` at precision 5 starts each step geometry on
     *  its `maneuver.location` and the length of the geometry equals the step's `distance`
     *  (step 12: geometry 3,478 km, `distance` 3478 m, start 41,702230,-4,759210 vs location
     *  41,702232,-4,759208). With 6 digits the whole road falls to 1/10 of its size, and with
     *  the `\\` of the raw text read by regex the decoder explodes the line into 5377 km. */
    @Test fun the_real_reply_decodes_into_the_steps_the_router_answered() {
        val p = checkNotNull(OsmSteps.decode(reply(), 5))
        assertEquals(14, p.steps.size)
        // the geometry odometer of the 14 steps matches the distance the router published
        var geo = 0.0
        for (s in p.steps) {
            for (k in 1 until s.pts.size) {
                geo += RoadPois.km(s.pts[k - 1], s.pts[k])
            }
        }
        assertEquals(4.785, geo, 0.01)
        assertEquals(4.785, p.totalMeters / 1000.0, 0.01)
        // the last step is the arrival and the odometer ends on it
        assertEquals("arrive", p.steps.last().type)
        assertEquals(4.778, p.steps.last().kmEnd, 0.02)
        val first = p.steps.first()
        assertTrue("el paso de salida arranca en Valladolid: ${first.kmStart}", first.kmStart < 0.001)
    }

    /** Measured in the reply: the bike profile answers the Spanish roundabouts without
     *  `exit_count`, so the rider gets the road he leaves the circle on, not a numbered exit.
     *  Step 11 (roundabout, name empty, ref `VA-900` on the next step) is the case. */
    @Test fun the_exit_of_the_roundabout_is_a_roundabout_shape_not_a_hard_right() {
        val p = checkNotNull(OsmSteps.decode(reply(), 5))
        val exit = p.steps.first { it.type == "exit roundabout" }
        val round = p.steps.first { it.type == "roundabout" }
        assertEquals(0, round.exit)
        assertEquals(8, OsmSteps.icon(round))
        assertEquals(8, OsmSteps.icon(exit))
        assertTrue("la salida de la rotonda dice la carretera: ${OsmSteps.instr(exit)}", OsmSteps.instr(exit).contains("rotonda"))
        // el ref se usa cuando la salida no tiene nombre; la salida de la replica real tiene
        // nombre ("Avenida Pernalta"), y `onto` prefiere el nombre (medido). La puerta del ref
        // se prueba con el paso sintético, que es el anillo de la VA-900 sin nombre de calle.
        assertEquals("Sal de la rotonda en VA-900", OsmSteps.instr(
            OsmStep(type = "exit roundabout", modifier = "", name = "", ref = "VA-900", dest = "",
                exit = 0, meters = 700, seconds = 120, kmStart = 0.0, kmEnd = 0.7, pts = listOf())))
    }

    /** The guide must be able to walk the real road: the rider on the first step sees the first
     *  maneuver, and the arrival is the last step. */
    @Test fun the_real_road_is_a_road_the_guide_can_walk() {
        val p = checkNotNull(OsmSteps.decode(reply(), 5))
        val start = p.steps[0].pts.first()
        val g = checkNotNull(OsmGuide.guide(p, start.first, start.second))
        // OSRM pone la maniobra al inicio del paso: el rider en el km 0 ve el primer giro (el
        // paso 0 mide 62 m en la replica), y el paso en el que rueda es el 0
        assertEquals(0, g.stepIndex)
        assertEquals(1, g.nextIndex)
        assertTrue("el primer giro esta a 62 m: ${g.metersToManeuver}", g.metersToManeuver in 55..68)
        assertTrue("el primer giro es el primer paso: ${g.instr}", g.instr.startsWith("Gira"))
        val end = p.steps[12].pts.last()
        val g2 = checkNotNull(OsmGuide.guide(p, end.first, end.second))
        assertTrue("el final de la carretera dice llegada: ${g2.instr}", g2.instr.contains("Llega"))
        // the line published is the road the phone and the TFT paint
        assertTrue("la línea del plan llega a Madrid: ${p.pts.size} puntos", p.pts.size > 100)
    }

    /** `geometries=polyline` answers 5 digits; the app's decoder must read them as 5.
     *  Reading 6 divides the road by 10: the rider sees a line 1/10 of its length (a few meters
     *  of road), and the guide never leaves step 0. */
    @Test fun five_digits_read_the_real_road_and_six_divide_it_by_ten() {
        val p5 = checkNotNull(OsmSteps.decode(reply(), 5))
        val p6 = checkNotNull(OsmSteps.decode(reply(), 6))
        // el odometer viene de la distancia publicada por el router, no de la geometria: es el
        // mismo en los dos casos. Lo que la precision cambia es la LONGITUD DE LA LINEA (la que
        // pintan el overlay y el TFT, y la que la posicion se proyecta): 4,78 km con 5 digitos,
        // 0,478 con 6 (medido en la replica): con la linea corta el rider queda fuera
        // la linea pegada del fixture recortado salta de Valladolid a Madrid (los pasos 13-415
        // se quitaron, y cada geometria de paso esta codificada en posiciones absolutas: el
        // hueco del recorte es carretera de verdad). Lo que se compara es la suma de la
        // geometria de cada paso, que si es la carretera: 4,785 km con 5 digitos, 1/10 con 6
        fun lineSum(p: OsmPlan): Double {
            var km = 0.0
            for (s in p.steps) for (k in 1 until s.pts.size) km += RoadPois.km(s.pts[k - 1], s.pts[k])
            return km
        }
        assertEquals(4.785, lineSum(p5), 0.01)
        // con 6 digitos la linea queda a 1/10 de su tamano: medido 0,55 km (no 0,478,
        // porque la distancia haversine de las lineas comprimidas no es lineal), y el rider que
        // rueda por la carretera de 4,8 km queda fuera de una linea de medio kilometro
        assertTrue("la linea de 6 digitos es de medio kilometro: ${lineSum(p6)}", lineSum(p6) < 0.8)
        val g5 = checkNotNull(OsmGuide.guide(p5, p5.steps[12].pts.last().first, p5.steps[12].pts.last().second))
        // el rider parado en el ultimo punto del paso 12 se proyecta en el final de la
        // carretera, que es el paso de llegada (13): la guia dice Llega
        assertEquals(13, g5.stepIndex)
        assertTrue("la llegada es la ultima maniobra: ${g5.instr}", g5.instr.startsWith("Llega"))
        // el sintoma de la precision mal leida es el rider REAL sobre la linea comprimida: la
        // posicion de Valladolid (41,70, -4,75) cae a ~4,6 grados de la linea que el decoder
        // pone en (4,17, -0,47) -> offKm de miles de km, y la guia nunca sale del paso 0
        val real = p5.steps[12].pts.last()
        val g6 = checkNotNull(OsmGuide.guide(p6, real.first, real.second))
        assertTrue("el rider real esta fuera de la linea de 6 digitos: ${g6.offKm}", g6.offKm > 100)
        assertEquals(1, g6.stepIndex) // la guia arranca en el primer paso con maniobra real, y nunca sale de el
    }

    /** The app's `polyline` reader on the first geometry as the **JSON reader** gives it: the
     *  double-backslash escapes of the raw text must become one character, because a regex over
     *  the text hands the decoder a stream that explodes the line to 5377 km (measured
     *  2026-11-20, the same string read by the reader is 62 m). */
    @Test fun the_geometry_of_the_real_reply_is_a_line_of_its_size() {
        val root = checkNotNull(JsonSmall.parse(reply()) as? Json.Obj)
        val steps = ((((root.o("routes") as Json.Arr).at(0) as Json.Obj).o("legs") as Json.Arr)
            .at(0) as Json.Obj).o("steps") as Json.Arr
        val geom = (steps.at(0) as Json.Obj).s("geometry")
        val pts = OsmRoute.polyline(geom, 5)
        var km = 0.0
        for (k in 1 until pts.size) km += RoadPois.km(pts[k - 1].latitude to pts[k - 1].longitude, pts[k].latitude to pts[k].longitude)
        assertEquals(0.062, km, 0.01) // step 0: 62 m, measured in the reply
    }
}
