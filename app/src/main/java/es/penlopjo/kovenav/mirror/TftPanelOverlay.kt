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
import android.view.ViewParent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.MainActivity
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveRuntime
import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.Telemetry
import kotlin.math.min

import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.PanelLayers
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RouteRoad
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.kove.HandlebarKey
import es.penlopjo.kovenav.kove.HandlebarKeyManager
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.ui.PlacesSearch
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.ui.categoryLabel
import es.penlopjo.kovenav.ui.distanceLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.CartWhite
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.KoveSize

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
 * Compose cards have: the same corner radius, the same 1 dp outline, the same **CartoDroid**
 * palette (`CardLight`/`CardNight`, `InkDay`/`InkNight`, `AccentDay`/`AccentNight`,
 * `AccentWashDay`/`AccentWashNight`, `CartYellow`, `CartBrown`), the same chip rows, the yellow
 * limit circle of the radar card, the cyan-outlined progress bar with its marks. A `GradientDrawable`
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
 * It is **read-only for touch**: the TFT has no touch, so the taps, the keyboard and the
 * typing live on the phone (the window is `FLAG_NOT_TOUCHABLE`, see [TftWindow]). This panel
 * draws the **same state** the phone draws, from the same Flows, so what the rider does on the
 * phone shows on the screen of the bike as it happens: the pill, the quick chips, the
 * autocomplete rows, the route card with its routing chips and POI/radar sections, the radar
 * card, the progress bar and the layers panel.
 *
 * It is **not** read-only for the remote. The panel registers its controls as
 * [RemoteUiFocus.OWNER_TFT] (see `RemoteUiScreen("tft")` in `TftRemoteUi.kt`) with the key the
 * phone control of the same word carries, so the ring is drawn on the bike screen as well, and
 * `●` can press a chip here when the phone sleeps. The presses are the state writes of
 * [TftUiOps], and the two presses that need an Activity (`🎤` and `★`) are not drawn on the
 * panel, because there is no door for them with the phone asleep.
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
    internal val skin = PanelSkin(context)

    /** The paint mode draws the tree into a cached layer, and the layer is repainted **only** when the
     *  tree asked to be drawn: a child invalidation (the ring focus, a chip row, a card opening) goes
     *  through `invalidateChild`, and the root's own repaint through `invalidate`. A frame that changes
     *  nothing in the panel then costs a bitmap blit, not a layout plus a draw of the whole tree.
     *  The frame source takes the flag once per frame. */
    @Volatile private var panelDirty = true

    /** **La puerta que invalidó el lienzo entero.** Una invalidación de la root cubre toda la panel, y el
     *  `draw` paga los 600x1024. La línea de costes nombra la última puerta que lo hizo
     *  (`full anillo`), porque una puerta sin línea no se puede medir en campo (norma dura 5). */
    @Volatile private var lastFullTag = ""
    @Volatile private var fullPending = false
    private var lastDoorLogAt = 0L
    /** La puerta que pidió la invalidación entera, y que el `invalidate()` del sistema debe consumir. */
    @Volatile private var pendingDoor: String? = null

    /** **La puerta de un rect.** La misma línea de diagnóstico que la puerta entera, pero el área pagada es
     *  el rect: la sección que ganó o perdió una clave repinta su rect, no los 600x1024. */
    fun invalidateTaggedRect(tag: String, rect: IntArray) {
        lastFullTag = tag
        panelDirty = true
        dirtyMarks.add(MarkedRect(Rect(rect[0], rect[1], rect[2], rect[3]), tag))
        super.invalidate(rect[0], rect[1], rect[2], rect[3])
    }

    fun takeFullTag(): String = lastFullTag

    /** **La puerta consumida.** La frame pregunta una vez por latido: si una puerta pidió la invalidación
     *  entera en este latido, el `draw` paga el lienzo; si no, paga el rect de las secciones que cambió. El
     *  nombre se queda para la línea (`full gate`), y la puerta se consume aquí para que no la pague el
     *  latido siguiente. */
    fun takeFullDoor(): Boolean {
        val door = fullPending
        fullPending = false
        return door
    }

    /** Los rects de las secciones que cambió la firma, en el espacio del lienzo. */
    fun sectionRects(dirty: Set<String>): List<IntArray> =
        dirty.mapNotNull { ring.sectionRect(it) }

    /** **La puerta nombrada.** Una invalidación entera sólo se paga si una puerta la pidió: la `gate` de
     *  `TftRemoteUi`, el foco, el modo, el anillo que gana claves. La marca `raiz` lleva el nombre de la
     *  puerta, y la frame lo escribe (`full gate`). */
    fun invalidateTagged(tag: String) {
        lastFullTag = tag
        pendingDoor = tag
        fullPending = true
        panelDirty = true
        dirtyMarks.add(MarkedRect(Rect(0, 0, width, height), "raiz"))
        // **La puerta se oye.** Una puerta que paga el lienzo entero sin línea no se puede medir en campo
        // (norma dura 5), y el banco la contaba por etiquetas repetidas. Dedupe de 1 s por puerta: el banco
        // lee la rafa, no el ruido de cada frame.
        val now = SystemClock.elapsedRealtime()
        if (now - lastDoorLogAt > 1000L) {
            lastDoorLogAt = now
            KoveLog.add("pintado", "puerta $tag · la capa paga el lienzo entero 600x1024")
        }
        super.invalidate()
    }

    /** **La invalidación entera de la raíz sólo la marcan las puertas.** `ViewRootImpl` invalida la raíz tras
     *  cada trazado (limpia su estado de dibujado), y eso **no** es un cambio de contenido: los 1001 frames
     *  de `tmp/bench/2026-11-27-bank18/` pagaron `clip 600x1024 quien raiz` a 1 Hz sin que el rider viera
     *  nada nuevo. Un `invalidate()` sin puerta no marca rect: la capa se queda como está, y el frame blit
     *  la bitmap sin repintar el árbol. */
    override fun invalidate() {
        val door = pendingDoor
        pendingDoor = null
        panelDirty = true
        if (door != null) dirtyMarks.add(MarkedRect(Rect(0, 0, width, height), "raiz"))
        super.invalidate()
    }

    /** La puerta estándar de Android: `invalidateChild` sube el rect sucio por el árbol y cada padre
     *  recibe la posición del hijo en su espacio (`location`) y el rect en el espacio del hijo (`dirty`).
     *  El rect se pasa al espacio de la overlay (offset de la posición, menos el scroll) y se recorta al
     *  lienzo. Un rect vacío no ensucia la capa. */
    override fun invalidateChildInParent(location: IntArray, dirty: Rect): ViewParent? {
        val r = Rect(dirty)
        r.offset(location[0] - scrollX, location[1] - scrollY)
        r.intersect(0, 0, width, height)
        if (!r.isEmpty) {
            panelDirty = true
            // **Quién trae el rect.** `invalidateChild` es final en ViewGroup, así que el hijo se identifica
            // por el rect subido al lienzo: la sección cuyo contenedor contiene el centro del rect
            // ([PanelRing.sectionAt]), o `hijo` si el centro no cae en ninguna sección.
            dirtyMarks.add(MarkedRect(Rect(r), ring.sectionAt((r.left + r.right) / 2, (r.top + r.bottom) / 2) ?: "hijo"))
        }
        return super.invalidateChildInParent(location, dirty)
    }

    /** **Un rect sucio con el nombre de quien lo trajo.** La etiqueta vive dentro del rect, y la frame toma
     *  los dos juntos: la lista de rects y el nombre del rect más grande. Por separado, el `quien` se
     *  perdía (381 de 440 frames sin nombre, `tmp/bench/2026-11-27-bank15/`). */
    private class MarkedRect(val r: Rect, val tag: String)
    private val dirtyMarks = ArrayList<MarkedRect>()

    /** Take the dirty rects of the last frames, as `[l, t, r, b]` of the panel canvas, and the tag of the
     *  biggest rect. Taken by the frame source in one shot, and consumed here (the next frame abre ventana
     *  nueva). */
    fun takeDirty(): Pair<List<IntArray>, String> {
        var best = -1L
        var tag = ""
        val rects = ArrayList<IntArray>(dirtyMarks.size)
        for (m in dirtyMarks) {
            rects.add(intArrayOf(m.r.left, m.r.top, m.r.right, m.r.bottom))
            val a = (m.r.right - m.r.left).toLong() * (m.r.bottom - m.r.top).toLong()
            if (a > best) { best = a; tag = m.tag }
        }
        dirtyMarks.clear()
        return rects to tag
    }

    /** Take the flag: true when the cached layer must be painted again. Taken by the frame source when
     *  the layer is painted, never by the dirty check (a check that consumes the flag would drop the
     *  repaint on a tick that skipped the frame). */
    fun takePanelDirty(): Boolean {
        val d = panelDirty
        panelDirty = false
        return d
    }

    /** Peek the flag: the dirty check asks, and the frame source takes. */
    fun peekPanelDirty(): Boolean = panelDirty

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
         *
         * 0.5 bought rows and **cost readability**: at 320 dpi a 15 sp letter is 15 px = 1.2 mm and
         * a 44 dp tile is 44 px = 3.5 mm, **half the physical size the same control has on the phone
         * at 440 dpi** (2.4 mm, 7 mm). A rider at arm's length over a moving bike reads letters above
         * 1.5 mm, so the panel became a map with invisible words on it — the exact thing the rider
         * reported ("no veo ningún control"), with the tiles painted and the words under the reading
         * limit. 0.7 is the factor that keeps both jobs:
         *
         * - a card letter is 21 px = 1.67 mm (70 % of the phone's), a tile 61 px = 4.8 mm;
         * - **the 8 tiles of guiding fit the visible strip**: 8·61 + 7·11 px of gaps = 565 px, from
         *   y 152 to 717, above the bike-data strip that starts at 768. At 0.75 the tile is 66 px →
         *   640 px, so `■` lands **under** the strip, off the screen, and the ring refuses it (a tile
         *   the rider cannot see is not a tile).
         */
        const val PANEL_SCALE = 0.7f

        /**
         * Rows per page of each paginated section. They are the truncation the panel already
         * measured on the real screen (`results.take(4)`, `route.take(6)`, `roadPois.take(4)`,
         * `variants.take(4)`, two rows of chips): the page window draws the same rows the rider
         * was reading, and the rows that were dropped are the rows ▲▼ bring in, so no page is
         * taller than the 320 dp strip the Kove HUD leaves free. The radar rows are not
         * paginated: they draw no key, so the ring is never inside that section.
         */
        const val CHIPS_PAGE = 6
        const val RESULTS_PAGE = 4
        const val WAY_PAGE = 6
        const val POIS_PAGE = 4
        const val VARIANTS_PAGE = 4
        const val CATS_PAGE = 6
    }
    // The Kove HUD strips are **window geometry**: the head unit paints the turn arrow and the bike data
    // over the video, and the panel window is the whole display (600 x 1024 px), so the strips enter the
    // layout as px of the window. `skin.dpf(dp)` is px of the same window, so the tiles, the pill and the
    // panels are measured against the edge the rider really sees, in one unit.
    private val topStrip = MirrorService.TFT_HEIGHT / 8     // 128 px, the turn arrow
    private val bottomStrip = MirrorService.TFT_HEIGHT / 4  // 256 px, the bike data
    /** The band the rider can see, in window px: from y 128 (turn arrow) to y 768 (bike data) = 640 px. */
    private val bandTop = topStrip
    private val bandBottom = MirrorService.TFT_HEIGHT - bottomStrip
    /** The height of that band, the slot the pill column, the panels and the tile column share. */
    private val strip = bandBottom - bandTop
    internal val ring = PanelRing(this, skin, bandTop, bottomStrip, { post { renderAll() } })

    /** **El centro del área que el rider ve**, en px del lienzo de la Kove. Las bandas son medidas: `bandTop`
     *  (la flecha de giro, opaca), la banda de datos de abajo (opaca), y el ancho medido de la columna de
     *  tejas. La cámara, la flecha del rider y la bandera de llegada se pintan **aquí**, no en `(w/2, h/2)`:
     *  pintar en el centro del lienzo mete la flecha bajo la banda de datos y saca la bandera del marco
     *  (medido en campo el 2026-11-27, A30). El raíl de la línea de ruta vive **dentro** de la banda, así que
     *  no quita sitio al centro. */
    fun visibleCentre(): IntArray = MapCentre.visibleCentre(
        bandTop, bottomBandPx(), 0, tilesBox.measuredWidth, MirrorService.TFT_WIDTH, MirrorService.TFT_HEIGHT,
    )
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        // The ring rect is the **measured** rect: the chips wrap and the rows are measured on
        // every render, so the registration runs after layout, not at render time.
        ring.syncRing()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        ring.paintRing(canvas)
    }

    /** `MapChip` of the phone: the cyan wash + accent bold when ticked, the chip outline
     *  always, so a chip that is **off** reads as a chip on a white card.
     *
     * [key] is the ring key, the **same word** the phone chip of the same control carries (the
     *  phone tiles ring by glyph, so `Tráfico` carries the key `🚗`), and [action] is the press
     *  `●` runs **on the panel**, the screen the ring fires when the phone sleeps. A chip drawn
     *  with no action is not in the ring: the panel has no touch, so a word that cannot be
     *  pressed with `●` is drawn to be read, not to be rung. */
    internal fun chip(
        label: String,
        selected: Boolean,
        p: PanelSkin.Pal,
        night: Boolean,
        radiusDp: Float = 18f,
        key: String = label,
        action: (() -> Unit)? = null,
    ) = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = Typeface.create(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
        setTextColor(if (selected) p.accent else if (night) p.ink else p.soft)
        setPadding(skin.dp(KoveSpace.PAD.toInt()), skin.dp(KoveSpace.SM.toInt()), skin.dp(KoveSpace.PAD.toInt()), skin.dp(KoveSpace.SM.toInt()))
        background = skin.rounded(radiusDp, if (selected) p.accentSoft else p.fill, KoveStroke.HAIR, p.border)
        if (action != null) ring.ringSpec(key, label, this, action)
    }

    /** The width the tile column takes at the right edge, so the cards of the planning column
     *  do not slide under it (the phone keeps its tile column outside the planning column). */
    internal val tilesW = skin.dpf(KoveSize.TILE).toInt() + skin.dp(KoveSpace.SM.toInt())
    /** One tile + one gap, in px of the window. */
    private val tileBlockPx = skin.dpf(KoveSize.TILE) + skin.dp(KoveSpace.GAP.toInt())
    /** The pill hangs **under the tile column**: the column starts at the band top (the turn arrow edge
     *  already is the inset), so the pill pays one tile + one gap, and the measured column fits the band:
     *  7 tiles at 0.7 are 7·61.6 + 6·20 = 551.2 px, from y 128 to y 679.2, above the strip top at 768
     *  (the `📍` tile is out of the column, so the column is `N ◎ + − 🗺 🛣` + `■` guiding). The pill is
     *  the door of the chips row, and it is painted **only with an empty card** ([SearchRules], see
     *  [renderPill]): with a route loaded, or guiding, the pill is `GONE` and its `P` key is out of the
     *  ring, so the margin the column pays is the margin of a column that has no pill under it. */
    private val pillTopMarginPx = tileBlockPx + skin.dp(KoveSpace.GAP.toInt())
    /** The px the results column really has, from the pill bottom to the **top of the bike-data strip**:
     *  at 0.7 the band leaves ~446 px, so **2 rows** of 140 px. A row that crosses the strip is not on the
     *  bike screen, so the page window must not ask for it. */
    internal val pillRowsAvailPx = bandBottom - bandTop - pillTopMarginPx - skin.dpf(KoveSize.PILL_H).toInt() - skin.dp(KoveSpace.GAP.toInt())
    internal val pillRowsMax = ((pillRowsAvailPx + skin.dp(KoveSpace.GAP.toInt())) / (skin.dpf(100f) + skin.dp(KoveSpace.GAP.toInt()))).toInt().coerceAtLeast(1)

    /** The presses the ring runs on the panel: the state writes of [TftUiOps], in the same
     *  keys the phone writes, so the phone shows the same chip ticked when it wakes. */
    internal val ops = TftUiOps(context)

    internal val planColumn = LinearLayout(context).apply {
        orientation = skin.VERTICAL
        setPadding(skin.dp(KoveSpace.PAD.toInt()), 0, skin.dp(KoveSpace.PAD.toInt()) + tilesW, 0)
    }
    internal val planClip = skin.Clip()
    internal val chipsBox = LinearLayout(context).apply { orientation = skin.VERTICAL }
    internal val resultsBox = LinearLayout(context).apply { orientation = skin.VERTICAL }
    /** One container per paginated section, so the **measured rect of the window** is what
     *  [RemoteUiFocus] sees as the viewport (the rows are added to the container, not to the
     *  card, so the container's rect is the section the ring is in). */
    private fun vBox() = LinearLayout(context).apply { orientation = skin.VERTICAL }
    internal val wayBox = vBox()
    internal val varBox = vBox()

    internal val radarBox = vBox()

    // The pill: `🔍` + the text the rider is typing + `✕` (when there is text) + `🎤`.
    private val pill = skin.Card(KoveShape.PILL, KoveStroke.HAIR, 0.toInt())
    private val pillRow = LinearLayout(context).apply {
        orientation = skin.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(skin.dpf(KoveSpace.MD).toInt(), 0, skin.dpf(KoveSpace.MD).toInt(), 0)
    }
    private val pillLens = skin.tv("🔍", KoveSp.SECTION, 0)
    private val pillText = skin.tv("", KoveSp.CARD, 0)
    private val pillClear = skin.tv("✕", KoveSp.SECTION, 0)
    private val pillMic = skin.tv("🎤", KoveSp.SECTION, 0)

    internal val routeCard = skin.Card(KoveShape.PANEL, KoveStroke.HAIR, KoveSpace.PAD.toInt())
    /** The phone share of the route card: `heightIn(max = cardH)` with `cardH = maxHeight * 0.35`.
     *  On the panel the band is the screen the card has, so the card pays the same share of the band
     *  and cannot grow to cover the guidance cards above it. The number lives in [PanelBand]. */
    private val routeCardMaxPx = PanelBand.routeCardPx(strip).toInt()

    // ----------------------------------------------------- the mode announcement (the burst)
    //
    // `● largo` changes the mode, and the change has words for the rider. On the phone the words are a
    // Toast; in the pocket there is no phone, so the **painted panel paints them**. The field reports:
    // 2026-11-23 *los avisos de cambio de modo del mando no se muestran en la TFT*, 2026-11-24 (the
    // frames already reaching the bike) *no se ven los toast de cambio de modo del mando remoto en la
    // TFT*, and the same day, after the first fix: *what I see on the TFT is a fixed panel, not a toast.
    // I need that announcement to sit over the rest of the elements and last a small time*.
    //
    // The old line was painted on the ring canvas, 4 px under the arrow strip, at `KoveSp.META`
    // (12 sp × 2,0 × 0,7 = **16,8 px = 1,68 mm**), over the tile column: measured on
    // `tmp/field/2026-11-24-toast-tft/pulls/tft_service.png`, the ring-colour letters sit in
    // `y 133..144`, `x 18..450`. The first answer to that report was a **card the band paid** (TITLE +
    // BODY, `KoveShape.CARD` + accent outline, at the band top): the rider read a panel that never left.
    //
    // So the announcement is the **burst** of [ModeBurstRules]: the words come from the core door
    // (`RemoteControlManager.modeCardLines`, the same door the Toast reads, rule 3), they are drawn on the
    // top canvas layer **over** the band, they live a small time, and no card pays a slot for them. The
    // burst registers no ring key (rule 2): the mode is not a control `●` actuates.

    // --------------------------------------------------- the top-left radar card
    // The speed-camera slot: the yellow-outlined card with the limit circle (CartoDroid's
    // attention colour), and the cyan-outlined progress bar under it. The planning column is hidden while
    // guiding, so these two are what the rider reads during the ride.

    internal val radarStack = LinearLayout(context).apply { orientation = skin.VERTICAL }
    internal val radarCard = skin.Card(KoveShape.CARD, KoveStroke.ACCENT, 10, horizontal = true)
    internal val radarCircle = skin.tv("", KoveSp.CARD, CartWhite.toArgb(), bold = true)
    internal val radarTitle = skin.tv("", KoveSp.CARD, 0, bold = true)
    internal val radarLabel = skin.tv("", KoveSp.META, 0, lines = 2)
    internal val radarMode = skin.tv("", KoveSp.META, 0)

    /** La **línea de la izquierda** de la TFT: la misma carta, la misma [RouteLine] y las mismas claves
     *  de color que `ui/PhoneRouteLine.kt` (ver [renderLine]). Cuelga del `radarStack` (top-left), debajo
     *  de la carta de radar, y es **read-only**: no registra clave, la puerta del
     *  aviso de radar sigue siendo `📷` de las capas.
     *
     *  El rail (`railHdp`) es la altura de la carta en dp, y el `lay` se hace en los **px** de la pantalla
     *  de la Kove (`skin.dp`), con la fila `KoveSize.BAR_ROW`. El rail y el tope de filas son la **misma
     *  regla**: `BAR_ROW` por fila × `MAX_PANEL_MARKS` filas (26 dp × 5 = 130 dp → 182 px en la pantalla),
     *  así que ninguna fila que el jinete pidió sale del rail y el `lay` del pintado no recorta. El hueco
     *  que el stack deja (la carta de radar + la barra + la hoja) es **la lectura del campo**, no un
     *  presupuesto: si la fila de la TFT sale del strip, `tools/tft-bank.ps1` lo mide. */
    internal val lineCard = skin.Card(KoveShape.CARD, KoveStroke.ACCENT, KoveSpace.LINE_PAD.toInt())
    internal val lineTitle = skin.tv("", KoveSp.CARD, 0, bold = true)

    /** **La carta de telemetría de la Kove** (A35, la petición del rider del 2026-11-27): `Bat`, `Aut`, `Comb`,
     *  pegada al **borde de abajo a la izquierda**, con la carta de ruta apilada encima. Las filas vienen de
     *  `Telemetry.rows` (`core`), no de aquí (norma dura 3), y la carta es **superficie de solo lectura**: no
     *  registra clave de anillo (norma dura 2; el precedente es la **línea de progreso**). La altura **medida**
     *  de la carta es la que la banda de abajo paga, y la carta de ruta cuelga **encima** de ella. */
    internal val telemetryCard = skin.Card(KoveShape.CARD, KoveStroke.HAIR, KoveSpace.PAD.toInt())
    internal val telemetryTitle = skin.tv("", KoveSp.CAPTION, 0, bold = true)
    /** La altura medida de la carta, en px del lienzo. `applyBandOffsets` la lee después del layout. */
    internal var telemetryHpx = 0

    /** **La banda de abajo medida de la Kove**, en px: la franja que las cartas colgadas del borde de abajo
     *  ocupan (la telemetría, y la carta de ruta apilada encima). `bottomStrip` solo es el fallback de la
     *  primera pasada, antes de medir; una banda pintada con presupuesto saca la **flecha** del área que el
     *  rider ve (norma dura 4, y el centro pintado lo lee: [visibleCentre]). */
    fun bottomBandPx(): Int {
        val tel = if (telemetryCard.visibility == VISIBLE) telemetryHpx + skin.dp(KoveSpace.PAD.toInt()) else 0
        val rc = if (routeCard.visibility == VISIBLE && routeCard.top > 0) MirrorService.TFT_HEIGHT - routeCard.top else 0
        return tel.coerceAtLeast(rc).takeIf { it > 0 } ?: bottomStrip
    }
    internal val lineView = skin.LineView()
    internal val lineLabels = FrameLayout(context)
    /** Fallback del rail cuando la vista todavía no está medida: el tope de filas. Cuando el layout
     *  del panel da altura, la línea usa la altura medida del `lineView`, no este tope. */
    internal val railHdp = KoveSize.BAR_ROW * RouteLine.MAX_PANEL_MARKS
    /** The height of the line card in px: the rail of `railHdp` dp plus the **one** META row the card
     *  reads (the title), with the same rule as the phone card (the phone reserves `BAR_ROW ×
     *  MAX_PANEL_MARKS` for the rail and the card wraps its letters). The card paints **no POI summary
     *  under the rail** (the rider took it out on 2026-11-23), so the card pays one letter row, not two.
     *  The old `weight = 1` stretched the card until it
     *  filled the whole band, so the line card painted **over** the route card at bottom-left: the
     *  rider's report of 2026-11-23 says the panels of the TFT look big and cover each other. The card
     *  pays the phone number, not the band. */
    private val lineCardHpx = PanelBand.lineCardPx(skin.density, skin.scale).toInt()
    internal var lastLineRows = -1
    /** La fila de telemetría pintada la última vez, para dedupicar la línea de log (A35). */
    internal var lastTelemetryRows = -1
    /** Marks the rail dropped (the rows that overlap, see `RouteLine.lay`); the log line says them, so the
     *  field log shows what the bike screen hides. */
    internal var lastLineFallen = -1

    // ----------------------------------------------------- the layers panel (bottom)
    internal val layersCard = skin.Card(KoveShape.PANEL, KoveStroke.HAIR, KoveSpace.GAP.toInt())

    // ------------------------------------------------------- the tile column of the ring
    //
    // The phone's right column (`N`, `◎`, `+`, `−`, `🗺`, `🛣`, `■`) is drawn on the panel too,
    // so the ring can reach the camera and the two panels with the phone asleep in the pocket, and
    // it is drawn in **both** states of `UI en TFT` (see [renderTiles]): when the phone sleeps, the
    // panel owns its own camera (see [CameraMirror]), and the phone adopts this framing when it wakes.
    // The keys are the **glyphs** the phone tiles ring by.
    //
    // The column is the phone's shape, and the band **measures** it: 8 tiles + 7 gaps at the scale in force
    // (`(44+10)·2·0.7 = 590 px`) fit inside the 640 px the strips leave, from y 152 to y 742. At 0.75 the
    // column is 633 px, at 0.8 it is 675 px — over the band, so `■` lands under the bike-data strip, is
    // not on the bike screen, and the ring refuses it (see [PanelRing.visibleInOverlay]).
    internal val tilesBox = LinearLayout(context).apply { orientation = skin.VERTICAL }

    /** `MapBtn` of the phone: the 44 dp square tile with the glyph, repainted on every render
     *  by [renderTiles], registered with the key the phone tile carries. */
    private fun tile(glyph: String, key: String, label: String, action: () -> Unit): TextView =
        TextView(context).apply {
            text = glyph
            setTextSize(TypedValue.COMPLEX_UNIT_SP, KoveSize.TILE * KoveSize.GLYPH * skin.scale)
            gravity = Gravity.CENTER
            ring.ringSpec(key, label, this, action, static = true)
        }

    /** The tiles are a static view tree, so they are **repainted** on every render: the
     *  day/night palette, the cyan of `🗺`/`🛣` when the panel is open, the red of
     *  `■`, which lives only while guiding (the same rule the phone column has). */
    private fun renderTiles(p: PanelSkin.Pal, night: Boolean) {
        ring.beginSection(PanelLayers.TILES)
        // The tile column lives on the panel map in **both** UI states: `N ◎ + −` move the panel's
        // own camera, `🗺 🛣` open the doors of the top slot, and `■` stops the guide. The `UI en TFT`
        // chip is inside the layers panel `🗺` opens, so a column that went out with the mirror off
        // left the switch with no way back (the rider read a bare map).
        //
        // A tile is drawn **only when it opens something that is on the screen**: a drawn tile is a
        // door `▲▼` walks and `●` presses, and a door with nothing behind is the dead button of P2
        // (see `PanelRing.visibleInOverlay`).
        //
        // - `■` is drawn **guiding** only: there is no guide to stop while planning.
        // - No `📍` tile: the chips row has **one** key, the pill `P` of this column (rule 2, one
        //   surface one key), and the pill is the door the rider sees when the search surface is drawn
        //   (empty card, [SearchRules]), so the door is never behind a tile. `▲▼` walks the pill first,
        //   `●` opens the row, `✕` (the last chip) closes it, and with the card loaded the pill is `GONE`
        //   and its key is not in the ring.
        // The stop tile is red in the phone and in the panel: it is a stop square, not an action tile.
        tilesBox.visibility = VISIBLE
        for (i in 0 until tilesBox.childCount) {
            val v = tilesBox.getChildAt(i) as? TextView ?: continue
            val g = v.text.toString()
            val sel = when (g) {
                "🗺" -> KoveState.layersOpen.value
                "🛣" -> KoveState.routesOpen.value
                else -> false
            }
            v.visibility = when (g) {
                "■" -> if (KoveState.navRunning.value) VISIBLE else GONE
                else -> VISIBLE
            }
            v.background = skin.rounded(KoveShape.TILE, p.fill, KoveStroke.HAIR, p.border)
            v.setTextColor(if (g == "■") p.danger else if (sel) p.accent else p.ink)
        }
        // The field reading of the column: the tiles must stay **inside the band the rider can see**, so
        // the log prints the y range the column occupies and the **top of the bike-data strip** in the same
        // unit (window px). A tile painted under the strip is not on the screen (the ring refuses it), and
        // this is the line to read when the rider says "no veo las tejas": the factor in force, the tiles
        // painted, the px left above the strip and the rows of results that fit the band.
        post {
            val h = tilesBox.measuredHeight
            if (h > 0 && lastTilesBar != h) {
                lastTilesBar = h
                val on = (0 until tilesBox.childCount).filter { tilesBox.getChildAt(it).visibility == VISIBLE }
                val vis = on.joinToString(" ") { (tilesBox.getChildAt(it) as TextView).text.toString() }
                val top = tilesBox.top
                val bottom = top + h
                KoveLog.add(
                    "TFT",
                    "columna de tejas: $vis (${on.size} tejas visibles) de y $top a $bottom · teja " +
                        "${skin.dpf(KoveSize.TILE).toInt()} px · escala ${skin.scale} · espejo UI " +
                        "${if (KoveState.tftUiMirror.value) "on" else "off"} · la banda visible acaba en $bandBottom (la tira " +
                        "de datos de la bici empieza ahí) · quedan ${bandBottom - bottom} px por encima · " +
                        "el aviso del modo es un estallido pintado encima de la banda: " + burstEdgesLog() + " · " +
                        "filas de resultados que caben: $pillRowsMax",
                )
            }
        }
    }

    init {
        // Field diagnosis: the card sizes depend on the density of the panel, so the log
        // says what the overlay is measuring its dp with.
        KoveLog.add(
            "TFT",
            "densidad del panel ${skin.density} · escala ${skin.scale} (pill ${KoveSize.PILL_H} dp = ${skin.dpf(KoveSize.PILL_H).toInt()} px, letra de " +
                "tarjeta 15 sp = ${skin.sp(KoveSp.CARD)} px, radar ${KoveSize.GUIDE_CARD_W} dp = ${skin.dpf(KoveSize.GUIDE_CARD_W).toInt()} px, píldora ${KoveSize.PHOTO_WIDE} dp = " +
                "${skin.dpf(KoveSize.PHOTO_WIDE).toInt()} px)",
        )
        pillRow.addView(pillLens, skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        pillRow.addView(pillText, skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val clearLp = skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        clearLp.marginStart = skin.dp(KoveSpace.XS.toInt())
        clearLp.marginEnd = skin.dp(KoveSpace.XS.toInt())
        pillRow.addView(pillClear, clearLp)
        pillRow.addView(pillMic, skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        pill.addView(pillRow, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val circleLp = skin.lin(skin.dpf(KoveSize.CONTROL_CIRCLE).toInt(), skin.dpf(KoveSize.CONTROL_CIRCLE).toInt())
        circleLp.gravity = Gravity.CENTER
        radarCircle.gravity = Gravity.CENTER
        circleLp.marginEnd = skin.dp(KoveSpace.GAP.toInt())
        radarCard.addView(radarCircle, circleLp)
        val radarCol = LinearLayout(context).apply { orientation = skin.VERTICAL }
        radarCol.addView(radarTitle, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        radarCol.addView(radarLabel, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dpf(KoveSpace.XS).toInt() })
        radarCol.addView(radarMode, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dpf(KoveSpace.XS).toInt() })
        radarCard.addView(radarCol, skin.lin(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        radarStack.addView(radarCard, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // la línea: la carta vertical, con el rail (la columna estrecha que pinta [TftPanelSkin.LineView])
        // y las letras a la derecha, colgadas a la y del `lay` de la TFT. La carta pesa 1: ocupa todo el
        // hueco que deja la carta de radar, así que el raíl entra lo más largo que el strip permite.
        radarStack.addView(
            lineCard,
            skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, lineCardHpx).apply {
                topMargin = skin.dp(KoveSpace.SM.toInt())
                bottomMargin = skin.dp(KoveSpace.SM.toInt())
            },
        )
        lineCard.addView(lineTitle, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val lineRow = skin.addRow(lineCard)
        lineRow.layoutParams = (lineRow.layoutParams as LinearLayout.LayoutParams).apply {
            height = 0
            weight = 1f
        }
        lineRow.addView(lineView, skin.lin(skin.dp((KoveSize.MARK_R * 3).toInt()), 0, 1f))
        lineRow.addView(lineLabels, skin.lin(0, 0, 1f))

        planColumn.addView(
            pill,
            skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, skin.dpf(KoveSize.PILL_H).toInt())
                .apply { topMargin = pillTopMarginPx.toInt() },
        )
        planColumn.addView(chipsBox, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        planColumn.addView(resultsBox, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // The weight spacer keeps the search column bottom-anchored in the band; the route card is
        // **not** in this column: it is the only route surface, painted in planning **and** guiding
        // (`renderRouteCard`), while the search column is hidden guiding, so a card inside the
        // column would disappear on the ride. It hangs **bottom-left** of the band, the same anchor
        // the phone card has (see [PhoneMapScreen]), so the rider reads the routes in the same place
        // on the phone and on the bike screen.
        planColumn.addView(View(context), skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        addView(planClip, skin.fl(ViewGroup.LayoutParams.MATCH_PARENT, strip).apply { topMargin = bandTop })
        planClip.addView(planColumn, skin.fl(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        planClip.addView(
            routeCard,
            skin.fl(
                skin.dpf(KoveSize.PANEL_W).toInt() - skin.dpf(KoveSize.PANEL_INSET).toInt(),
                routeCardMaxPx,
                Gravity.BOTTOM or Gravity.START,
            ).apply {
                marginStart = skin.dp(KoveSpace.PAD.toInt())
                bottomMargin = skin.dp(KoveSpace.PAD.toInt())
            },
        )
        // **La carta de telemetría cuelga del borde de abajo a la derecha** (A35, y la corrección del rider del
        // 2026-11-27: **más pequeña**, `KoveSize.TELEMETRY_W`, y **a la derecha**), la misma ancla del teléfono
        // (`Gravity.BOTTOM | END`). La carta de ruta cuelga a la izquierda: su `bottomMargin` pasa a ser la
        // altura **medida** de esta carta (`applyBandOffsets`), así que la banda de abajo la sigue pagando la carta.
        telemetryCard.addView(telemetryTitle, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(
            telemetryCard,
            skin.fl(
                skin.dpf(KoveSize.TELEMETRY_W).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END,
            ).apply {
                marginEnd = skin.dp(KoveSpace.PAD.toInt())
                bottomMargin = skin.dp(KoveSpace.PAD.toInt())
            },
        )
        addView(radarStack, skin.fl(
            skin.dpf(KoveSize.GUIDE_CARD_W).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START,
        ).apply {
            topMargin = bandTop + skin.dp(KoveSpace.PAD.toInt())
            // la columna de la izquierda cuelga **pegada** al borde del panel (`LINE_EDGE`), la misma
            // medida que la carta del teléfono: el raíl es una escala, no una carta flotante
            marginStart = skin.dp(KoveSpace.LINE_EDGE.toInt())
        })
        // The layers panel is 300 dp wide on the phone; on the panel the 12 dp margins eat
        // into that, so the card is measured with the width the strip leaves, and its chip rows
        // wrap inside it. The **bottom** anchor is the physical strip top, not the screen bottom:
        // the bike-data strip is painted over the video, so a card that reaches the screen bottom is
        // a card the rider cannot read.
        // The card cannot eat the whole band: the tile column and the pill pay the **measured** card
        // (see [applyBandOffsets]), and this fixed height is the cap that keeps the card inside the
        // band the rider sees (the phone uses `heightIn`, the window view tree uses the fixed slot).
        addView(
            layersCard,
            skin.fl(
                MirrorService.TFT_WIDTH - skin.dp(KoveSpace.SM.toInt()) * 2,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END,
            ).apply {
                // The phone anchors the layers panel at the **top-end** with 12 dp of margins, so the
                // Kove card has the same anchor. The old bottom-end anchor landed the card on top of
                // the route card (the two cards pay `PANEL_W - PANEL_INSET` of width, and the band is
                // 600 px wide): that is the cover the rider reads.
                //
                // The card is WRAP (the phone budget is `heightIn` + measured `MapTopBand.SLOT_PANEL`),
                // and the tile column and the pill pay its **measured** height through
                // [applyBandOffsets]. With `🗺` open on the panel band (640 px), 7 tiles + the measured
                // card do not fit: the last tile lands under the bike-data strip, the ring refuses it
                // (a tile the rider cannot see is not a tile), and closing `🗺` brings the column back.
                // This is the measured band rule, not a budget.
                topMargin = bandTop
                marginEnd = skin.dp(KoveSpace.SM.toInt())
            },
        )
        // The routes are **not** a second card: `🛣` opens the routes block inside `routeCard` (see
        // `renderRouteCard`), so the panel has one route surface, the same one the phone draws, and
        // the layers card lives at the top band, exactly where the phone puts its sheet.
        // The tile column, at the right edge under the top strip: the phone's column, so the
        // ring reaches the camera and the two panels with the phone asleep in the pocket. The
        // keys are the **glyphs** the phone tiles ring by, so the ring on the phone tile and
        // the ring on the panel tile are one ring.
        listOf(
            tile(RemoteUiKeys.TILE_NORTH, RemoteUiKeys.TILE_NORTH, "Norte (subir la cámara al norte)") { ops.north() },
            tile(RemoteUiKeys.TILE_CENTER, RemoteUiKeys.TILE_CENTER, "Centrar en el rider") { ops.center() },
            tile(RemoteUiKeys.TILE_ZOOM_IN, RemoteUiKeys.TILE_ZOOM_IN, "Zoom más") { ops.zoomIn() },
            tile(RemoteUiKeys.TILE_ZOOM_OUT, RemoteUiKeys.TILE_ZOOM_OUT, "Zoom menos") { ops.zoomOut() },
            tile(RemoteUiKeys.TILE_LAYERS, RemoteUiKeys.TILE_LAYERS, "Panel de capas") { ops.layers() },
            // `🛣` of the phone's column: the routes panel, the second door of the top-right slot.
            // It is drawn in the two modes, because swapping a route mid-ride is the point of the
            // panel (the route card of the panel is hidden while guiding). No `📍` tile: the chips row
            // has one key, the pill (`P`), as the phone column has.
            tile(RemoteUiKeys.TILE_ROUTES, RemoteUiKeys.TILE_ROUTES, "Panel de rutas") { ops.routes() },
            tile(RemoteUiKeys.TILE_STOP, RemoteUiKeys.TILE_STOP, "Parar la guía") { ops.stopNav() },
        ).forEach { t ->
            val lp = skin.lin(skin.dpf(KoveSize.TILE).toInt(), skin.dpf(KoveSize.TILE).toInt())
            // The column: tiles pay a gap **between** them along y, so 8 tiles + 7 gaps must fit the band.
            if (tilesBox.childCount > 0) lp.topMargin = skin.dp(KoveSpace.GAP.toInt())
            tilesBox.addView(t, lp)
        }
        addView(
            tilesBox,
            skin.fl(tilesW, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.TOP).apply {
                // The band top **is** the inset (the turn arrow occupies y 0..128), so the column pays no
                // extra inset: with PAD the 8 tiles at 0.7 ended at y 784.8, under the strip.
                topMargin = bandTop
                marginEnd = skin.dp(KoveSpace.PAD.toInt())
            },
        )
        // The pill is a **door**, not a keyboard: pressing the ringed pill opens the chip row,
        // because a rider with gloves cannot type on the bike screen. Its `✕` clears the query.
        // The two keys are static (the views of the pill live the whole session), and `✕` goes
        // out of the ring when the pill is empty, because its view is GONE. The pill key answers the
        // same gate the phone answers: with the card loaded [renderPill] puts the pill `GONE`, and
        // `PanelRing.visibleInOverlay` refuses a key whose container is not drawn, so `▲▼` cannot stop
        // on a pill the rider is not looking at.
        ring.ringSpec(RemoteUiKeys.PILL, "Buscar lugar", pill, { ops.openChips() }, static = true)
        ring.ringSpec(RemoteUiKeys.PILL_CLEAR, "Borrar búsqueda", pillClear, { ops.clearQuery() }, static = true)
    }
    /**
     * Every flow event repaints the overlay from the **current** values, so no combinator
     * is needed and the panel always shows one consistent snapshot (a route that is
     * half-painted is the kind of thing the rider reads as a bug).
     *
     * **The window is the bike screen, so it is always drawn.** `UI en TFT` off hides the
     * phone's planning cards (the pill, the quick chips, the results, the route card, the radar
     * card, the progress strip) and **only those**: the tile column and the two panels of the top
     * slot are the ring's own doors on the panel map, and the `UI en TFT` chip lives inside `🗺`.
     * Hiding the window whole with the mirror off (the old rule) left a bare map: no tiles, no
     * pill, no panel, and the switch had no door back with the phone in the pocket — the rider
     * read "ningún control" and the ring had nothing to walk.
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
    /** The px the layers card really occupies at the top band when it is open, plus the gap. The tile
     *  column and the pill pay it, so a card that opens does not paint over the tiles: the phone
     *  measures the panel bottom (`MapTopBand.SLOT_PANEL`) and the tiles start below it; the panel
     *  window reads the card's measured height, which is the same rule with the phone asleep.
     *     Measured, never budgeted: 0 when the card is GONE, `layersCard.height` when it is drawn. */
    internal fun layersBlockPx(): Int =
        if (layersCard.visibility == VISIBLE) layersCard.height + skin.dp(KoveSpace.GAP.toInt()) else 0

    /** The band offsets of the open layers card: the tiles go down, the pill goes down. Applied on the
     *  render pass, after the card content is built; the layout pass measures the card, and the next
     *  render pass refines the margin with the measured height. */
    internal fun applyBandOffsets() {
        // The burst of the mode announcement is not here: it pays no slot. The offsets are the measured
        // layers card only, exactly as the phone tiles pay the measured `MapTopBand.SLOT_PANEL`.
        val layersLp = layersCard.layoutParams as FrameLayout.LayoutParams
        if (layersLp.topMargin != bandTop) {
            layersLp.topMargin = bandTop
            layersCard.layoutParams = layersLp
        }
        val radarLp = radarStack.layoutParams as FrameLayout.LayoutParams
        if (radarLp.topMargin != bandTop) {
            radarLp.topMargin = bandTop
            radarStack.layoutParams = radarLp
        }
        val tilesLp = tilesBox.layoutParams as FrameLayout.LayoutParams
        val tilesTop = bandTop + layersBlockPx()
        if (tilesLp.topMargin != tilesTop) {
            tilesLp.topMargin = tilesTop
            tilesBox.layoutParams = tilesLp
        }
        val pillLp = pill.layoutParams as LinearLayout.LayoutParams
        val pillTop = (pillTopMarginPx + layersBlockPx()).toInt()
        if (pillLp.topMargin != pillTop) {
            pillLp.topMargin = pillTop
            pill.layoutParams = pillLp
        }
        // **La carta de telemetría es la banda de abajo, medida** (A35): la carta cuelga del borde, y la carta
        // de ruta queda apilada **encima**, así que su `bottomMargin` es la altura medida de la telemetría más
        // el PAD. La altura se lee después del layout, y el offset converge en la siguiente pasada de geometría
        // (`TELEMETRY` está en `PanelLayers.GEOMETRY`, así que `applyBandOffsets` se paga cuando la carta cambia).
        telemetryHpx = if (telemetryCard.visibility == VISIBLE) telemetryCard.measuredHeight else 0
        val rcLp = routeCard.layoutParams as FrameLayout.LayoutParams
        val rcBottom = telemetryHpx + skin.dp(KoveSpace.PAD.toInt())
        if (rcLp.bottomMargin != rcBottom) {
            rcLp.bottomMargin = rcBottom
            routeCard.layoutParams = rcLp
        }
    }

    fun renderAll() {
        // The overlay window is the bike screen: always drawn. `UI en TFT` off takes the phone's
        // planning cards out of the screen and out of the ring, never the tiles (see the header).
        visibility = VISIBLE
        val uiMirrored = KoveState.tftUiMirror.value
        // **The panel is painted in sections, and the frame pays the sections that changed**
        // ([PanelLayers]). The old pass had one signature for the whole tree and cleared every dynamic
        // key at the start, so a GPS beat (the bar draws the km run) rebuilt every card, every chip row
        // and the tile column, and the bank measured the price: `panel 46 ms` en el peor latido
        // (`tmp/bench/2026-11-27-bank5/`). Each section clears **its own** keys with
        // [PanelRing.beginSection] when it is rebuilt, so a section that is not rebuilt keeps its keys
        // in the ring (hard rule 2: un control, una clave).

        val night = KoveState.nightMode.value
        val p = skin.pal(night)
        val nav = KoveState.navRunning.value
        // The tile column lives at the right edge, so the cards of the planning column and of
        // the layers panel wrap **before** it, not under it.
        val availW =
            if (width > 0) width - skin.dpf(KoveSize.PANEL_INSET).toInt() - skin.dp(KoveSpace.PAD.toInt()) * 2 else resources.displayMetrics.widthPixels - skin.dpf(KoveSize.PANEL_INSET).toInt() - skin.dp(KoveSpace.PAD.toInt()) * 2
        // The layers card is `PANEL_W - PANEL_INSET` wide, and its chip rows must wrap **inside** it.
        // The card pays `GAP` of padding on each side, so the width the chips really have is the
        // card's inner width. Wrapping them at the panel width (the old `availW`) let the last chips
        // of a row hang outside the card border: the rider read the layers panel as desajustado.
        val cardInner =
            skin.dpf(KoveSize.PANEL_W).toInt() - skin.dpf(KoveSize.PANEL_INSET).toInt() - skin.dp(KoveSpace.GAP.toInt()) * 2

        // La barra lee los km que el rider ha corrido sobre la misma carretera que el SDK publicó, y
        // la firma de la barra es la lectura de la barra: el mismo `RouteRoad`/`RouteLine` de la línea
        // del teléfono. La posición cruda no entra en la firma: un temblor de 10 m no es repintado.
        val pos = KoveState.position.value
        val pts = KoveRuntime.route.value.mapNotNull { pt -> RouteStore.coords.value[pt.placeId] }
        val barRoad = RouteRoad.of(pts, KoveState.routeEnvelope.value)
        val barPair = RouteLine.progress(
            barRoad, nav, KoveState.tbt.value.totalMeters, KoveState.tbt.value.remainingMeters,
            pos?.latitude, pos?.longitude,
        )
        val sig = PanelLayers.Sig(
            uiMirrored = uiMirrored,
            night = night,
            nav = nav,
            searchOpen = KoveState.searchSurfaceAllowed(),
            chipQuery = KoveState.searchChipQuery.value,
            searchQuery = KoveState.searchQuery.value,
            searchResults = KoveRuntime.searchResults.value.size,
            routeCardOpen = KoveState.routeCardOpen.value,
            routesOpen = KoveState.routesOpen.value,
            routeStops = KoveRuntime.route.value.size,
            routeType = KoveState.routeType.value.name,
            layersOpen = KoveState.layersOpen.value,
            traffic = KoveState.trafficEnabled.value,
            mapType = KoveState.mapType.value,
            voice = KoveState.voiceGuidance.value,
            poisOpen = KoveState.poisOpen.value,
            roadPois = KoveRuntime.roadPois.value.size,
            roadCats = KoveRuntime.roadPoiCats.value.size,
            radarWatch = KoveState.radarWatchOn.value,
            radarAhead = KoveState.radarAhead.value?.toString(),
            radars = KoveRuntime.radars.value.size,
            census = RadarStore.census.value,
            variants = KoveState.routeVariants.value.size,
            variantsBusy = KoveState.variantsBusy.value,
            pages = ring.pages.toSortedMap().toString(),
            kmNow = barPair.first?.let { Math.round(it * 10) / 10.0 } ?: -1.0,
            totalKm = Math.round(barPair.second * 10) / 10.0,
            owner = CameraMirror.owner.value,
            // **La firma de la carta de telemetría** (A35): la palabra de las banderas y las tres lecturas, en
            // la forma que la carta imprime. Un temblor de batería no repinta: la firma es la lectura pintada.
            telemetryFlags = Telemetry.rows(KoveState.telemetryFlags.value).joinToString(" "),
            battery = Telemetry.pctLabel(KoveState.batteryPct.value) ?: "sin dato",
            range = Telemetry.rangeLabel(KoveState.bikeRangeKm.value) ?: "sin dato",
            fuel = Telemetry.fuelLabel(KoveState.bikeFuelL.value) ?: "sin dato",
        )
        // **La firma es por sección**: la respuesta es el conjunto de secciones que cambiaron, y el
        // pintado paga sólo esas. `panel 46 ms` del banco era la firma única que reconstruía todo.
        val dirty = PanelLayers.dirtySections(lastSig, sig)
        lastSig = sig
        if (dirty.isEmpty()) return
        // The tree changed, so the cached layer of the paint mode must be painted again.
        panelDirty = true
        dirtySections = dirty
        val uiWas = lastUiMirrored
        lastUiMirrored = uiMirrored
        // The planning UI lives **only while planning**: while guiding, Google Maps shows
        // the map and the SDK's own cards, and two turn cards stacked read as a bug.
        // **Two are the exceptions**: the pill is drawn in guiding too (it is the door of the chips
        // row, `●` on the pill, the finger tap on the bar), and the **route card** is painted in
        // both modes — it is the only route surface, anchored bottom-left, so `🛣` has the same
        // home guiding as planning (`renderRouteCard` hides it only when the route is empty).
        // The **search gate** is the state rule of [SearchRules]: the pill, the chips and the results
        // are drawn only with an **empty** card, so with a loaded route (and in guiding, where the
        // card is loaded by definition) the three containers are `GONE` and their keys are out of the
        // ring. The column stays VISIBLE: the route card lives in it and is the surface the rider reads
        // riding. `UI en TFT` off closes the column: la panel pintada no tiene las cartas del teléfono
        // ni sus claves (una contenedor `GONE` no pinta nada, [PanelRing.visibleInOverlay]).
        planColumn.visibility = if (uiMirrored) VISIBLE else GONE
        if (PanelLayers.PILL in dirty) renderPill(p)
        if (PanelLayers.CHIPS in dirty) renderChips(p, night, availW)
        if (PanelLayers.RESULTS in dirty) renderResults(p)
        if (PanelLayers.CARD in dirty) renderRouteCard(p, night, availW)
        if (PanelLayers.RADAR in dirty) renderRadar(p, uiMirrored)
        if (PanelLayers.LAYERS in dirty) renderLayers(p, night, cardInner)
        if (PanelLayers.TILES in dirty) renderTiles(p, night)
        if (PanelLayers.BAR in dirty) renderLine(p, uiMirrored)
        if (PanelLayers.TELEMETRY in dirty) renderTelemetry(p, uiMirrored)
        // The stack of the top-left is shared by the radar card and the line card: the stack is the
        // gate, so it is recomputed when **either** of the two sections was painted.
        if (PanelLayers.RADAR in dirty || PanelLayers.BAR in dirty) {
            radarStack.visibility =
                if (uiMirrored && (radarCard.visibility == VISIBLE || lineCard.visibility == VISIBLE))
                    VISIBLE
                else GONE
        }
        // The layers card is at the top band, so the tile column and the pill pay its measured
        // height: the offsets are the band rule, not a budget, and the `measure` + `layout` pass
        // se paga sólo cuando una sección que puede empujar la banda cambió ([PanelLayers.needsLayout]).
        if (PanelLayers.needsLayout(dirty)) applyBandOffsets()
        // The ring rects are the rects measured on **this** pass, so the keys are registered after
        // layout, not while the views are being built.
        ring.postSync()
        if (uiWas != uiMirrored) {
            // Field diagnosis, one line per press of the switch: what the rider sees is a map
            // with tiles, and the door back is inside `🗺`.
            KoveLog.add(
                "TFT",
                "espejo de UI ${if (uiMirrored) "activado" else "apagado"} · los tiles N ◎ + − 🗺 🛣 siguen en la TFT: 🗺 abre capas y el chip UI en TFT vive dentro, la puerta de los chips de paradas es la pill P",
            )
        }
    }
    /** What the lists are drawn from: la firma de la sección, no del árbol entero. */
    private var lastSig: PanelLayers.Sig? = null
    /** The sections painted on the last pass, for the frame cost line (`panel 6 ms (cartas·pill)`). */
    private var dirtySections = emptySet<String>()

    /** Take the sections painted on the last pass. The frame source prints them in the cost line, so
     *  the field reads **what got paid**, not a millisecond number with no door behind it. */
    fun takeDirtySections(): Set<String> {
        val d = dirtySections
        dirtySections = emptySet()
        return d
    }
    /** The last mirror state painted, so the switch is logged once per press. */
    private var lastUiMirrored = true
    /** Last measured height of the tile column: the y range the tiles occupy is logged when it
     *  changes (the scale, the 7/8 tiles of planning/guiding, the `■` that goes out), so "no veo
     *  las tejas" is read in the log as a column that left the visible strip. The overlay renders
     *  and lays out on the main thread, so a plain var is the state. */
    private var lastTilesBar = -1

    // ------------------------------------------------------------- the pill
    private fun renderPill(p: PanelSkin.Pal) {
        // The pill is drawn **only with an empty card** ([SearchRules], the rider's rule of 2026-11-23:
        // *con la ruta cargada la búsqueda no debe aparecer*), and `UI en TFT` off takes the pill out of
        // the bike screen with the planning cards. The gate is the shared state, so the phone hides the
        // pill and the panel hides it at the same press, and `pill` GONE puts the `P` key out of the ring
        // (an ancestor is GONE, see [PanelRing.visibleInOverlay]): a key with nothing behind it is the
        // dead button of P2, and the ring must refuse it.
        val drawn = KoveState.tftUiMirror.value && KoveState.searchSurfaceAllowed()
        pill.visibility = if (drawn) VISIBLE else GONE
        if (!drawn) return
        pill.paint(p)
        pillLens.setTextColor(p.ink)
        val q = KoveState.searchQuery.value
        pillText.text = if (q.isEmpty()) "Buscar lugar…" else q
        pillText.setTextColor(if (q.isEmpty()) p.soft else p.ink)
        pillClear.visibility = if (q.isEmpty()) GONE else VISIBLE
        pillClear.setTextColor(p.accent)
        pillMic.setTextColor(p.accent)
    }

    /** The band centre, in px, where the burst of the mode announcement is hung, and the height of its
     *  box: the tiles log prints them, because the burst pays **no slot** and the field has to know the
     *  band was not pushed. */
    internal fun burstEdgesLog(): String {
        val h = PanelBand.burstBoxPx(skin.density, skin.scale)
        val e = PanelBand.burstEdges(h, bandTop, bandBottom)
        return "${h.toInt()} px de caja, de y ${e.first.toInt()} a ${e.second.toInt()}"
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
        // La transparencia de las cartas es una carta nueva: el fill de la píldora, la carta de ruta y
        // el chip se escribe al dibujar el árbol, así que un slider movido en Ajustes tiene que
        // repintar la capa de la TFT (el móvil y la moto leen la misma mesa, y la moto solo cambia
        // cuando algo del árbol cambió). No hay anillo aquí: la forma Ajustes no se espeja.
        scope.launch { KoveState.panelTransparency.collect { renderAll() } }
        scope.launch { KoveState.mapType.collect { renderAll() } }
        scope.launch { KoveState.trafficEnabled.collect { renderAll() } }
        scope.launch { KoveState.layersOpen.collect { renderAll() } }
        scope.launch { KoveState.routesOpen.collect { renderAll() } }
        scope.launch { KoveState.routeCardOpen.collect { renderAll() } }
        scope.launch { KoveState.routeEnvelope.collect { renderAll() } }
        scope.launch { KoveState.osmPlan.collect { renderAll() } }
        scope.launch { KoveState.poisOpen.collect { renderAll() } }
        scope.launch { KoveRuntime.roadPois.collect { renderAll() } }
        scope.launch { KoveRuntime.roadPoiCats.collect { renderAll() } }
        scope.launch { KoveRuntime.radars.collect { renderAll() } }
        scope.launch { KoveState.position.collect { renderAll() } }
        scope.launch { RouteStore.coords.collect { renderAll() } }
        scope.launch { CameraMirror.owner.collect { renderAll() } }
        scope.launch { RadarStore.census.collect { renderAll() } }
        scope.launch { KoveState.routeType.collect { renderAll() } }
        scope.launch { KoveState.voiceGuidance.collect { renderAll() } }
        scope.launch { KoveState.mirrorOn.collect { renderAll() } }
        // The routes of the sweep: the probe answers row by row, and `Calcular` pressed on the
        // panel is answered by the SDK, so the list must be rebuilt on each answer. Without these
        // the panel showed `Calcular` as a dead word. The `Alternativas` switch is not drawn on
        // the panel (it is a form switch of the phone), so there is no collector for it here.
        scope.launch { KoveState.routeVariants.collect { renderAll() } }
        scope.launch { KoveState.variantsBusy.collect { renderAll() } }
        // The ring is painted on this canvas, so it repaints when the ring moves, when the
        // mode changes, and when the screen that is in front changes (the phone asleep, the
        // phone awake).
        scope.launch { RemoteUiFocus.focused.collect { invalidate() } }
        scope.launch { RemoteUiFocus.activeOwner.collect { invalidate() } }
        scope.launch { RemoteControlManager.mode.collect { invalidate() } }
        // The burst of the press is collected, and its expiry is **posted**: the core answers `visible`
        // with the clock it is given, so the panel posts the end of the life and the words go out of the
        // band by themselves (the rider asked for a small time, not a panel that has to be dismissed).
        scope.launch {
            RemoteControlManager.modeBurst.collect { b ->
                if (b != null) {
                    postDelayed(
                        { RemoteControlManager.expireBurst(System.currentTimeMillis()) },
                        b.lifeMs.toLong(),
                    )
                }
                invalidate()
            }
        }
    }
}
