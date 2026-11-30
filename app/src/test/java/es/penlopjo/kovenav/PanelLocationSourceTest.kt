package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.PanelLocationSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelLocationSourceTest {
    @Test
    fun sdkGuidanceUsesNavigationPosition() {
        assertTrue(PanelLocationSource.useNavigation(guiding = true, osmRiding = false, navigationFeedAvailable = true))
    }

    @Test
    fun planningRouterAndUnavailableSdkUseGps() {
        assertFalse(PanelLocationSource.useNavigation(guiding = false, osmRiding = false, navigationFeedAvailable = true))
        assertFalse(PanelLocationSource.useNavigation(guiding = true, osmRiding = true, navigationFeedAvailable = true))
        assertFalse(PanelLocationSource.useNavigation(guiding = true, osmRiding = false, navigationFeedAvailable = false))
    }
}
