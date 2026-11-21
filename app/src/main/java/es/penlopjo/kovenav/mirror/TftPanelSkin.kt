package es.penlopjo.kovenav.mirror
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.MainActivity
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.ProgressMark
import es.penlopjo.kovenav.core.LinePlaced
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RadarStore
import kotlin.math.min
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RouteProgress
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.core.RoutingFlags
import es.penlopjo.kovenav.kove.HandlebarKey
import es.penlopjo.kovenav.kove.HandlebarKeyManager
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.ui.PlacesSearch
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.ui.categoryLabel
import es.penlopjo.kovenav.ui.distanceLabel
import es.penlopjo.kovenav.ui.theme.KovePalInt
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.kovePalInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import es.penlopjo.kovenav.ui.theme.KoveSize

/**
 * The **skin** of the panel: the density math, the CartoDroid palette and the view factories
 * (`tv`, `rounded`, `Card`, `Clip`, `BarView`, the chip flow, the row card). Split from
 * [TftPanelOverlay] so the overlay file keeps only the render of the lists and the layout.
 *
 * It is the view-tree version of the Compose theme and shapes: one source of colour
 * (`es.penlopjo.kovenav.ui.theme`), converted with `toArgb()`, and the same corner radii,
 * strokes and paddings the phone cards use, scaled by [TftPanelOverlay.PANEL_SCALE].
 */
internal class PanelSkin(val context: Context) {
    /**
     * The panel density: the virtual display is created at 320 dpi ([MirrorService.TFT_DPI]),
     * so its density is 2.0. dp/sp at a fixed density land at a fixed **physical** size, and
     * that is not what the rider compares: what is compared is the size of the dialog on the
     * screen it is on, so the sizes are scaled by [TftPanelOverlay.PANEL_SCALE] (see the field reading there).
     *
     * The guard is the field case: a window context that reports density 1.0 (the display
     * metrics not applied to the window context) drew every card at half its size. If the
     * density is not the panel's, the dp math uses the dpi the display was created with, and
     * the log line says which one was used, so the rider can tell it on the bike.
     */
    internal val density: Float =
        context.resources.displayMetrics.density.takeIf { it >= 1.5f }
            ?: (MirrorService.TFT_DPI / 160f)

    /** Every dp/sp of the overlay goes through this factor. */
    internal val scale: Float = TftPanelOverlay.PANEL_SCALE

    internal fun dp(v: Int) = (v * density * scale).toInt()
    internal fun dpf(v: Float) = v * density * scale
    /** `LinearLayout.VERTICAL`/`HORIZONTAL` as locals: the Java statics are not imported, and
     *  the plain-view code reads better with the names the Compose layout uses. */
    internal val VERTICAL = LinearLayout.VERTICAL
    internal val HORIZONTAL = LinearLayout.HORIZONTAL
    /** A dp length as whole px (the stroke widths need ints). */
    internal fun px(v: Float) = (v * density * scale).toInt()
    internal fun sp(v: Float) = v * density * scale
    /** The hairline and the accent stroke the panel paints, from the shared table. */
    internal val hair = KoveStroke.HAIR
    internal val accent = KoveStroke.ACCENT
    // ---------------------------------------------------------------- palette
    // The palette is the shared table of the app ([KovePalInt]), read with the **app's** night
    // flag, so the panel cannot drift from the phone: one table, converted for the view tree.
    // The hairline is the palette `outline` (CartoDroid's `SEPARATOR` `#AAFFFFFF` on the night card,
    // the brown hairline on the day card), so the card border and the secondary text are two
    // different tokens, as on the phone.

    // The names are the slots of `KovePal` (accent = CartoDroid's cyan, warn = its yellow, ok = its
    // brown), so the panel and the phone read one table with one vocabulary.
    internal class Pal(
        val fill: Int,
        val border: Int,
        val ink: Int,
        val soft: Int,
        val accent: Int,
        val accentSoft: Int,
        val onAccent: Int,
        val warn: Int,
        val onWarn: Int,
        val ok: Int,
        val danger: Int,
        val onDanger: Int,
        val ring: Int,
        val chipInk: Int,
    )

    internal fun pal(night: Boolean): Pal {
        val p = kovePalInt(night)
        return Pal(
            fill = p.fill,
            border = p.outline,
            ink = p.ink,
            soft = p.soft,
            accent = p.accent,
            accentSoft = p.accentSoft,
            onAccent = p.onAccent,
            warn = p.warn,
            onWarn = p.onWarn,
            ok = p.ok,
            danger = p.danger,
            onDanger = p.onDanger,
            ring = p.ring,
            chipInk = p.chipInk,
        )
    }

    // ----------------------------------------------------------- view factories

    internal fun tv(text: String, sizeSp: Float, color: Int, bold: Boolean = false, lines: Int = 1) =
        TextView(context).apply {
            // The sp of the phone, scaled to the panel canvas: `setTextSize` multiplies by the
            // display density (2.0), so the factor has to be in the sp asked for.
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp * scale)
            setTextColor(color)
            typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
            maxLines = lines
            ellipsize = TextUtils.TruncateAt.END
            this.text = text
        }

    /** The view-tree version of `RoundedCornerShape(r)` + `border(w, color)`. */
    internal fun rounded(radiusDp: Float, fill: Int, strokeDp: Float, stroke: Int) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(radiusDp)
            setColor(fill)
            if (strokeDp > 0f) setStroke(px(strokeDp), stroke)
        }

    /** A phone card: rounded fill + outline + inner padding, in the phone's dp paddings. */
    internal inner class Card(radiusDp: Float, strokeDp: Float, padDp: Int, horizontal: Boolean = false) :
        LinearLayout(context) {
        internal val bg = GradientDrawable()
        internal val strokeW = strokeDp

        init {
            orientation = if (horizontal) HORIZONTAL else VERTICAL
            setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp))
            bg.shape = GradientDrawable.RECTANGLE
            bg.cornerRadius = dpf(radiusDp)
            background = bg
        }

        /** Repainted on every flow event, so the day/night switch is live. The radar card
         *  and the progress strip pass their own outline colour (the yellow of the radar /
         *  the cyan of the strip), the rest of the cards use the card outline of the palette. */
        fun paint(p: Pal, stroke: Int = p.border) {
            bg.setColor(p.fill)
            if (strokeW > 0f) bg.setStroke(px(strokeW), stroke)
        }
    }

    /** Chips in rows that wrap: the phone scrolls them in a `LazyRow` with a thumb, the
     *  panel has no touch, so a row that is too long is continued on the line below. The
     *  row cap is the strip: the quick chips of `📍` are 10 labels, and 4 rows of chips
     *  would push the route card out of the visible strip, so the rows that do not fit are
     *  not drawn (the tick is done on the phone). */
    internal fun chipFlow(parent: LinearLayout, chips: List<TextView>, availW: Int, maxRows: Int = 2) {
        var row = addRow(parent)
        var rows = 1
        var used = 0
        for (c in chips) {
            val w = (c.paint.measureText(c.text.toString()) + dpf(KoveSpace.PAD * 2).toInt()).toInt()
            if (used + w > availW) {
                if (rows >= maxRows) return
                row = addRow(parent)
                rows += 1
                used = 0
            }
            val lp = lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (row.childCount > 0) lp.leftMargin = dp(KoveSpace.SM.toInt())
            row.addView(c, lp)
            used += w + dp(KoveSpace.SM.toInt())
        }
    }

    internal fun addRow(parent: LinearLayout): LinearLayout {
        val r = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        parent.addView(r, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return r
    }

    /** A paginated section emptied and re-added to its card: the card is rebuilt on every
     *  render, so the container goes out of the view tree with it. */
    internal fun addBox(parent: LinearLayout, box: LinearLayout) {
        box.removeAllViews()
        parent.addView(box, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    // ------------------------------------------------------- the page window of the lists
    //
    // The panel has **no scroll at all**: no touch, no thumb, and the strip the rider can see is
    // 320 dp tall, so the lists were drawn as a truncation (`results.take(4)`), and the rows
    // outside the truncation were never in the ring: the `✕` that closes the POI UI needed a third
    // row of chips, so it never appeared on the bike screen (see `TODO-mando-ui.md` P1).
    //
    // A page window is the same door as the phone's scroll: the window draws N rows, the rows
    // outside are not drawn (so not in the ring), and ▲▼◀▶ at the edge of the section moves the
    // window one page, which brings them in. The page number is part of the list signature, so
    // pressing the edge rebuilds the card, and the page indicator is painted on the panel canvas
    // (see [paintRing]) while the phone prints its own window line, so the rider knows the list
    // continues on both screens.

    internal fun lin(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    internal fun fl(w: Int, h: Int, gravity: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, h, gravity)

    /** One row card, with the dp paddings the phone row uses. */
    internal fun rowCard(p: Pal, radiusDp: Float, padH: Int, padV: Int, topDp: Int) =
        Card(radiusDp, KoveStroke.NONE, 0, horizontal = true).apply {
            paint(p)
            setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
            layoutParams = lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(topDp) }
        }

    // The Kove HUD strips: the mirror content lives between them.
    /** A container that **clips** its content to its own bounds. Plain `LinearLayout` does
     *  not clip: a list taller than its slot paints over the Kove HUD strip the bike draws
     *  on top of the video (the turn arrow and the bike data), which the rider reads as the
     *  app eating the dashboard. Clipping at the strip edge is the honest answer: what does
     *  not fit in the 320 dp the rider has is cut, not overlapped. */
    internal inner class Clip : FrameLayout(context) {
        override fun dispatchDraw(canvas: Canvas) {
            if (width > 0 && height > 0) {
                val save = canvas.save()
                canvas.clipRect(0, 0, width, height)
                super.dispatchDraw(canvas)
                canvas.restoreToCount(save)
            } else {
                super.dispatchDraw(canvas)
            }
        }
    }

    // ------------------------------------------------------- the planning column
    // The phone layout: pill, quick chips, results, and the route card hanging at the
    // bottom of the free space (the phone uses a weighted child, `fill = false`).

    /** The progress bar the app draws, in the view tree: the same geometry
     *  ([RouteProgress]) the phone's `GuidanceProgressStrip` paints, with the marks at
     *  their km (`●` waypoint, `🏁` destination, `⛽` gas, `📷` radar facing the rider). */
    internal inner class BarView : View(context) {
        var marks: List<ProgressMark> = emptyList()
        var totalKm = 0.0
        var kmNow: Double? = null
        var pal: Pal? = null

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val p = pal ?: return
            val w = width.toFloat()
            val mid = height / 2f
            val y0 = mid - dpf(KoveSize.BAR_H / 2)
            val y1 = mid + dpf(KoveSize.BAR_H / 2)
            val track = Paint().apply { isAntiAlias = true; color = p.soft }
            canvas.drawRoundRect(0f, y0, w, y1, dpf(KoveShape.BAR), dpf(KoveShape.BAR), track)
            val kmv = kmNow
            if (kmv != null && totalKm > 0.0) {
                val x = w * (kmv / totalKm).toFloat().coerceIn(0f, 1f)
                val fill = Paint().apply { isAntiAlias = true; color = p.accent }
                canvas.drawRoundRect(0f, y0, x, y1, dpf(KoveShape.BAR), dpf(KoveShape.BAR), fill)
            }
            if (totalKm <= 0.0) return
            val disc = Paint().apply { isAntiAlias = true; color = p.fill }
            val glyph = Paint().apply {
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
                textSize = sp(KoveSp.META)
            }
            val r = dpf(KoveSize.MARK_R)
            val fm = glyph.fontMetrics
            for (m in marks) {
                val x = w * (m.km / totalKm).toFloat().coerceIn(0f, 1f)
                canvas.drawCircle(x, mid, r, disc)
                val g = when (m.kind) {
                    RouteProgress.DEST -> "🏁"
                    RouteProgress.GAS -> "⛽"
                    RouteProgress.RADAR -> "📷"
                    else -> "●"
                }
                glyph.color = if (m.kind == RouteProgress.DEST) p.warn else p.ink
                canvas.drawText(g, x, mid - (fm.ascent + fm.descent) / 2f, glyph)
            }
        }
    }


    /** A **vertical** rail: the whole route as a line, filled from the top (the start) to the rider,
     *  with the tick of each mark at the y the **lay** computed for this panel. It is the view-tree
     *  version of the canvas of `ui/PhoneRouteLine.kt`: same fill ratio, same discs, same glyphs, the
     *  same `RouteLine.lay` in the px of this screen (`skin.dp`), so the two surfaces push overlapping
     *  marks the same way.
     *
     *  The labels are not drawn here: they are `TextView` in a container next to the rail, hung at
     *  `p.y` px, so the letters are the skin's letters (`skin.tv`) and the ellipsis is the panel's.
     *  The rail is narrow on purpose: the strip the rider has is 512 px, and the cards of radar and
     *  progress hang in the same stack. */
    internal inner class LineView : View(context) {
        var placed: List<LinePlaced> = emptyList()
        var totalKm = 0.0
        var kmNow: Double? = null
        var pal: Pal? = null

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val p = pal ?: return
            val h = height.toFloat()
            val cx = width / 2f
            val bar = dpf(KoveSize.BAR_H)
            val track = Paint().apply { isAntiAlias = true; color = p.soft }
            canvas.drawRoundRect(cx - bar / 2, 0f, cx + bar / 2, h, dpf(KoveShape.BAR), dpf(KoveShape.BAR), track)
            val kmv = kmNow
            if (kmv != null && totalKm > 0.0) {
                val y = h * (kmv / totalKm).toFloat().coerceIn(0f, 1f)
                val fill = Paint().apply { isAntiAlias = true; color = p.accent }
                canvas.drawRoundRect(cx - bar / 2, 0f, cx + bar / 2, y, dpf(KoveShape.BAR), dpf(KoveShape.BAR), fill)
                canvas.drawCircle(cx, y, bar, fill)
            }
            if (totalKm <= 0.0) return
            val disc = Paint().apply { isAntiAlias = true; color = p.fill }
            val glyph = Paint().apply {
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
                textSize = sp(KoveSp.META)
            }
            val r = dpf(KoveSize.MARK_R)
            val fm = glyph.fontMetrics
            for (pl in placed) {
                val y = pl.y.toFloat()
                canvas.drawCircle(cx, y, r, disc)
                // el mismo color semántico que el móvil: radar y destino son atención (amarillo CRTDRD),
                // la parada es la ruta (la tinta), el POI del corredor es acción (cian CRTDRD)
                glyph.color = if (pl.mark.kind == RouteLine.DEST || pl.mark.kind == "radar") p.warn else p.ink
                canvas.drawText(pl.mark.icon, cx, y - (fm.ascent + fm.descent) / 2f, glyph)
            }
        }
    }
}