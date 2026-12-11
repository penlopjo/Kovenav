package es.penlopjo.kovenav.mirror

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import com.google.android.libraries.navigation.R as NavR
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.TftVisibleArea
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Measures the SDK's own cards in TFT coordinates, independently of the phone's bands. */
internal class TftSdkGuidanceWalls(
    private val navigation: View,
    private val panel: TftPanelOverlay,
    private val scope: CoroutineScope?,
) : ViewTreeObserver.OnGlobalLayoutListener {
    private var insetJob: Job? = null
    private var navJob: Job? = null
    private var lastProbe = ""

    fun start() {
        navigation.viewTreeObserver.addOnGlobalLayoutListener(this)
        applyInsets()
        insetJob = scope?.launch { KoveState.tftVisibleInsets.collect { applyInsets() } }
        navJob = scope?.launch { KoveState.navRunning.collect { update() } }
    }

    private fun applyInsets() {
        val insets = KoveState.tftVisibleInsets.value
        if (navigation.paddingLeft == TftVisibleArea.SIDE_PX && navigation.paddingTop == insets.top &&
            navigation.paddingRight == TftVisibleArea.SIDE_PX && navigation.paddingBottom == insets.bottom
        ) return
        navigation.setPadding(TftVisibleArea.SIDE_PX, insets.top, TftVisibleArea.SIDE_PX, insets.bottom)
        KoveLog.add("TFT", "ventana SDK: franjas ${insets.top}/${insets.bottom} px · laterales ${TftVisibleArea.SIDE_PX} px")
    }

    override fun onGlobalLayout() = update()

    private fun update() {
        val guiding = KoveState.navRunning.value
        val top = if (guiding) navigation.findViewById<View>(NavR.id.trip_pager_container) else null
        val bottom = if (guiding) {
            navigation.findViewById<View>(NavR.id.nav_sheet_content) ?: findEta(navigation)
        } else null
        fun edge(view: View?, lower: Boolean): Int? {
            if (view == null || !view.isShown || view.height <= 0) return null
            val v = IntArray(2)
            val p = IntArray(2)
            view.getLocationInWindow(v)
            panel.getLocationInWindow(p)
            return (v[1] - p[1] + if (lower) view.height else 0).coerceIn(0, MirrorService.TFT_HEIGHT)
        }
        val topEdge = edge(top, true)
        val bottomEdge = edge(bottom, false)
        val probe = if (guiding) {
            "cabecera ${top?.javaClass?.simpleName} vis=${top?.visibility} altura=${top?.height} " +
                "borde=$topEdge dpi=${top?.resources?.displayMetrics?.densityDpi} · " +
                "llegada ${bottom?.javaClass?.simpleName} vis=${bottom?.visibility} altura=${bottom?.height} " +
                "borde=$bottomEdge dpi=${bottom?.resources?.displayMetrics?.densityDpi}"
        } else "guía cerrada"
        if (probe != lastProbe) {
            lastProbe = probe
            KoveLog.add("TFT", "tarjetas SDK: $probe")
        }
        if (panel.sdkTopBottom == topEdge && panel.sdkBottomTop == bottomEdge) return
        panel.sdkTopBottom = topEdge
        panel.sdkBottomTop = bottomEdge
        panel.requestLayout()
        panel.invalidateTagged("bandas-SDK")
    }

    private fun findEta(view: View): View? {
        if (view.visibility == View.VISIBLE && view.height > 0 &&
            view.contentDescription?.toString()?.contains("min", ignoreCase = true) == true
        ) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) findEta(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    fun close() {
        insetJob?.cancel()
        navJob?.cancel()
        if (navigation.viewTreeObserver.isAlive) navigation.viewTreeObserver.removeOnGlobalLayoutListener(this)
    }
}
