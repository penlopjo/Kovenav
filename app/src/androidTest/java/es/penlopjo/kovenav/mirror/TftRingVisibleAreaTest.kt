package es.penlopjo.kovenav.mirror

import android.content.res.Configuration
import android.view.View
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.TftVisibleArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TftRingVisibleAreaTest {
    @Test
    fun ringClipsToMeasuredBandAndTracksConfiguredInsets() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val oldNav = KoveState.navRunning.value
            val oldInsets = KoveState.tftVisibleInsets.value
            try {
                KoveState.navRunning.value = false
                KoveState.tftVisibleInsets.value = TftVisibleArea.Insets(130, 160)
                val context = InstrumentationRegistry.getInstrumentation().targetContext.createConfigurationContext(
                    Configuration().apply { densityDpi = MirrorService.TFT_DPI },
                )
                val panel = TftPanelOverlay(context)
                val control = View(context)
                panel.addView(control, FrameLayout.LayoutParams(100, 40))
                panel.measure(
                    View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY),
                )
                panel.layout(0, 0, 600, 1024)
                control.layout(40, 810, 140, 850)
                val visible = panel.ring.visibleInOverlay(control)
                assertNotNull(visible)
                assertEquals(810f, visible!!.top, 0f)
                assertEquals(850f, visible.bottom, 0f)

                control.layout(40, 850, 140, 890)
                assertEquals(864f, panel.ring.visibleInOverlay(control)!!.bottom, 0f)
                KoveState.tftVisibleInsets.value = TftVisibleArea.Insets(130, 200)
                assertNull(panel.ring.visibleInOverlay(control))

                control.layout(10, 120, 70, 160)
                val clipped = panel.ring.visibleInOverlay(control)!!
                assertEquals(32f, clipped.left, 0f)
                assertEquals(130f, clipped.top, 0f)
            } finally {
                KoveState.navRunning.value = oldNav
                KoveState.tftVisibleInsets.value = oldInsets
            }
        }
    }
}
