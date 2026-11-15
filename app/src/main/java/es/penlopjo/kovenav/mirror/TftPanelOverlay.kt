package es.penlopjo.kovenav.mirror

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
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
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.ProgressMark
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RouteProgress
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.core.RoutingFlags
import es.penlopjo.kovenav.ui.PlacesSearch
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.ui.categoryLabel
import es.penlopjo.kovenav.ui.distanceLabel
import es.penlopjo.kovenav.ui.theme.ChipGrayDark
import es.penlopjo.kovenav.ui.theme.GoogleBlue
import es.penlopjo.kovenav.ui.theme.GoogleBlueSoft
import es.penlopjo.kovenav.ui.theme.GoogleGreen
import es.penlopjo.kovenav.ui.theme.GoogleRed
import es.penlopjo.kovenav.ui.theme.OnSurfaceDark
import es.penlopjo.kovenav.ui.theme.OnSurfaceLight
import es.penlopjo.kovenav.ui.theme.PillDark
import es.penlopjo.kovenav.ui.theme.PillLight
import es.penlopjo.kovenav.ui.theme.SubtleDark
import es.penlopjo.kovenav.ui.theme.SubtleLight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The phone planning UI, drawn on the Kove panel window with **plain Android views**.
 *
 * Why plain views: the panel window is a `TYPE_APPLICATION_OVERLAY` on a virtual display,
 * not an Activity window, so it has no `ViewTreeLifecycleOwner` in its view tree, and a
 * `ComposeView` cannot be composed against it (Compose needs a lifecycle, a saved-state
 * registry and a view-model store on the view tree). A `TextView` needs none of that: it
 * renders into the layer the encoder streams, like any other window content.
 *
 * Plain views are not an excuse to draw flat text blocks. The rider reads the bike screen
 * as *the same app*, so every card here is built with the **same shapes** the phone's
 * Compose cards have: the same corner radius, the same 1 dp outline, the same Google
 * palette (`PillLight`/`PillDark`, `SubtleLight`/`SubtleDark`, `GoogleBlue`,
 * `GoogleBlueSoft`, `GoogleRed`, `GoogleGreen`), the same chip rows, the red limit circle
 * of the radar card, the blue-outlined progress bar with its marks. A `GradientDrawable`
 * with a corner radius and a stroke is the view-tree version of `RoundedCornerShape` +
 * `border`, so the panel shows the dialogs the phone shows, not a text dump.
 *
 * **The density is what makes it match.** The virtual display is created at 320 dpi
 * ([MirrorService.TFT_DPI]), so its density is 2.0 and every dp/sp of the phone layout
 * lands at the same physical size on the panel: 15 sp of card letter, a 52 dp photo
 * square, a 26 dp pill, a 230 dp radar card. The panel is 300 dp wide where the phone is
 * ≈360 dp wide, so the same cards read in the same type size, just a little wider for the
 * bike screen.
 *
 * It is **read-only**: the TFT has no touch, so the taps, the keyboard and the typing live
 * on the phone (the window is `FLAG_NOT_TOUCHABLE`, see [TftWindow]). This panel draws the
 * **same state** the phone draws, from the same Flows, so what the rider does on the phone
 * shows on the screen of the bike as it happens: the pill, the quick chips, the
 * autocomplete rows, the route card with its routing chips and POI/radar sections, the
 * radar card, the progress bar and the layers panel.
 *
 * The Kove HUD paints its own strips over the video (the turn arrow occupies
 * `TFT_HEIGHT / 8` = 128 px at the top, the bike data `TFT_HEIGHT / 4` = 256 px at the
 * bottom, see `TftWindow.configureMap`), so the overlay is padded **inside** the strip the
 * rider can see, the same geometry the panel camera is padded with.
 *
 * **Physical test required**: the paddings, the corner radii and the text sizes are read
 * against the real Kove screen (600x1024 at 320 dpi), not the emulator. Chip rows wrap
 * here (the phone scrolls them in a `LazyRow`), so the number of chips that fit per line
 * is a panel measurement.
 */
class TftPanelOverlay(context: Context) : FrameLayout(context) {

    /**
     * The panel density: the virtual display is created at 320 dpi ([MirrorService.TFT_DPI]),
     * so its density is 2.0. dp/sp at a fixed density land at a fixed **physical** size, and
     * that is not what the rider compares: what is compared is the size of the dialog on the
     * screen it is on, so the sizes are scaled by [PANEL_SCALE] (see the field reading there).
     *
     * The guard is the field case: a window context that reports density 1.0 (the display
     * metrics not applied to the window context) drew every card at half its size. If the
     * density is not the panel's, the dp math uses the dpi the display was created with, and
     * the log line says which one was used, so the rider can tell it on the bike.
     */
    private val density: Float =
        context.resources.displayMetrics.density.takeIf { it >= 1.5f }
            ?: (MirrorService.TFT_DPI / 160f)

    /** Every dp/sp of the overlay goes through this factor. */
    private val scale: Float = PANEL_SCALE

    private fun dp(v: Int) = (v * density * scale).toInt()
    private fun dpf(v: Float) = v * density * scale
    /** `LinearLayout.VERTICAL`/`HORIZONTAL` as locals: the Java statics are not imported, and
     *  the plain-view code reads better with the names the Compose layout uses. */
    private val VERTICAL = LinearLayout.VERTICAL
    private val HORIZONTAL = LinearLayout.HORIZONTAL
    /** A dp length as whole px (the stroke widths need ints). */
    private fun px(v: Float) = (v * density * scale).toInt()
    private fun sp(v: Float) = v * density * scale

    companion object {
        /**
         * The panel size scale, the knob the field calibration turns.
         *
         * The phone is ≈1080 px wide at density 2.75 (440 dpi); the panel canvas is 600 px
         * wide at density 2.0. A 15 sp card letter is 41 px on the phone (3.8 % of its
         * canvas) and 30 px on the panel (5 % of its canvas), and the Kove head unit screen
         * is physically smaller than the phone screen, so on the bike every card, chip and
         * button came out **twice the size** of the same dialog on the phone, and the strip
         * of 640 px the rider can see only held a pill and two rows.
         *
         * One factor multiplies every dp/sp of the overlay (widths, paddings, corner radii,
         * strokes, chips, text), so the panel keeps the phone shapes at the relative size the
         * rider reads as the same app. The Kove HUD strips (turn arrow, bike data) are window
         * geometry, so they are **not** scaled. Calibrate by eye on the real screen: the log
         * prints the factor in force, and the rider says if it is big or small.
         */
        const val PANEL_SCALE = 0.5f
    }

    // ---------------------------------------------------------------- palette
    // The phone palette, read from the Compose theme ([es.penlopjo.kovenav.ui.theme]),
    // so the two screens cannot drift apart: one source of colour, converted for the view
    // tree with `toArgb()`.

    private class Pal(
        val fill: Int,
        val border: Int,
        val ink: Int,
        val soft: Int,
        val blue: Int,
        val blueSoft: Int,
        val red: Int,
        val green: Int,
        val white: Int = 0xFFFFFFFF.toInt(),
    )

    private fun pal(night: Boolean) = Pal(
        fill = if (night) PillDark.toArgb() else PillLight.toArgb(),
        border = if (night) SubtleDark.toArgb() else SubtleLight.toArgb(),
        ink = if (night) OnSurfaceDark.toArgb() else OnSurfaceLight.toArgb(),
        soft = if (night) SubtleDark.toArgb() else SubtleLight.toArgb(),
        blue = GoogleBlue.toArgb(),
        blueSoft = GoogleBlueSoft.toArgb(),
        red = GoogleRed.toArgb(),
        green = GoogleGreen.toArgb(),
    )

    // ----------------------------------------------------------- view factories

    private fun tv(text: String, sizeSp: Float, color: Int, bold: Boolean = false, lines: Int = 1) =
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
    private fun rounded(radiusDp: Float, fill: Int, strokeDp: Float, stroke: Int) =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpf(radiusDp)
            setColor(fill)
            if (strokeDp > 0f) setStroke(px(strokeDp), stroke)
        }

    /** A phone card: rounded fill + outline + inner padding, in the phone's dp paddings. */
    private inner class Card(radiusDp: Float, strokeDp: Float, padDp: Int, horizontal: Boolean = false) :
        LinearLayout(context) {
        private val bg = GradientDrawable()
        private val strokeW = strokeDp

        init {
            orientation = if (horizontal) HORIZONTAL else VERTICAL
            setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp))
            bg.shape = GradientDrawable.RECTANGLE
            bg.cornerRadius = dpf(radiusDp)
            background = bg
        }

        /** Repainted on every flow event, so the day/night switch is live. The radar card
         *  and the progress strip pass their own outline colour (Google red / Google blue),
         *  the rest of the cards use the card outline of the palette. */
        fun paint(p: Pal, stroke: Int = p.border) {
            bg.setColor(p.fill)
            if (strokeW > 0f) bg.setStroke(px(strokeW), stroke)
        }
    }

    /** `MapChip` of the phone: `GoogleBlueSoft` + blue bold when ticked, the chip outline
     *  always, so a chip that is **off** reads as a chip on a white card. */
    private fun chip(label: String, selected: Boolean, p: Pal, night: Boolean, radiusDp: Float = 18f) =
        TextView(context).apply {
            text = label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.create(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
            setTextColor(if (selected) p.blue else if (night) p.ink else ChipGrayDark.toArgb())
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = rounded(radiusDp, if (selected) p.blueSoft else p.fill, 1f, p.border)
        }

    /** Chips in rows that wrap: the phone scrolls them in a `LazyRow` with a thumb, the
     *  panel has no touch, so a row that is too long is continued on the line below. The
     *  row cap is the strip: the quick chips of `📍` are 10 labels, and 4 rows of chips
     *  would push the route card out of the visible strip, so the rows that do not fit are
     *  not drawn (the tick is done on the phone). */
    private fun chipFlow(parent: LinearLayout, chips: List<TextView>, availW: Int, maxRows: Int = 2) {
        var row = addRow(parent)
        var rows = 1
        var used = 0
        for (c in chips) {
            val w = (c.paint.measureText(c.text.toString()) + dp(24)).toInt()
            if (used + w > availW) {
                if (rows >= maxRows) return
                row = addRow(parent)
                rows += 1
                used = 0
            }
            val lp = lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (row.childCount > 0) lp.leftMargin = dp(8)
            row.addView(c, lp)
            used += w + dp(8)
        }
    }

    private fun addRow(parent: LinearLayout): LinearLayout {
        val r = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        parent.addView(r, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return r
    }

    private fun lin(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
    private fun fl(w: Int, h: Int, gravity: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, h, gravity)

    /** One row card, with the dp paddings the phone row uses. */
    private fun rowCard(p: Pal, radiusDp: Float, padH: Int, padV: Int, topDp: Int) =
        Card(radiusDp, 0f, 0, horizontal = true).apply {
            paint(p)
            setPadding(dp(padH), dp(padV), dp(padH), dp(padV))
            layoutParams = lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(topDp) }
        }

    // The Kove HUD strips: the mirror content lives between them.
    private val topStrip = MirrorService.TFT_HEIGHT / 8     // 128 px, the turn arrow
    private val bottomStrip = MirrorService.TFT_HEIGHT / 4  // 256 px, the bike data
    /** The band the rider can see: 1024 - 128 - 256 = 640 px (320 dp). */
    private val strip = MirrorService.TFT_HEIGHT - MirrorService.TFT_HEIGHT / 8 - MirrorService.TFT_HEIGHT / 4

    /** A container that **clips** its content to its own bounds. Plain `LinearLayout` does
     *  not clip: a list taller than its slot paints over the Kove HUD strip the bike draws
     *  on top of the video (the turn arrow and the bike data), which the rider reads as the
     *  app eating the dashboard. Clipping at the strip edge is the honest answer: what does
     *  not fit in the 320 dp the rider has is cut, not overlapped. */
    private inner class Clip : FrameLayout(context) {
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

    private val planColumn = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(12), 0, dp(12), 0)
    }
    private val planClip = Clip()
    private val chipsBox = LinearLayout(context).apply { orientation = VERTICAL }
    private val resultsBox = LinearLayout(context).apply { orientation = VERTICAL }

    // The pill: `🔍` + the text the rider is typing + `✕` (when there is text) + `🎤`.
    private val pill = Card(26f, 1f, 0)
    private val pillRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), 0, dp(14), 0)
    }
    private val pillLens = tv("🔍", 16f, 0)
    private val pillText = tv("", 15f, 0)
    private val pillClear = tv("✕", 16f, 0)
    private val pillMic = tv("🎤", 16f, 0)

    private val routeCard = Card(18f, 1f, 12)

    // --------------------------------------------------- the top-left radar card
    // The Google Maps speed-camera slot: the red-outlined card with the limit circle, and
    // the blue-outlined progress bar under it. The planning column is hidden while
    // guiding, so these two are what the rider reads during the ride.

    private val radarStack = LinearLayout(context).apply { orientation = VERTICAL }
    private val radarCard = Card(16f, 1.5f, 10, horizontal = true)
    private val radarCircle = tv("", 15f, 0xFFFFFFFF.toInt(), bold = true)
    private val radarTitle = tv("", 15f, 0, bold = true)
    private val radarLabel = tv("", 11f, 0, lines = 2)
    private val radarMode = tv("", 10f, 0)

    private val barCard = Card(16f, 1.5f, 10)
    private val barTitle = tv("", 15f, 0, bold = true)
    private val barView = BarView()
    private val barCounts = tv("", 11f, 0)

    // ----------------------------------------------------- the layers panel (bottom)
    private val layersCard = Card(18f, 1f, 10)

    init {
        // Field diagnosis: the card sizes depend on the density of the panel, so the log
        // says what the overlay is measuring its dp with.
        KoveLog.add(
            "TFT",
            "densidad del panel $density · escala $scale (pill 26 dp = ${dp(26)} px, letra de " +
                "tarjeta 15 sp = ${sp(15f)} px, radar 230 dp = ${dp(230)} px, píldora 52 dp = " +
                "${dp(52)} px)",
        )
        pillRow.addView(pillLens, lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        pillRow.addView(pillText, lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val clearLp = lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        clearLp.marginStart = dp(4)
        clearLp.marginEnd = dp(4)
        pillRow.addView(pillClear, clearLp)
        pillRow.addView(pillMic, lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        pill.addView(pillRow, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val circleLp = lin(dp(42), dp(42))
        circleLp.gravity = Gravity.CENTER
        radarCircle.gravity = Gravity.CENTER
        circleLp.marginEnd = dp(10)
        radarCard.addView(radarCircle, circleLp)
        val radarCol = LinearLayout(context).apply { orientation = VERTICAL }
        radarCol.addView(radarTitle, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        radarCol.addView(radarLabel, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
        radarCol.addView(radarMode, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
        radarCard.addView(radarCol, lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        radarStack.addView(radarCard, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        barCard.addView(barTitle, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        barCard.addView(barView, lin(ViewGroup.LayoutParams.MATCH_PARENT, dp(26)).apply { topMargin = dp(6) })
        barCard.addView(barCounts, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        radarStack.addView(barCard, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })

        planColumn.addView(pill, lin(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        planColumn.addView(chipsBox, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        planColumn.addView(resultsBox, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // The route card hangs at the bottom of the free space, exactly like the phone's
        // weighted child (`fill = false`): the results keep their room, the card takes what
        // is left, so it never paints over the list the rider is reading.
        planColumn.addView(View(context), lin(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        planColumn.addView(routeCard, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        addView(planClip, fl(ViewGroup.LayoutParams.MATCH_PARENT, strip).apply { topMargin = topStrip })
        planClip.addView(planColumn, fl(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(radarStack, fl(dp(230), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = topStrip + dp(12)
            marginStart = dp(12)
        })
        // The layers panel is 300 dp wide on the phone; on the panel the 12 dp margins eat
        // into that, so the card is measured with the width the strip leaves (552 px), and
        // its chip rows wrap inside it.
        addView(layersCard, fl(dp(300) - dp(24), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            marginEnd = dp(12)
            bottomMargin = bottomStrip + dp(12)
        })
    }

    /** The progress bar the app draws, in the view tree: the same geometry
     *  ([RouteProgress]) the phone's `GuidanceProgressStrip` paints, with the marks at
     *  their km (`●` waypoint, `🏁` destination, `⛽` gas, `📷` radar facing the rider). */
    private inner class BarView : View(context) {
        var marks: List<ProgressMark> = emptyList()
        var totalKm = 0.0
        var kmNow: Double? = null
        var pal: Pal? = null

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val p = pal ?: return
            val w = width.toFloat()
            val mid = height / 2f
            val y0 = mid - dpf(2.5f)
            val y1 = mid + dpf(2.5f)
            val track = Paint().apply { isAntiAlias = true; color = p.soft }
            canvas.drawRoundRect(0f, y0, w, y1, dpf(3f), dpf(3f), track)
            val kmv = kmNow
            if (kmv != null && totalKm > 0.0) {
                val x = w * (kmv / totalKm).toFloat().coerceIn(0f, 1f)
                val fill = Paint().apply { isAntiAlias = true; color = p.blue }
                canvas.drawRoundRect(0f, y0, x, y1, dpf(3f), dpf(3f), fill)
            }
            if (totalKm <= 0.0) return
            val disc = Paint().apply { isAntiAlias = true; color = p.fill }
            val glyph = Paint().apply {
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
                textSize = sp(10f)
            }
            val r = dpf(9f)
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
                glyph.color = if (m.kind == RouteProgress.DEST) p.red else p.ink
                canvas.drawText(g, x, mid - (fm.ascent + fm.descent) / 2f, glyph)
            }
        }
    }

    /**
     * Every flow event repaints the overlay from the **current** values, so no combinator
     * is needed and the panel always shows one consistent snapshot (a route that is
     * half-painted is the kind of thing the rider reads as a bug).
     *
     * The cards are re-built, not patched: the phone's lists are dynamic (results, POI rows,
     * radar rows, chips), so the same shape is drawn from the current list on each event.
     * The lists are capped: the visible strip of the panel is 640 px (320 dp) tall, the
     * phone's scrolling lists have a thumb, this screen has none, so what does not fit is
     * not drawn rather than pushed under the Kove HUD strip.
     *
     * **The rebuild is gated by a signature of the list state.** The 1 Hz position feed
     * repaints the panel every second, and rebuilding ~40 `TextView`s per second on the
     * panel window competes with the H.264 encoder for the same display. The lists
     * (`chipFlow`, the result rows, the route card, the layers chips) are re-built only when
     * their state actually changes; the radar card and the progress bar are updated in place
     * on every event, because those two *are* the 1 Hz state (metres to the camera, km
     * ridden).
     */
    fun renderAll() {
        visibility = if (KoveState.tftUiMirror.value) VISIBLE else GONE
        if (visibility != VISIBLE) {
            lastLists = ""
            return
        }

        val night = KoveState.nightMode.value
        val p = pal(night)
        val nav = KoveState.navRunning.value
        val availW = if (width > 0) width - dp(24) else resources.displayMetrics.widthPixels - dp(24)

        val sig = listOf(
            night, nav, KoveState.poisOpen.value, KoveState.layersOpen.value,
            KoveState.radarWatchOn.value, KoveState.mirrorOn.value, KoveState.voiceGuidance.value,
            KoveState.mapType.value, KoveState.trafficEnabled.value,
            KoveState.motoRouting.value, KoveState.avoidHighways.value, KoveState.avoidTolls.value,
            KoveState.searchQuery.value, KoveState.searchChipQuery.value,
            KoveRuntime.searchResults.value.hashCode(), KoveRuntime.route.value.hashCode(),
            KoveRuntime.roadPois.value.hashCode(), KoveRuntime.roadPoiCats.value.hashCode(),
            KoveRuntime.radars.value.hashCode(), RadarStore.census.value,
            CameraMirror.owner.value, KoveState.radarAhead.value?.hashCode(),
            // The routes the SDK computed for this destination and the SDK's own
            // alternate-lines switch: the list lands row by row as the probe sweep answers,
            // so the panel must be rebuilt on each answer.
            KoveState.routeVariants.value.hashCode(),
            KoveState.variantsBusy.value, KoveState.showAltRoutes.value,
        ).joinToString("|")
        if (sig != lastLists) {
            lastLists = sig
            // The planning UI lives **only while planning**: while guiding, Google Maps shows
            // the map and the SDK's own cards, and two turn cards stacked read as a bug.
            // **The search is the exception**: `📍` opens the pill, the quick chips and the
            // results while guiding (a stop can be added mid-ride), so the column stays
            // visible with the route card closed (`renderRouteCard` hides it guiding).
            planColumn.visibility = if (!nav || KoveState.poisOpen.value) VISIBLE else GONE
            renderPill(p)
            renderChips(p, night, availW)
            renderResults(p)
            renderRouteCard(p, night, availW)
            renderRadar(p)
            renderLayers(p, night, availW)
        }
        renderBar(p)
    }

    /** What the lists are drawn from: only a change here re-builds the card views. */
    private var lastLists = ""

    // ------------------------------------------------------------- the pill
    private fun renderPill(p: Pal) {
        // While guiding, the pill belongs to the guiding search block, so it is drawn only
        // when `📍` has it open; the rest of the time the map and the SDK cards are alone.
        pill.visibility = if (!KoveState.navRunning.value || KoveState.poisOpen.value) VISIBLE else GONE
        pill.paint(p)
        pillLens.setTextColor(p.ink)
        val q = KoveState.searchQuery.value
        pillText.text = if (q.isEmpty()) "Buscar lugar…" else q
        pillText.setTextColor(if (q.isEmpty()) SubtleLight.toArgb() else p.ink)
        pillClear.visibility = if (q.isEmpty()) GONE else VISIBLE
        pillClear.setTextColor(p.blue)
        pillMic.setTextColor(p.blue)
    }

    // ------------------------------------------------- the quick chips row (`📍`)
    private fun renderChips(p: Pal, night: Boolean, availW: Int) {
        chipsBox.visibility = if (KoveState.poisOpen.value) VISIBLE else GONE
        if (chipsBox.visibility != VISIBLE) return
        chipsBox.removeAllViews()
        val active = KoveState.searchChipQuery.value
        val chips = PlacesSearch.QUICK_CHIPS.map { (label, q) -> chip(label, active == q, p, night) }
        // The `✕` of the row is the door that closes the POI UI on the phone; here it is
        // drawn as the last chip of the row, so the panel shows the same row the phone has.
        chipFlow(chipsBox, chips + listOf(chip("✕", false, p, night)), availW, maxRows = 2)
    }

    // ------------------------------------------------------ the autocomplete rows
    private fun renderResults(p: Pal) {
        val q = KoveState.searchQuery.value
        val searching = q.isNotEmpty() || KoveState.searchChipQuery.value.isNotEmpty()
        val results = KoveRuntime.searchResults.value
        resultsBox.visibility =
            if (results.isNotEmpty() && (searching || KoveState.poisOpen.value)) VISIBLE else GONE
        if (resultsBox.visibility != VISIBLE) return
        resultsBox.removeAllViews()
        results.take(4).forEachIndexed { i, r ->
            val row = rowCard(p, 14f, 12, 10, if (i > 0) 6 else 0)
            // The place photo square Google Maps puts at the left of every row. The
            // photo itself is a billable `FetchPhoto` asked for on an explicit press on
            // the phone, so the panel draws the placeholder square it shows before.
            val photo = tv("📍", 20f, p.ink).apply {
                gravity = Gravity.CENTER
                background = rounded(10f, p.blueSoft, 0f, 0)
            }
            val photoLp = lin(dp(52), dp(52))
            photoLp.marginEnd = dp(10)
            row.addView(photo, photoLp)

            val col = LinearLayout(context).apply { orientation = VERTICAL }
            val top = addRow(col)
            top.addView(
                tv(r.primary, 15f, p.ink, bold = true),
                lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            val dist = r.distanceLabel()
            if (dist.isNotEmpty()) {
                top.addView(tv(dist, 12f, p.blue, bold = true), lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            val second = addRow(col)
            second.addView(
                tv(r.secondary, 12f, p.soft),
                lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            val cat = r.categoryLabel()
            if (cat.isNotEmpty()) {
                second.addView(tv(cat, 12f, p.blue), lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            row.addView(col, lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            // The two route actions the phone row carries when a route is active: `＋` drops
            // the place **in the route** at its km, `🏁` makes it the destination. The panel
            // window is **not touchable**, so the glyphs are drawn to be read and the press
            // is made on the phone.
            if (KoveRuntime.route.value.isNotEmpty()) {
                val plus = tv("＋", 15f, p.blue, bold = true)
                val plusLp = lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                plusLp.marginStart = dp(6)
                row.addView(plus, plusLp)
                val flag = tv("🏁", 14f, p.red)
                val flagLp = lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                flagLp.marginStart = dp(6)
                row.addView(flag, flagLp)
            }
            val star = tv("★", 14f, p.blue)
            val starLp = lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            starLp.marginStart = dp(6)
            starLp.marginEnd = dp(6)
            row.addView(star, starLp)
            resultsBox.addView(row)
        }
        if (KoveRuntime.route.value.isNotEmpty()) {
            resultsBox.addView(
                tv("＋ lo pone en el km · 🏁 como destino · se pulsa en el móvil", 10f, p.soft),
                lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) },
            )
        }
    }

    // --------------------------------------------------------- the route card
    private fun renderRouteCard(p: Pal, night: Boolean, availW: Int) {
        val route = KoveRuntime.route.value
        routeCard.visibility = if (route.isNotEmpty() && !KoveState.navRunning.value) VISIBLE else GONE
        if (routeCard.visibility != VISIBLE) return
        routeCard.removeAllViews()
        routeCard.paint(p)

        // The routing chips of a motorbike: the same three the phone card lists.
        val chipBox = LinearLayout(context).apply { orientation = VERTICAL }
        routeCard.addView(chipBox, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        chipFlow(
            chipBox,
            listOf(
                chip("Moto", KoveState.motoRouting.value, p, night),
                chip("Sin autovías", KoveState.avoidHighways.value, p, night),
                chip("Sin peajes", KoveState.avoidTolls.value, p, night),
                // The SDK's own alternate-lines switch, the same chip the phone card has.
                // The tick is the phone's: the panel window is **not touchable**, so the
                // chip is drawn to be read (the rider sees which lines the map is asking
                // for), and the press happens on the phone.
                chip("Alternativas", KoveState.showAltRoutes.value, p, night),
            ),
            availW - dp(24),
        )

        // The header names the destination, so the rider reads where the route ends
        // without counting rows.
        routeCard.addView(
            tv("${route.size} waypoint(s) · destino: ${route.last().primary}", 13f, p.ink, bold = true),
            lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) },
        )

        // `Seguir ruta` + `Vaciar`: the action chip in Google blue, the second one in
        // plain blue letters (the phone's `Text` with no background).
        val actions = addRow(routeCard)
        val go = chip("Seguir ruta", false, p, night, radiusDp = 16f).apply {
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            background = rounded(16f, p.blueSoft, 0f, 0)
            setTextColor(p.blue)
        }
        actions.addView(go, lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val empty = tv("Vaciar", 13f, p.blue).apply { setPadding(dp(8), dp(8), dp(8), dp(8)) }
        val emptyLp = lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        emptyLp.marginStart = dp(10)
        actions.addView(empty, emptyLp)

        // The waypoints in ride order, the last one as the destination (Google red, bold,
        // `🏁`), with the reorder/cancel glyphs the phone row draws.
        route.take(6).forEachIndexed { i, pt ->
            val last = i == route.lastIndex
            val row = addRow(routeCard)
            row.addView(
                tv((if (last) "🏁 " else "· ") + pt.primary, 13f, if (last) p.red else p.ink, bold = last),
                lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (i > 0) row.addView(tv("▲", 13f, p.blue), lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(5); marginEnd = dp(5) })
            if (i < route.lastIndex) row.addView(tv("▼", 13f, p.blue), lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(5); marginEnd = dp(5) })
            row.addView(tv("✕", 14f, p.blue), lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
        }

        // The alternatives of the route, **read-only** on the panel: the window has no
        // touch, so `Calcular` and pressing a row are presses the rider makes on the
        // phone. The `✓` is the route the chips are on, and the caption says where the
        // press lives, so a list on the bike screen is not read as a dead button.
        val variants = KoveState.routeVariants.value
        val activeKey = RoutingFlags(
            KoveState.motoRouting.value,
            KoveState.avoidHighways.value,
            KoveState.avoidTolls.value,
        ).key
        val varHead = addRow(routeCard)
        varHead.addView(
            tv("Rutas alternativas (${variants.size})", 11f, p.soft),
            lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        varHead.addView(
            chip("Alternativas", KoveState.showAltRoutes.value, p, night),
            lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
        varHead.addView(
            tv("Calcular", 12f, p.blue),
            lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(10) },
        )
        if (KoveState.variantsBusy.value) {
            routeCard.addView(
                tv("pidiendo rutas al SDK…", 10f, p.soft),
                lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) },
            )
        }
        variants.take(4).forEach { v ->
            val active = v.flags.key == activeKey
            val row = addRow(routeCard)
            row.addView(
                // A route the SDK refused is named by its status, not as 0 km.
                tv(
                    if (v.ok) "${RouteVariants.kmOf(v.meters)} · ${RouteVariants.minOf(v.seconds)}" else v.status,
                    12f,
                    p.ink,
                    bold = true,
                ),
                lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            row.addView(
                tv(if (active) "✓" else if (v.ok) "usar" else "—", 11f, if (active) p.green else p.blue),
                lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) },
            )
            routeCard.addView(
                tv(RouteVariants.label(v.flags), 10f, p.soft),
                lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        }
        if (variants.isNotEmpty()) {
            routeCard.addView(
                tv("Calcular y elegir se pulsan en el móvil", 10f, p.soft),
                lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) },
            )
        }

        // The POI section is the `📍` list of the card: one button opens it on the phone,
        // and the panel draws it when the phone has it open.
        if (KoveState.poisOpen.value) {
            routeCard.addView(tv("POIs del camino", 11f, p.soft), lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
            val cats = KoveRuntime.roadPoiCats.value
            val catBox = LinearLayout(context).apply { orientation = VERTICAL }
            routeCard.addView(catBox, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            chipFlow(catBox, RoadPois.CATS.map { chip(it.label, cats.contains(it.key), p, night) }, availW - dp(24), maxRows = 2)
            KoveRuntime.roadPois.value.take(4).forEach { poi ->
                val row = addRow(routeCard)
                row.addView(
                    tv(
                        "${poi.icon} ${poi.name} · ${RoadPois.distLabel(poi.distRiderM)} a mí · km ${"%.1f".format(poi.kmAlong)}",
                        12f,
                        p.ink,
                    ),
                    lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                row.addView(tv("＋", 14f, p.blue), lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
            }

            // The radars of the corridor: the OSM census, read-only, with the `mira ✔` /
            // `sentido contrario` note that says why each one is (or is not) announced.
            val radars = KoveRuntime.radars.value
            val radarHead = addRow(routeCard)
            radarHead.addView(
                tv("Radares del camino (${radars.size})", 11f, p.soft),
                lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            radarHead.addView(chip("Avisos", KoveState.radarWatchOn.value, p, night), lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            // The caption that tells the two radar words apart on the phone, drawn on the
            // panel too: `Radar (lista)` in the category chips is the census list, `Avisos`
            // is the 1 Hz watch (tarjeta a 1 km, voz a 500 m, vibración a 200 m).
            routeCard.addView(
                tv("avisos 1 km / 500 m / 200 m · ${if (KoveState.radarWatchOn.value) "ON" else "OFF"}", 10f, p.soft),
                lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) },
            )
            routeCard.addView(tv(RadarStore.census.value, 10f, p.soft), lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
            radars.take(3).forEach { r ->
                val row = addRow(routeCard)
                row.addView(
                    tv("📷 ${r.radar.limitKmh?.toString() ?: "—"} · ${"%.1f".format(r.kmAlong)} km", 12f, p.ink),
                    lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                row.addView(
                    tv(if (r.facing) "mira ✔" else "sentido contrario", 11f, if (r.facing) p.green else p.red),
                    lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
            }
        }

        routeCard.addView(
            tv("Toca un lugar en el mapa para añadirlo · Ver ruta encuadra la ruta", 11f, p.soft),
            lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) },
        )
    }

    // --------------------------------------------------------- the radar card
    private fun renderRadar(p: Pal) {
        val ahead = KoveState.radarAhead.value
        val show = KoveState.radarWatchOn.value && ahead != null
        radarCard.visibility = if (show) VISIBLE else GONE
        if (ahead == null) return
        val meters = if (ahead.meters < 950) "${ahead.meters} m" else "%.1f km".format(ahead.meters / 1000.0)
        radarCard.paint(p, p.red)
        radarCircle.text = ahead.limitKmh?.toString() ?: "📷"
        radarCircle.background = rounded(21f, p.red, 0f, 0)
        radarTitle.text = "Radar · $meters"
        radarTitle.setTextColor(p.ink)
        radarLabel.text = ahead.label
        radarLabel.setTextColor(p.soft)
        radarLabel.visibility = if (ahead.label.isNotBlank()) VISIBLE else GONE
        radarMode.text = if (KoveState.navRunning.value) "aviso activo" else "lista de la ruta"
        radarMode.setTextColor(p.red)
    }

    // ------------------------------------------------------- the progress strip
    private fun renderBar(p: Pal) {
        val route = KoveRuntime.route.value
        val coords = RouteStore.coords.value
        val pts = route.mapNotNull { pt -> coords[pt.placeId] }
        val marks = RouteProgress.marks(route, coords, KoveRuntime.roadPois.value, KoveRuntime.radars.value)
        val total = RouteProgress.totalKm(coords, route)
        val pos = KoveState.position.value
        val km = pos?.let { RouteProgress.kmAt(pts, it.latitude, it.longitude) }
        val show = KoveState.navRunning.value && total > 0.0 && marks.isNotEmpty()
        barCard.visibility = if (show) VISIBLE else GONE
        radarStack.visibility = if (radarCard.visibility == VISIBLE || barCard.visibility == VISIBLE) VISIBLE else GONE
        if (!show) return
        barCard.paint(p, p.blue)
        barTitle.text =
            if (km != null) "${"%.1f".format(km)} km de ${"%.1f".format(total)}"
            else "${"%.1f".format(total)} km de ruta"
        barTitle.setTextColor(p.ink)
        barView.marks = marks
        barView.totalKm = total
        barView.kmNow = km
        barView.pal = p
        barView.invalidate()
        barCounts.text = "${marks.count { it.kind == RouteProgress.WP }} paradas · " +
            "${marks.count { it.kind == RouteProgress.GAS }} ⛽ · " +
            "${marks.count { it.kind == RouteProgress.RADAR }} 📷"
        barCounts.setTextColor(p.soft)
    }

    // ---------------------------------------------------------- the layers panel
    private fun renderLayers(p: Pal, night: Boolean, availW: Int) {
        layersCard.visibility = if (KoveState.layersOpen.value) VISIBLE else GONE
        if (layersCard.visibility != VISIBLE) return
        layersCard.removeAllViews()
        layersCard.paint(p)
        val box = LinearLayout(context).apply { orientation = VERTICAL }
        layersCard.addView(box, lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        chipFlow(
            box,
            listOf(
                chip("Mapa", KoveState.mapType.value == GoogleMap.MAP_TYPE_NORMAL, p, night),
                chip("Relieve", KoveState.mapType.value == GoogleMap.MAP_TYPE_TERRAIN, p, night),
                chip("Foto", KoveState.mapType.value == GoogleMap.MAP_TYPE_SATELLITE, p, night),
                chip("Tráfico", KoveState.trafficEnabled.value, p, night),
                chip("Voz", KoveState.voiceGuidance.value, p, night),
                chip("Noche", night, p, night),
                chip("Radares avisos", KoveState.radarWatchOn.value, p, night),
                chip("Espejo", KoveState.mirrorOn.value, p, night),
                chip("UI en TFT", KoveState.tftUiMirror.value, p, night),
            ),
            availW - dp(20),
            maxRows = 4,
        )
        // Which screen drives the camera, and the state of the radar census: the two lines
        // the phone panel prints under its chips.
        box.addView(tv(CameraMirror.ownerLine(), 10f, p.soft), lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
        box.addView(tv(RadarStore.census.value, 10f, p.soft), lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(4) })
        val update = tv("Actualizar censo", 12f, p.blue).apply {
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = rounded(14f, p.blueSoft, 0f, 0)
        }
        box.addView(update, lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) })
    }

    /** The collectors: each flow event repaints the panel with the current values. They
     *  run in the **mirroring service** scope (the window context has no lifecycle of its
     *  own), so the mirror lives exactly as long as the mirroring session: with them in
     *  the shell activity, the overlay text froze the moment the rider touched the phone
     *  UI and the shell was destroyed. */
    fun wireUi(scope: CoroutineScope?) {
        scope ?: return
        scope.launch { KoveState.tftUiMirror.collect { renderAll() } }
        scope.launch { KoveState.searchQuery.collect { renderAll() } }
        scope.launch { KoveRuntime.searchResults.collect { renderAll() } }
        scope.launch { KoveRuntime.route.collect { renderAll() } }
        scope.launch { KoveState.radarAhead.collect { renderAll() } }
        scope.launch { KoveState.radarWatchOn.collect { renderAll() } }
        scope.launch { KoveState.navRunning.collect { renderAll() } }
        scope.launch { KoveState.nightMode.collect { renderAll() } }
        scope.launch { KoveState.mapType.collect { renderAll() } }
        scope.launch { KoveState.trafficEnabled.collect { renderAll() } }
        scope.launch { KoveState.layersOpen.collect { renderAll() } }
        scope.launch { KoveState.poisOpen.collect { renderAll() } }
        scope.launch { KoveRuntime.roadPois.collect { renderAll() } }
        scope.launch { KoveRuntime.roadPoiCats.collect { renderAll() } }
        scope.launch { KoveRuntime.radars.collect { renderAll() } }
        scope.launch { KoveState.position.collect { renderAll() } }
        scope.launch { RouteStore.coords.collect { renderAll() } }
        scope.launch { CameraMirror.owner.collect { renderAll() } }
        scope.launch { RadarStore.census.collect { renderAll() } }
        scope.launch { KoveState.motoRouting.collect { renderAll() } }
        scope.launch { KoveState.avoidHighways.collect { renderAll() } }
        scope.launch { KoveState.avoidTolls.collect { renderAll() } }
        scope.launch { KoveState.voiceGuidance.collect { renderAll() } }
        scope.launch { KoveState.mirrorOn.collect { renderAll() } }
    }
}
