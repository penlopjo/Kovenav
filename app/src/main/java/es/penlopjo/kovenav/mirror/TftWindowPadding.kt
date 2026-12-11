package es.penlopjo.kovenav.mirror

import android.view.ViewTreeObserver
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapCentre

/** Reconciles the SDK camera padding with the panel's measured guidance bounds. */
internal class TftWindowPadding(
    private val panel: TftPanelOverlay,
    private val map: GoogleMap,
) : ViewTreeObserver.OnGlobalLayoutListener {
    private var last = emptyList<Int>()
    private var following = true

    fun follow(value: Boolean) {
        if (following == value) return
        following = value
        update()
    }

    fun start() {
        panel.viewTreeObserver.addOnGlobalLayoutListener(this)
        update()
    }

    override fun onGlobalLayout() = update()

    fun update() {
        val w = panel.width
        val h = panel.height
        if (w <= 0 || h <= 0) return
        val padding = if (KoveState.navRunning.value && following) {
            val left = panel.leftBandPx()
            val right = panel.tilesBox.measuredWidth
            val x = MapCentre.riderCentre(panel.bandTop, 0, left, right, w, h)[0]
            MapCentre.riderPadding(
                panel.bandTop, h - panel.guidanceBottomPx(), left, right, w, h,
                panel.riderBottomBandPx(x),
            )
        } else {
            intArrayOf(
                0, maxOf(MirrorService.TFT_HEIGHT / 8, KoveState.tftVisibleInsets.value.top),
                0, maxOf(MirrorService.TFT_HEIGHT / 4, KoveState.tftVisibleInsets.value.bottom),
            )
        }
        val next = padding.toList()
        if (last == next) return
        try {
            map.setPadding(padding[0], padding[1], padding[2], padding[3])
            last = next
            val x = MapCentre.visibleCenterX(padding[0], padding[2], w)
            val y = MapCentre.visibleCenterY(padding[1], padding[3], h)
            KoveLog.add("TFT", "mapa: márgenes medidos ${next.joinToString(",")} px · centro $x,$y · llegada y ${panel.guidanceBottomPx()} · guía ${KoveState.navRunning.value} · seguimiento $following")
        } catch (e: Exception) {
            KoveLog.add("TFT", "los márgenes medidos del mapa fallaron: ${e.message}")
        }
    }

    fun close() {
        if (panel.viewTreeObserver.isAlive) panel.viewTreeObserver.removeOnGlobalLayoutListener(this)
    }
}
