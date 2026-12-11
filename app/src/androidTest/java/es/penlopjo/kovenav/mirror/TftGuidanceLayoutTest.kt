package es.penlopjo.kovenav.mirror

import android.content.Context
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.libraries.navigation.NavigationView
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.core.TftVisibleArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TftGuidanceLayoutTest {
    @Test
    fun paintedTelemetryStaysAboveArrivalWhenGuidanceStartsAndStops() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val oldNav = KoveState.navRunning.value
            val oldInsets = KoveState.tftVisibleInsets.value
            val oldUi = KoveState.tftUiMirror.value
            val oldFlags = KoveState.telemetryFlags.value
            try {
                KoveState.tftVisibleInsets.value = TftVisibleArea.Insets(81, 122)
                KoveState.tftUiMirror.value = true
                KoveState.telemetryFlags.value = setOf(Telemetry.BATTERY, Telemetry.RANGE, Telemetry.FUEL)
                KoveState.navRunning.value = false
                val context = instrumentation.targetContext.createConfigurationContext(
                    Configuration().apply { densityDpi = MirrorService.TFT_DPI },
                )
                val panel = TftPanelOverlay(context)
                fun layout() {
                    panel.guidance.render()
                    panel.renderAll()
                    panel.layoutPaintedPanel(600, 1024)
                }
                layout()
                KoveState.navRunning.value = true
                layout()
                val footer = panel.visibleBounds(panel.guidance.footer)
                val telemetry = panel.visibleBounds(panel.telemetryCard)
                assertNotNull(footer)
                assertNotNull(telemetry)
                assertTrue("telemetry $telemetry overlaps arrival $footer", telemetry!!.bottom < footer!!.top)
                KoveState.navRunning.value = false
                layout()
                assertEquals(1024 - 122, panel.visibleBounds(panel.telemetryCard)!!.bottom)
            } finally {
                KoveState.navRunning.value = oldNav
                KoveState.tftVisibleInsets.value = oldInsets
                KoveState.tftUiMirror.value = oldUi
                KoveState.telemetryFlags.value = oldFlags
            }
        }
    }

    @Test
    fun sdkWindowKeepsVerticalInsetsAndFullMapWidth() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val oldInsets = KoveState.tftVisibleInsets.value
            try {
                KoveState.tftVisibleInsets.value = TftVisibleArea.Insets(130, 160)
                val context = instrumentation.targetContext
                val navigation = FrameLayout(context)
                val panel = TftPanelOverlay(context, paintsGuidance = false)
                val walls = TftSdkGuidanceWalls(navigation, panel, null)
                try {
                    walls.start()
                    assertEquals(0, navigation.paddingLeft)
                    assertEquals(130, navigation.paddingTop)
                    assertEquals(0, navigation.paddingRight)
                    assertEquals(160, navigation.paddingBottom)
                } finally {
                    walls.close()
                }
            } finally {
                KoveState.tftVisibleInsets.value = oldInsets
            }
        }
    }

    @Test
    fun sdkContextKeepsRequestedDensityAfterWindowCreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val base = instrumentation.targetContext
            val display = base.getSystemService(DisplayManager::class.java).getDisplay(android.view.Display.DEFAULT_DISPLAY)
            val window = base.createDisplayContext(display)
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            val panelDensity = window.resources.displayMetrics.densityDpi
            for (dpi in listOf(150, 250)) {
                val context: Context = tftSdkContext(window, dpi)
                val navigation = NavigationView(context)
                assertEquals(dpi, context.resources.displayMetrics.densityDpi)
                assertEquals(dpi, navigation.resources.displayMetrics.densityDpi)
                assertEquals(panelDensity, window.resources.displayMetrics.densityDpi)
            }
        }
    }

    @Test
    fun sdkWindowUsesMeasuredWallsWithoutAttachingPaintedCards() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val oldNav = KoveState.navRunning.value
            val oldInsets = KoveState.tftVisibleInsets.value
            try {
                KoveState.tftVisibleInsets.value = TftVisibleArea.Insets(130, 160)
                KoveState.navRunning.value = true
                val context = instrumentation.targetContext.createConfigurationContext(
                    Configuration().apply { densityDpi = MirrorService.TFT_DPI },
                )
                val panel = TftPanelOverlay(context, paintsGuidance = false)
                panel.guidance.render()
                assertEquals(null, panel.guidance.header.parent)
                assertEquals(null, panel.guidance.footer.parent)
                panel.sdkTopBottom = 240
                panel.sdkBottomTop = 760
                assertEquals(240, panel.bandTop)
                assertEquals(760, panel.bandBottom)
                panel.sdkTopBottom = null
                panel.sdkBottomTop = null
                assertEquals(130, panel.bandTop)
                assertEquals(864, panel.bandBottom)
            } finally {
                KoveState.navRunning.value = oldNav
                KoveState.tftVisibleInsets.value = oldInsets
            }
        }
    }

    @Test
    fun guidanceCardsStayInsideConfiguredVisibleArea() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val oldNav = KoveState.navRunning.value
            val oldInsets = KoveState.tftVisibleInsets.value
            try {
                KoveState.tftVisibleInsets.value = TftVisibleArea.Insets(130, 160)
                KoveState.navRunning.value = true
                val context = instrumentation.targetContext.createConfigurationContext(
                    Configuration().apply { densityDpi = MirrorService.TFT_DPI },
                )
                val panel = TftPanelOverlay(context)
                panel.guidance.render()
                repeat(4) {
                    panel.measure(
                        View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(1024, View.MeasureSpec.EXACTLY),
                    )
                    panel.layout(0, 0, 600, 1024)
                }
                val header = panel.visibleBounds(panel.guidance.header)
                val footer = panel.visibleBounds(panel.guidance.footer)
                assertNotNull(header)
                assertNotNull(footer)
                assertEquals(130, header!!.top)
                assertEquals(1024 - 160, footer!!.bottom)
                assertTrue(header.left >= TftVisibleArea.SIDE_PX && header.right <= 600 - TftVisibleArea.SIDE_PX)
                assertTrue(footer.left >= TftVisibleArea.SIDE_PX && footer.right <= 600 - TftVisibleArea.SIDE_PX)
                assertEquals(footer.top, panel.bandBottom)
                KoveState.navRunning.value = false
                panel.guidance.render()
                assertEquals(View.GONE, panel.guidance.header.visibility)
                assertEquals(View.GONE, panel.guidance.footer.visibility)
            } finally {
                KoveState.navRunning.value = oldNav
                KoveState.tftVisibleInsets.value = oldInsets
            }
        }
    }
}
