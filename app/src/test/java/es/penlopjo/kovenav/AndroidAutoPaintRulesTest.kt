package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.AndroidAutoPaintRules
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidAutoPaintRulesTest {
    @Test
    fun map_remains_active_until_a_decoded_frame_is_available() {
        assertFalse(AndroidAutoPaintRules.useAuto(false, "decoding", true))
        assertFalse(AndroidAutoPaintRules.useAuto(true, null, false))
        assertFalse(AndroidAutoPaintRules.useAuto(true, "dialing", false))
        assertFalse(AndroidAutoPaintRules.useAuto(true, "connected", false))
        assertFalse(AndroidAutoPaintRules.useAuto(true, "decoding", false))
        assertFalse(AndroidAutoPaintRules.useAuto(true, "failed", true))
        assertFalse(AndroidAutoPaintRules.useAuto(true, "lost", true))
        assertTrue(AndroidAutoPaintRules.useAuto(true, "decoding", true))
    }

    @Test
    fun map_is_repainted_after_auto_even_when_unchanged() {
        assertTrue(AndroidAutoPaintRules.paintMap(mapDirty = false, autoWasDisplayed = true))
        assertTrue(AndroidAutoPaintRules.paintMap(mapDirty = true, autoWasDisplayed = false))
        assertFalse(AndroidAutoPaintRules.paintMap(mapDirty = false, autoWasDisplayed = false))
    }
}
