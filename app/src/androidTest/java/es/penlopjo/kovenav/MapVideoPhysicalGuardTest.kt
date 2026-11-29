package es.penlopjo.kovenav

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MapVideoPhysicalGuardTest {
    @Test
    fun onlyExplicitMatchingBikeWithAddressIsAccepted() {
        assertTrue(MapVideoPhysicalProbe.validTarget("CQKY_TEST", "CQKY_TEST", "192.168.10.2"))
        assertFalse(MapVideoPhysicalProbe.validTarget("CQKY_TEST", "CQKY_OTHER", "192.168.10.2"))
        assertFalse(MapVideoPhysicalProbe.validTarget("HOME", "HOME", "192.168.1.2"))
        assertFalse(MapVideoPhysicalProbe.validTarget("CQKY_", "CQKY_", "192.168.10.2"))
        assertFalse(MapVideoPhysicalProbe.validTarget("CQKY_TEST", "CQKY_TEST", "0.0.0.0"))
        assertFalse(MapVideoPhysicalProbe.validTarget("CQKY_TEST", "?", "192.168.10.2"))
    }

    @Test
    fun physicalProbeRefusesWithoutConsent() {
        try {
            MapVideoPhysicalProbe.preflight(InstrumentationRegistry.getInstrumentation().targetContext)
            fail("Physical probe accepted without consent")
        } catch (e: AssertionError) {
            assertTrue(e.message?.contains("explicit authorization") == true)
        }
    }
}
