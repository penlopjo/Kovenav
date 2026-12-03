package es.penlopjo.kovenav.mirror

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.compose.ui.graphics.toArgb
import es.penlopjo.kovenav.core.GuidanceArrow
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.kove.KoveProtocol
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.GuidanceArrowInk
import java.text.DateFormat
import java.util.Date

/** Read-only navigation surfaces for both TFT rendering paths. */
internal class TftGuidance(private val panel: TftPanelOverlay) {
    private val skin = panel.skin
    val header = skin.Card(KoveShape.CARD, KoveStroke.NONE, KoveSpace.SM.toInt(), horizontal = true)
    val footer = skin.Card(KoveShape.CARD, KoveStroke.HAIR, KoveSpace.SM.toInt())
    private val arrow = skin.tv("", KoveSp.HEADER, 0, bold = true)
    private val arrowImage = ImageView(panel.context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
    private val distance = skin.tv("", KoveSp.HEADER, 0, bold = true)
    private val turn = skin.tv("", KoveSp.CARD, 0, bold = true, lines = 2)
    private val arrival = skin.tv("", KoveSp.CARD, 0, bold = true)
    private var lastVisible: Boolean? = null
    private var lastRenderSig: String = ""
    private var lastBitmap: android.graphics.Bitmap? = null

    init {
        // The SDK's header: distance big on top, instruction below, no circle behind the icon.
        header.gravity = Gravity.CENTER_VERTICAL
        arrow.gravity = Gravity.CENTER
        val iconPx = skin.dpf(KoveSize.MANEUVER_ICON).toInt()
        header.addView(arrowImage, skin.lin(iconPx, iconPx))
        header.addView(arrow, skin.lin(iconPx, iconPx))
        val textCol = LinearLayout(panel.context).apply {
            orientation = skin.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        textCol.addView(distance.apply { includeFontPadding = false }, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        textCol.addView(turn.apply { includeFontPadding = false }, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        header.addView(textCol, skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = skin.dp(KoveSpace.SM.toInt())
        })
        footer.gravity = Gravity.CENTER
        footer.addView(arrival, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        arrival.gravity = Gravity.CENTER
        header.visibility = View.GONE
        footer.visibility = View.GONE
    }

    fun render() {
        val visible = KoveState.navRunning.value
        val tbt = KoveState.tbt.value
        val pal = skin.pal(KoveState.nightMode.value)
        val icon = if (KoveState.osmRiding.value) {
            KoveState.osmGuidance.value?.icon ?: GuidanceArrow.iconOfText(tbt.guidanceText)
        } else KoveProtocol.koveIcon(tbt.maneuver)
        val hasStep = tbt.maneuver >= 0 || tbt.guidanceText.isNotBlank() || KoveState.osmGuidance.value != null
        val bitmap = tbt.maneuverIcon.takeUnless { KoveState.osmRiding.value }
        val distanceText = if (tbt.distanceToStepMeters >= 0) RoadPois.distLabel(tbt.distanceToStepMeters) else "–"
        val instruction = tbt.guidanceText.ifBlank { tbt.road.ifBlank { "Guía" } }
        val remaining = if (tbt.remainingMeters >= 0) RoadPois.distLabel(tbt.remainingMeters) else "–"
        val duration = if (tbt.remainingSeconds >= 0) "${(tbt.remainingSeconds + 59) / 60} min" else "–"
        val eta = if (tbt.remainingSeconds >= 0) {
            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(System.currentTimeMillis() + tbt.remainingSeconds * 1000L))
        } else "–"
        val arrivalText = "$duration · $remaining · $eta"
        val sig = "$visible|$icon|$hasStep|$distanceText|$instruction|$arrivalText|${KoveState.nightMode.value}"
        if (sig == lastRenderSig && bitmap === lastBitmap) return
        val wasVisible = lastVisible
        lastRenderSig = sig
        lastBitmap = bitmap
        arrowImage.setImageBitmap(bitmap)
        arrowImage.setColorFilter(GuidanceArrowInk.toArgb())
        arrowImage.visibility = if (bitmap != null) View.VISIBLE else View.GONE
        arrow.visibility = if (bitmap == null) View.VISIBLE else View.GONE
        arrow.text = if (hasStep) GuidanceArrow.glyphOf(icon) else "–"
        arrow.setTextColor(GuidanceArrowInk.toArgb())
        distance.text = distanceText
        distance.setTextColor(pal.onWarn)
        turn.text = instruction
        turn.setTextColor(pal.onWarn)
        header.bg.setColor(pal.warn)
        arrival.text = arrivalText
        arrival.setTextColor(pal.ink)
        footer.paint(pal)
        header.visibility = if (visible) View.VISIBLE else View.GONE
        footer.visibility = if (visible) View.VISIBLE else View.GONE
        if (lastVisible != visible) {
            lastVisible = visible
            KoveLog.add("TFT", "cabecera y llegada ${if (visible) "visibles" else "cerradas"}")
        }
        if (wasVisible != visible || !visible) {
            panel.invalidateTagged("guía-TFT")
        } else {
            panel.invalidateMeasuredView("guía-cabecera", header)
            panel.invalidateMeasuredView("guía-llegada", footer)
        }
    }
}
