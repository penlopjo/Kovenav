package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RoadPois
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The router replies the tests read, built from geometry, not typed by hand.
 *
 * **The distances are computed from the points** ([RoadPois.km]), so the odometer the decoder
 * rebuilds from `distance` and the odometer [es.penlopjo.kovenav.core.OsmGuide] integrates from
 * geometry are the same numbers, and a step boundary that geometry and `distance` disagree about
 * is visible in a test (a router that rounds `distance` per step is what this asserts).
 *
 * The polyline is encoded with the **reference** encoder: the 4 points of
 * `OsmRouteTest.polyline_pares_4` encode to the string that test already asserts
 * (`{uq{FgbgLgh@{w@jbBbsCzlzsGwzzhF`), so the fixture and the app's decoder are the same
 * contract, checked by the test that pins the decoder.
 */
object OsmFixtures {

    /** One step of a router reply: the maneuver (`type`/`modifier`), the road it happens on
     *  (`name`), the seconds it takes, and the points of its geometry, **starting at the maneuver
     *  point** (OSRM puts the maneuver at the start of the step). */
    data class FxStep(
        val type: String,
        val modifier: String,
        val name: String,
        val seconds: Int,
        val pts: List<Pair<Double, Double>>,
        val ref: String = "",
        val dest: String = "",
        val exit: Int = 0,
        val signName: String = "",
    )

    fun encoded(pts: List<Pair<Double, Double>>, digits: Int = 5): String {
        val f = 10.0.pow(digits.toDouble())
        var prevLat = 0L
        var prevLng = 0L
        val sb = StringBuilder()
        for (p in pts) {
            val lat = Math.round(p.first * f)
            val lng = Math.round(p.second * f)
            sb.append(chunk(lat - prevLat))
            sb.append(chunk(lng - prevLng))
            prevLat = lat
            prevLng = lng
        }
        return sb.toString()
    }

    private fun chunk(v: Long): String {
        // The reference encoder shifts first and negates with ~ *after* the shift, so the
        // continuation bits are the ones the decoder reads.
        var n = v shl 1
        if (v < 0) n = (n.inv())
        val sb = StringBuilder()
        while (n >= 0x20) {
            sb.append((((n and 0x1F) or 0x20) + 63).toInt().toChar())
            n = n shr 5
        }
        sb.append((n + 63).toInt().toChar())
        return sb.toString()
    }

    fun stepDistance(pts: List<Pair<Double, Double>>): Int {
        if (pts.size < 2) return 0
        var km = 0.0
        for (i in 1 until pts.size) km += RoadPois.km(pts[i - 1], pts[i])
        return (km * 1000).roundToInt()
    }

    /** The OSRM-shaped reply of `steps`, with `distance`/`duration` of the route equal to the sum
     *  of the steps, as a router writes them. */
    fun reply(steps: List<FxStep>, digits: Int = 5, ok: Boolean = true, withSteps: Boolean = true): String {
        val totalD = steps.sumOf { stepDistance(it.pts) }
        val totalT = steps.sumOf { it.seconds }
        val sb = StringBuilder("{")
        sb.append("\"code\":\"").append(if (ok) "Ok" else "Error").append("\",")
        sb.append("\"routes\":[{\"distance\":").append(totalD).append(",\"duration\":").append(totalT)
        sb.append(",\"geometry\":\"").append(encoded(steps.flatMap { it.pts }, digits)).append("\"")
        sb.append(",\"legs\":[{\"distance\":").append(totalD).append(",\"duration\":").append(totalT)
        if (withSteps) {
            sb.append(",\"steps\":[")
            steps.forEachIndexed { i, s ->
                if (i > 0) sb.append(",")
                sb.append("{")
                sb.append("\"distance\":").append(stepDistance(s.pts)).append(",")
                sb.append("\"duration\":").append(s.seconds).append(",")
                sb.append("\"name\":\"").append(s.name).append("\"")
                // OSRM answers `type`/`modifier`/`exit_count` **inside** `maneuver`, and `name`/
                // `ref`/`destinations` at the step level: the fixture is written in the shape the
                // routers really send, so the decoder is tested on that shape.
                sb.append(",\"maneuver\":{\"type\":\"").append(s.type)
                sb.append("\",\"modifier\":\"").append(s.modifier).append("\"")
                if (s.exit > 0) sb.append(",\"exit_count\":").append(s.exit)
                if (s.dest.isNotEmpty()) sb.append(",\"exit_to\":\"").append(s.dest).append("\"")
                sb.append("},")
                sb.append("\"geometry\":\"").append(encoded(s.pts, digits)).append("\"")
                if (s.ref.isNotEmpty()) sb.append(",\"ref\":\"").append(s.ref).append("\"")
                if (s.dest.isNotEmpty()) sb.append(",\"destinations\":\"").append(s.dest).append("\"")
                if (s.signName.isNotEmpty()) sb.append(",\"exit_names\":[\"").append(s.signName).append("\"]")
                sb.append("}")
            }
            sb.append("]")
        }
        sb.append("}]}")   // close leg obj, legs array
        sb.append("]}")     // close routes array, root obj
        return sb.toString()
    }

    /** The ride the tests walk: north on Calle de Alpha, right onto Calle de Beta, the roundabout,
     *  and the destination. The geometry is a 1 km + 426 m + 333 m ride, ~1.76 km. */
    val ride = listOf(
        FxStep(
            "depart", "none", "Calle de Alpha", 120,
            listOf(40.0000 to -3.0000, 40.0090 to -3.0000),
        ),
        FxStep(
            "turn", "right", "Calle de Beta", 60,
            listOf(40.0090 to -3.0000, 40.0090 to -2.9950),
        ),
        FxStep(
            "roundabout", "right", "Aparcamientos de Gamma", 40,
            listOf(40.0090 to -2.9950, 40.0120 to -2.9950),
            exit = 2, signName = "A-2",
        ),
        FxStep(
            "arrive", "none", "", 0,
            listOf(40.0120 to -2.9950),
        ),
    )
}
