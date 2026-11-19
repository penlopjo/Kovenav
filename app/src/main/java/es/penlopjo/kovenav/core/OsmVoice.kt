package es.penlopjo.kovenav.core

/**
 * One thing the voice has to say, with the band it belongs to and whether the phone buzzes.
 * `buzz` is true on the closest maneuver band: gloves + the phone in a pocket is the case the
 * vibration is for (see [RadarWatch]), and a voice alone at 120 m is a voice the rider hears
 * after the turn.
 */
data class OsmSpeak(val text: String, val level: Int, val buzz: Boolean)

/**
 * The voice plan of a router road, as pure functions and one state object.
 *
 * Bands, in the order a rider meets them at speed:
 *
 * - **400 m** → `En 300 metros, gira a la derecha en Calle de X` (the advance: 24 s at 60 km/h,
 *   which is the time to choose the lane on a bike),
 * - **120 m** → `Gira a la derecha en Calle de X` + the buzz (7 s: the turn is the next metre),
 * - the destination at **150 m** → `Llega a tu destino`,
 * - **off route** → `Estás fuera de la ruta`, once per leave, so a rider who cuts a corner
 *   hears it once, not every second of the 1 Hz feed.
 *
 * Each band of a step is announced **once per ride**, the same rule the radar bands use
 * ([RadarWatch]): repeating the voice trains the rider to ignore it. The memory is keyed by
 * **step index**, so two turns of the same ride each get their own two calls, and the ride
 * does not speak the same turn twice.
 *
 * The meters of the advance band are rounded to hundreds: the rider cannot use `En 337 metros`,
 * and a voice that says a number the rider cannot verify against the road is noise.
 *
 * The state is a class, not Android: `OsmVoiceTest` walks the same rider through the bands on
 * the JVM, in the order the bands happen, and asserts that each is said once. The Android side
 * (`OsmNav`) only pushes the text to the phone's `TextToSpeech`, queued **after** the SDK's
 * voice (the SDK voice is never flushed by the router voice).
 */
object OsmVoice {

    /** The advance call: enough metres to pick the line at 60 km/h (24 s). */
    const val ADVANCE_M = 400

    /** The immediate call: 7 s at 60 km/h, and the buzz. */
    const val NEAR_M = 120

    /** The destination call. */
    const val ARRIVE_M = 150

    const val NONE = 0
    const val ADVANCE = 1
    const val NEAR = 2
    const val ARRIVE = 3
    const val OFF = 4

    const val OFF_TEXT = "Estás fuera de la ruta"

    /** The band the rider is in for this step. The closest band wins: at 110 m the advance
     *  band is inside it, and the rider must not hear `En 100 metros` after hearing the turn. */
    fun levelOf(g: OsmGuidance): Int = when {
        g.arrived -> ARRIVE
        g.metersToManeuver <= NEAR_M -> NEAR
        g.metersToManeuver <= ADVANCE_M -> ADVANCE
        else -> NONE
    }

    /** Metres rounded to hundreds, the number the rider can check against the road. */
    fun round100(meters: Int): Int = (meters / 100) * 100

    fun textOf(g: OsmGuidance, level: Int): String = when (level) {
        ARRIVE -> "Llega a tu destino"
        NEAR -> g.instr
        ADVANCE -> "En ${round100(g.metersToManeuver)} metros, ${g.instr}"
        OFF -> OFF_TEXT
        else -> ""
    }

    /** The plan for one beat, given the deepest band already announced for this step.
     *  `null` = nothing to say, which is the normal answer of most seconds of a ride. */
    fun plan(g: OsmGuidance, lastLevel: Int): Pair<String, Int>? {
        val lv = levelOf(g)
        if (lv == NONE || lv <= lastLevel) return null
        return textOf(g, lv) to lv
    }
}

/**
 * The announcement memory of one ride: which band of each step has been said, and whether the
 * current off-road leave has been said.
 *
 * Reset when the plan changes (a new route, a reroute, guidance stopped): a memory that
 * survives a new route has already "said" the first turn, so the rider never hears it.
 */
class OsmVoiceState {

    private val levels = HashMap<Int, Int>()
    private var offAnnounced = false

    fun reset() {
        levels.clear()
        offAnnounced = false
    }

    /** One beat of the 1 Hz guide. */
    fun plan(g: OsmGuidance): OsmSpeak? {
        if (g.offRoute) {
            if (offAnnounced) return null
            offAnnounced = true
            return OsmSpeak(OsmVoice.OFF_TEXT, OsmVoice.OFF, buzz = true)
        }
        // Back on the line: the next leave is a new leave, and it is announced.
        offAnnounced = false
        val lv = OsmVoice.levelOf(g)
        val last = levels[g.stepIndex] ?: 0
        if (lv == OsmVoice.NONE || lv <= last) return null
        levels[g.stepIndex] = lv
        return OsmSpeak(OsmVoice.textOf(g, lv), lv, buzz = lv == OsmVoice.NEAR)
    }

    /** The memory, for the log line and the test. */
    fun levelOf(stepIndex: Int): Int = levels[stepIndex] ?: 0
}
