package es.penlopjo.kovenav.mirror

import android.content.res.Configuration
import android.graphics.Bitmap
import android.view.View
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TftRailLabelsTest {
    @Test
    fun detachedFrameMeasuresPoiLabelsAfterRailResize() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            val context = instrumentation.targetContext.createConfigurationContext(
                Configuration().apply { densityDpi = MirrorService.TFT_DPI },
            )
            val oldRoute = KoveRuntime.route.value
            val oldRoad = KoveState.routeEnvelope.value
            val oldPois = KoveRuntime.roadPois.value
            val oldCats = KoveRuntime.roadPoiCats.value
            val oldNav = KoveState.navRunning.value
            val oldUi = KoveState.tftUiMirror.value
            val oldPos = KoveState.position.value
            try {
                KoveState.navRunning.value = false
                KoveState.tftUiMirror.value = true
                KoveState.position.value = null
                RouteStore.rememberCoord("test-rail-destination", 40.1, -3.0)
                KoveRuntime.route.value = listOf(Prediction("test-rail-destination", "end", ""))
                KoveState.routeEnvelope.value = listOf(LatLng(40.0, -3.0), LatLng(40.1, -3.0))
                KoveRuntime.roadPoiCats.value = setOf("gas")
                KoveRuntime.roadPois.value = listOf(RoadPoi("test-gas", "station", 40.05, -3.0, "gas", "⛽", 5.5))
                val panel = TftPanelOverlay(context)
                val source = TftMapSource(context, 600, 1024)
                try {
                    val frame = TftFrameSource(panel, source, 600, 1024)
                    repeat(3) { frame.compose() }
                    val labels = (0 until panel.lineLabels.childCount)
                        .map { panel.lineLabels.getChildAt(it) as TextView }
                    val poi = labels.first { it.text.contains("⛽") }
                    assertTrue("all labels must be measured and laid out", labels.all { it.width > 0 && it.height > 0 })
                    val bounds = requireNotNull(panel.visibleBounds(poi))
                    val withLabel = frame.compose().copy(Bitmap.Config.ARGB_8888, false)
                    poi.visibility = View.INVISIBLE
                    panel.invalidateTagged("test-label")
                    val withoutLabel = frame.compose()
                    var changed = false
                    for (y in bounds.top.coerceAtLeast(0) until bounds.bottom.coerceAtMost(withLabel.height)) {
                        for (x in bounds.left.coerceAtLeast(0) until bounds.right.coerceAtMost(withLabel.width)) {
                            if (withLabel.getPixel(x, y) != withoutLabel.getPixel(x, y)) changed = true
                        }
                    }
                    assertTrue("the POI label must paint pixels in the frame", changed)
                    poi.visibility = View.VISIBLE
                    val oldText = poi.text.toString()
                    KoveRuntime.roadPois.value = listOf(RoadPoi("test-gas", "station", 40.025, -3.0, "gas", "⛽", 2.7))
                    panel.invalidateTagged("test-poi-update")
                    repeat(2) { frame.compose() }
                    val updated = (0 until panel.lineLabels.childCount)
                        .map { panel.lineLabels.getChildAt(it) as TextView }
                        .first { it.text.contains("⛽") }
                    assertTrue("a same-count POI update must refresh the label", updated.text.toString() != oldText)
                    assertTrue("the updated label must be laid out", updated.width > 0 && updated.height > 0)
                } finally {
                    source.stopFetching()
                }
            } finally {
                KoveRuntime.route.value = oldRoute
                KoveState.routeEnvelope.value = oldRoad
                KoveRuntime.roadPois.value = oldPois
                KoveRuntime.roadPoiCats.value = oldCats
                KoveState.navRunning.value = oldNav
                KoveState.tftUiMirror.value = oldUi
                KoveState.position.value = oldPos
            }
        }
    }
}
