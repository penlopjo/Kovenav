package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OsmGuide
import es.penlopjo.kovenav.core.OsmGuidance
import es.penlopjo.kovenav.core.OsmSteps
import es.penlopjo.kovenav.core.OsmVoice
import es.penlopjo.kovenav.core.OsmVoiceState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The voice plan, walked by the same JVM rider as the guide: the bands in the order a rider meets
 * them at speed, and **each band said once per ride**. Repeating a band is the bug the rider
 * reports as "la voz no para de hablar", and the radar watch already closes it for the radars
 * ([es.penlopjo.kovenav.core.RadarWatch]) — the same rule is written here for the router guide.
 *
 * The buzz is on the closest band only: at 120 m (7 s at 60 km/h) gloves + the phone in a pocket
 * are the case a voice alone cannot cover, and a voice at 400 m is a voice the rider hears with
 * time to pick the line.
 */
class OsmVoiceTest {

    private val plan = OsmSteps.decode(OsmFixtures.reply(OsmFixtures.ride))!!

    private fun g(lat: Double, lng: Double) = OsmGuide.guide(plan, lat, lng)!!

    /** A guidance built by hand: these asserts are the band rule, not the projection, so the
     *  boundaries (400 m, 120 m, arrived) are tested on the metres, not on a fixture geometry. */
    private fun at(metersTo: Int, arrived: Boolean = false, off: Boolean = false, step: Int = 0) =
        OsmGuidance(
            stepIndex = step,
            nextIndex = step + 1,
            kmAlong = 1.0,
            offKm = if (off) 2.0 else 0.0,
            metersToManeuver = metersTo,
            road = "Calle de Alpha",
            nextRoad = "Calle de Beta",
            instr = "Gira a la derecha en Calle de Beta",
            icon = 2,
            remainingMeters = 900,
            remainingSeconds = 60,
            bearing = 0.0,
            offRoute = off,
            arrived = arrived,
        )

    @Test fun the_bands_are_the_metres_a_rider_decides_with() {
        assertEquals(OsmVoice.NONE, OsmVoice.levelOf(at(401)))
        assertEquals(OsmVoice.ADVANCE, OsmVoice.levelOf(at(400)))
        assertEquals(OsmVoice.ADVANCE, OsmVoice.levelOf(at(121)))
        assertEquals(OsmVoice.NEAR, OsmVoice.levelOf(at(120)))
        assertEquals(OsmVoice.NEAR, OsmVoice.levelOf(at(1)))
        assertEquals(OsmVoice.ARRIVE, OsmVoice.levelOf(at(0, arrived = true)))
        assertEquals(400, OsmVoice.ADVANCE_M)
        assertEquals(120, OsmVoice.NEAR_M)
        // The closest band wins: at 110 m the advance band is inside it, and a rider must not
        // hear "En 100 metros" after hearing the turn.
        assertEquals(OsmVoice.NEAR, OsmVoice.levelOf(at(110)))
    }

    @Test fun the_advance_says_rounded_hundreds_and_the_near_band_the_turn() {
        assertEquals(300, OsmVoice.round100(391))
        assertEquals(300, OsmVoice.round100(300))
        assertEquals(0, OsmVoice.round100(99))
        assertEquals("En 300 metros, Gira a la derecha en Calle de Beta", OsmVoice.textOf(at(391), OsmVoice.ADVANCE))
        assertEquals("En 200 metros, Gira a la derecha en Calle de Beta", OsmVoice.textOf(at(299), OsmVoice.ADVANCE))
        assertEquals("Gira a la derecha en Calle de Beta", OsmVoice.textOf(at(116), OsmVoice.NEAR))
        assertEquals("Llega a tu destino", OsmVoice.textOf(at(0, arrived = true), OsmVoice.ARRIVE))
        assertEquals("Estás fuera de la ruta", OsmVoice.textOf(at(200, off = true), OsmVoice.OFF))
        assertEquals("", OsmVoice.textOf(at(600), OsmVoice.NONE))
    }

    @Test fun the_walk_of_the_rider_says_each_band_once() {
        val v = OsmVoiceState()
        // 701 m: nothing to say, which is the normal answer of most seconds of a ride.
        assertNull(v.plan(g(40.0030, -3.0000)))
        // 391 m: the advance, with the hundreds the rider can check against the road.
        val a = v.plan(g(40.0061, -3.0000))!!
        assertEquals(OsmVoice.ADVANCE, a.level)
        assertEquals("En 300 metros, Gira a la derecha en Calle de Beta", a.text)
        assertTrue("la voz de 400 m no hace vibrar el teléfono", !a.buzz)
        // The same band, two beats later: the rider already heard it.
        assertNull(v.plan(g(40.0061, -3.0000)))
        // 168 m: inside the band already said, so silent.
        assertNull(v.plan(g(40.0075, -3.0000)))
        // 116 m: the turn, and the buzz.
        val n = v.plan(g(40.00885, -3.0000))!!
        assertEquals(OsmVoice.NEAR, n.level)
        assertEquals("Gira a la derecha en Calle de Beta", n.text)
        assertTrue("la voz de 120 m hace vibrar", n.buzz)
        assertNull(v.plan(g(40.00895, -3.0000)))
        // The roundabout is another step: its own advance, then its own turn.
        val r = v.plan(g(40.0090, -2.9975))!!
        assertEquals(OsmVoice.ADVANCE, r.level)
        assertEquals("En 200 metros, En la rotonda, toma la salida 2 en Aparcamientos de Gamma", r.text)
        assertNull(v.plan(g(40.0090, -2.9975)))
        val rn = v.plan(g(40.0090, -2.9950))!!
        assertEquals(OsmVoice.NEAR, rn.level)
        assertEquals("En la rotonda, toma la salida 2 en Aparcamientos de Gamma", rn.text)
        assertTrue(rn.buzz)
        // The destination, once.
        val d = v.plan(g(40.0120, -2.9950))!!
        assertEquals(OsmVoice.ARRIVE, d.level)
        assertEquals("Llega a tu destino", d.text)
        assertTrue(!d.buzz)
        // Nothing left to say: the ride is spoken.
        assertNull(v.plan(g(40.0120, -2.9950)))
    }

    @Test fun off_route_is_said_once_per_leave() {
        val v = OsmVoiceState()
        val off = v.plan(g(40.0090, -2.9700))!!
        assertEquals(OsmVoice.OFF, off.level)
        assertEquals("Estás fuera de la ruta", off.text)
        assertTrue(off.buzz)
        // The 1 Hz feed keeps reporting the leave: one voice, not a voice every second.
        assertNull(v.plan(g(40.0090, -2.9700)))
        assertNull(v.plan(g(40.0091, -2.9700)))
    }

    @Test fun coming_back_to_the_line_repeats_nothing_and_a_new_leave_is_said() {
        val v = OsmVoiceState()
        v.plan(g(40.0061, -3.0000))
        v.plan(g(40.00885, -3.0000))
        // The rider leaves the line: the leave is said.
        val off = v.plan(g(40.0090, -2.9700))!!
        assertEquals(OsmVoice.OFF, off.level)
        // Back on the line on the step whose bands are already spoken: silent, no repeat.
        assertNull(v.plan(g(40.0080, -3.0000)))
        // A new leave is a new leave: it is announced, because the rider has to know the road
        // changed, and the memory of the bands is not a memory of the leave.
        val off2 = v.plan(g(40.0090, -2.9700))!!
        assertEquals(OsmVoice.OFF, off2.level)
    }

    @Test fun the_memory_is_per_step_so_two_turns_each_get_their_two_calls() {
        val v = OsmVoiceState()
        assertEquals(0, v.levelOf(0))
        v.plan(g(40.0061, -3.0000))
        assertEquals(OsmVoice.ADVANCE, v.levelOf(0))
        assertEquals(0, v.levelOf(1))
        val r = v.plan(g(40.0090, -2.9975))!!
        assertEquals(OsmVoice.ADVANCE, r.level)
        assertEquals(OsmVoice.ADVANCE, v.levelOf(1))
        assertNull(v.plan(g(40.0090, -2.9975)))
        val rn = v.plan(g(40.0090, -2.9950))!!
        assertEquals(OsmVoice.NEAR, v.levelOf(1))
        assertEquals(OsmVoice.NEAR, rn.level)
    }

    @Test fun a_new_ride_resets_the_memory() {
        val v = OsmVoiceState()
        v.plan(g(40.0061, -3.0000))
        v.plan(g(40.00885, -3.0000))
        v.plan(g(40.0120, -2.9950))
        assertNull(v.plan(g(40.0061, -3.0000)))
        // A new route (a reroute, a new plan): a memory that survives has already "said" the
        // first turn, so the rider never hears it.
        v.reset()
        assertEquals(0, v.levelOf(0))
        val a = v.plan(g(40.0061, -3.0000))!!
        assertEquals(OsmVoice.ADVANCE, a.level)
    }

    @Test fun the_plan_of_a_band_below_the_one_already_said_is_null() {
        // The pure function the state uses, asserted on the boundaries.
        assertNull(OsmVoice.plan(at(401), OsmVoice.NONE))
        assertEquals(OsmVoice.ADVANCE, OsmVoice.plan(at(400), OsmVoice.NONE)!!.second)
        assertNull(OsmVoice.plan(at(391), OsmVoice.ADVANCE))
        assertEquals(OsmVoice.NEAR, OsmVoice.plan(at(116), OsmVoice.ADVANCE)!!.second)
        assertNull(OsmVoice.plan(at(116), OsmVoice.NEAR))
        // The destination is above the near band, so it is spoken after the turn.
        assertEquals(OsmVoice.ARRIVE, OsmVoice.plan(at(0, arrived = true), OsmVoice.NEAR)!!.second)
        assertEquals(OsmVoice.ARRIVE, OsmVoice.plan(at(0, arrived = true), OsmVoice.ADVANCE)!!.second)
    }
}
