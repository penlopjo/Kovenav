package es.penlopjo.kovenav

import es.penlopjo.kovenav.kove.ScreenOffReclaimRules
import es.penlopjo.kovenav.kove.ScreenOffReclaimRules.Outcome
import org.junit.Assert.assertEquals
import org.junit.Test

/** The four input combinations of the SCREEN_OFF door, JVM pure. */
class ScreenOffReclaimRulesTest {
    @Test
    fun `flag on and nothing yielded re-claims`() {
        assertEquals(
            Outcome.RECLAIM,
            ScreenOffReclaimRules.decide(flagEnabled = true, yielded = false),
        )
    }

    @Test
    fun `flag on and yielded skips because another app is playing`() {
        assertEquals(
            Outcome.SKIP_YIELDED,
            ScreenOffReclaimRules.decide(flagEnabled = true, yielded = true),
        )
    }

    @Test
    fun `flag off and nothing yielded skips because the switch is off`() {
        assertEquals(
            Outcome.SKIP_FLAG_OFF,
            ScreenOffReclaimRules.decide(flagEnabled = false, yielded = false),
        )
    }

    /** The precedence the rider asked for: with the switch off and a yield live at once the log
     *  must say the switch is off -- the most basic cause -- not the yield. */
    @Test
    fun `flag off wins over yielded`() {
        assertEquals(
            Outcome.SKIP_FLAG_OFF,
            ScreenOffReclaimRules.decide(flagEnabled = false, yielded = true),
        )
    }
}