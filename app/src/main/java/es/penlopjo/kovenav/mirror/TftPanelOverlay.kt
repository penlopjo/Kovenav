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
import androidx.core.view.isVisible
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.MapOverlayLayout
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.core.TftVisibleArea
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
import es.penlopjo.kovenav.kove.expireBurst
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
 * uses the same design tokens as the phone, scaled by [TftPanelScale.PANEL_SCALE] to leave
 * more room on the narrower bike screen.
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
class TftPanelOverlay(context: Context, internal val paintsGuidance: Boolean = true) : FrameLayout(context) {
    internal val skin = PanelSkin(context)

    // **La contabilidad de los rect sucios vive en [TftDirtyMarks]** (regla dura 9 de AGENTS.md: la
    // contabilidad de lo que paga cada frame es una sola responsabilidad, y el banco la lee línea a
    // línea). La overlay es la vista que Android invalida, así que las tres puertas son `super` de la
    // vista y se pasan al helper: la contabilidad marca, la vista llama.
    private fun superInvalidate() { super.invalidate() }
    private fun superInvalidateBox(l: Int, t: Int, r: Int, b: Int) { super.invalidate(l, t, r, b) }
    private fun superChild(loc: IntArray, d: Rect): ViewParent? = super.invalidateChildInParent(loc, d)

    private val dirty = TftDirtyMarks(
        boxW = { width },
        boxH = { height },
        scrollX = { scrollX },
        scrollY = { scrollY },
        sectionAt = { x, y -> ring.sectionAt(x, y) },
        superInvalidate = ::superInvalidate,
        superInvalidateBox = ::superInvalidateBox,
        superChild = ::superChild,
    )

    /** **La puerta de un rect:** la sección que ganó o perdió una clave repinta su rect, no los 600x1024. */
    fun invalidateTaggedRect(tag: String, rect: IntArray) = dirty.invalidateTaggedRect(tag, rect)

    fun takeFullTag(): String = dirty.takeFullTag()

    /** **La puerta consumida:** la frame pregunta una vez por latido, y la puerta se consume aquí para que
     *  no la pague el latido siguiente. */
    fun takeFullDoor(): Boolean = dirty.takeFullDoor()

    /** **La puerta nombrada:** una invalidación entera sólo se paga si una puerta la pidió (la `gate` de
     *  `TftRemoteUi`, el foco, el modo, el anillo que gana claves). */
    fun invalidateTagged(tag: String) = dirty.invalidateTagged(tag)

    internal fun invalidateMeasuredView(tag: String, view: View) {
        val rect = visibleBounds(view)
        if (rect == null) invalidateTagged(tag)
        else dirty.invalidateTaggedRect(tag, intArrayOf(rect.left, rect.top, rect.right, rect.bottom))
    }

    /** Los rects sucios del último latido y la etiqueta del más grande, en una sola toma. */
    fun takeDirty(): Pair<List<IntArray>, String> = dirty.takeDirty()

    /** Take the flag: la capa pintada se repinta sólo si la árbol lo pidió. */
    fun takePanelDirty(): Boolean = dirty.takePanelDirty()

    /** Peek the flag: the dirty check asks, and the frame source takes. */
    fun peekPanelDirty(): Boolean = dirty.peekPanelDirty()

    override fun invalidate() = dirty.invalidate()

    /** La puerta estándar de Android: el rect subido por el árbol se pasa al espacio de la overlay. */
    override fun invalidateChildInParent(location: IntArray, dirtyRect: Rect): ViewParent? =
        dirty.invalidateChildInParent(location, dirtyRect)

    /** Los rects de las secciones que cambió la firma, en el espacio del lienzo. */
    fun sectionRects(dirty: Set<String>): List<IntArray> =
        dirty.mapNotNull { ring.sectionRect(it) }


    // **La banda cuelga del área visible, no del lienzo en bruto** (rider 2026-12-10: foto de
    // campo 18:06 ImagenTFTEncendido.jpg y foto nocturna 19:22 PantallaNoche.jpg): el chrome del
    // firmware (hora, GEAR, RPM) vive **fuera** de la ventana de vídeo y además el firmware recorta
    // los bordes del vídeo (overscan). Ahora la píldora, las cartas y la columna de teselas cuelgan
    // del borde con `EDGE` más el recorte lateral; con la guidance visible, la cabecera y el pie son
    // dueños de su altura **medida** desde los insets del chrome (norma dura 4: se mide, no se
    // presupuesta).
    internal val edgePx: Int get() = skin.dpf(KoveSpace.EDGE).toInt() + TftVisibleArea.SIDE_PX
    internal val guidance = TftGuidance(this)
    internal var sdkTopBottom: Int? = null
    internal var sdkBottomTop: Int? = null
    internal val bandTop: Int get() = maxOf(sdkTopBottom ?: 0, MapOverlayLayout.bandTopPx(
        MirrorService.TFT_HEIGHT, guidance.header.isVisible, guidance.header.measuredHeight,
        edgePx, KoveState.tftVisibleInsets.value.top,
    ))
    internal val bandBottom: Int get() = minOf(sdkBottomTop ?: MirrorService.TFT_HEIGHT, MapOverlayLayout.bandBottomPx(
        MirrorService.TFT_HEIGHT, guidance.footer.isVisible, guidance.footer.measuredHeight,
        edgePx, KoveState.tftVisibleInsets.value.bottom,
    ))
    /** The height of that band, the slot the pill column, the panels and the tile column share. */
    internal val strip: Int get() = (bandBottom - bandTop).coerceAtLeast(0)
    internal val ring = PanelRing(this, skin, { bandTop }, { bandBottom }, { post { renderAll() } })

    internal var followAnchor = true
    /** Route framing keeps the centre; guidance places the rider in the lower third. */
    fun visibleCentre(): IntArray = if (KoveState.navRunning.value && followAnchor) {
        val left = leftBandPx()
        val right = tilesBox.measuredWidth
        val x = MapCentre.riderCentre(bandTop, 0, left, right, MirrorService.TFT_WIDTH, MirrorService.TFT_HEIGHT)[0]
        MapCentre.riderCentre(
            bandTop, riderBottomBandPx(x), left, right, MirrorService.TFT_WIDTH, MirrorService.TFT_HEIGHT,
        )
    } else MapCentre.visibleCentre(
        bandTop, bottomBandPx(), 0, tilesBox.measuredWidth, MirrorService.TFT_WIDTH, MirrorService.TFT_HEIGHT,
    )
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        if (applyMeasuredPanelBounds()) {
            bandLayoutPending = true
            invalidateTagged("bandas-medidas")
            if (isAttachedToWindow) post { flushMeasuredContent(); requestLayout() }
        }
        // The ring rect is the **measured** rect: the chips wrap and the rows are measured on
        // every render, so the registration runs after layout, not at render time.
        ring.syncRing()
        // La huella del panel se mide aquí: el layout es el momento en que las piezas tienen su
        // tamaño real, y la firma decide si la línea sale o espera al latido (TftPanelTrace).
        traceTick(SystemClock.uptimeMillis())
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
        radiusDp: Float = KoveShape.CHIP,
        key: String = label,
        action: (() -> Unit)? = null,
    ) = TextView(context).apply {
        text = label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, KoveSp.BODY * skin.scale)
        typeface = Typeface.create(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
        setTextColor(if (selected) p.accent else p.chipInk)
        setPadding(skin.dp(KoveSpace.PAD.toInt()), skin.dp(KoveSpace.SM.toInt()), skin.dp(KoveSpace.PAD.toInt()), skin.dp(KoveSpace.SM.toInt()))
        background = skin.rounded(radiusDp, if (selected) p.accentSoft else p.fill, KoveStroke.HAIR, if (selected) p.accent else p.border)
        if (action != null) ring.ringSpec(key, label, this, action)
    }

    /** The width the tile column takes at the right edge, so the cards of the planning column
     *  do not slide under it (the phone keeps its tile column outside the planning column). */
    internal val tilesW = skin.dpf(KoveSize.TILE).toInt() + skin.dp(KoveSpace.SM.toInt())
    /** One tile + one gap, in px of the window. */
    private val tileBlockPx = skin.dpf(KoveSize.TILE) + skin.dp(KoveSpace.GAP.toInt())
    /** The pill hangs **under the tile column**: the column starts at the band top (the turn arrow edge
     *  already is the inset), so the pill pays one tile + one gap, and the measured column fits the band:
     *  7 tiles at 0.65 are 7·57.2 + 6·13 = 478.4 px, from y 128 to y 606.4, above the strip top at 768
     *  (the `📍` tile is out of the column, so the column is `N ◎ + − 🗺 🛣` + `■` guiding). The pill is
     *  the door of the chips row, and it is painted **only with an empty card** ([SearchRules], see
     *  [renderPill]): with a route loaded, or guiding, the pill is `GONE` and its `P` key is out of the
     *  ring, so the margin the column pays is the margin of a column that has no pill under it. */
    internal val pillTopMarginPx = tileBlockPx + skin.dp(KoveSpace.GAP.toInt())
    /** The px the results column really has, from the pill bottom to the **top of the bike-data strip**.
     *  A row that crosses the strip is not on the bike screen, so the page window must not ask for it. */
    internal var pillRowsMax = 1
    internal var pendingResultsLayout = false
    internal var pendingLineLayout = false
    internal var pendingTilesLayout = false
    internal var tileRowsMax = 7
    internal var bandLayoutPending = false
    internal var lastMeasuredRailHeight = 0

    /** The presses the ring runs on the panel: the state writes of [TftUiOps], in the same
     *  keys the phone writes, so the phone shows the same chip ticked when it wakes. */
    internal val ops = TftUiOps(context)

    internal val planColumn = LinearLayout(context).apply {
        orientation = skin.VERTICAL
        setPadding(skin.dp(KoveSpace.PAD.toInt()), 0, skin.dp(KoveSpace.PAD.toInt()) + tilesW, 0)
    }
    internal val planClip = skin.Clip()
    internal val searchClip = skin.Clip()
    internal val radarClip = skin.Clip()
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
    internal val pill = skin.Card(KoveShape.PILL, KoveStroke.HAIR, 0.toInt())
    internal val pillRow = LinearLayout(context).apply {
        orientation = skin.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(skin.dpf(KoveSpace.EDGE).toInt(), 0, skin.dpf(KoveSpace.EDGE).toInt(), 0)
    }
    internal val pillLens = skin.tv("🔍", KoveSp.SECTION, 0)
    internal val pillText = skin.tv("", KoveSp.CARD, 0)
    internal val pillClear = skin.tv("✕", KoveSp.SECTION, 0)
    internal val pillMic = skin.tv("🎤", KoveSp.SECTION, 0)

    internal val routeCard = skin.Card(KoveShape.PANEL, KoveStroke.HAIR, KoveSpace.PAD.toInt())
    /** The phone share of the route card: `heightIn(max = cardH)` with `cardH = maxHeight * 0.35`.
     *  On the panel the band is the screen the card has, so the card pays the same share of the band
     *  and cannot grow to cover the guidance cards above it. The number lives in [PanelBand]. */
    internal val routeCardMaxPx = PanelBand.routeCardPx(strip).toInt()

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

    /** **El banner del aviso de autonomía y repostaje** (Todo T1.3, receta C): pinta el texto que
     *  `RangeWarning.bannerText` escribe en `core` — la misma mesa que lee el banner del teléfono
     *  (norma dura 3). Cuelga del `radarStack` (top-left), **encima** de la carta de radar, y es
     *  **superficie de solo lectura**: no registra clave de anillo (norma dura 2; el precedente es la
     *  línea de progreso y la carta de telemetría). */
    internal val rangeCard = skin.Card(KoveShape.CARD, KoveStroke.ACCENT, 10)
    internal val rangeText = skin.tv("", KoveSp.META, 0, lines = 3)

    /** **El aviso del tiempo en ruta** (Todo T1.4, receta C): pinta el texto que [WeatherPlan.threatLine]
     *  escribe en `core` — la misma mesa que lee la línea de aviso de la carta del teléfono (norma dura 3).
     *  Cuelga del `radarStack` (top-left), junto al banner de autonomía, y es **superficie de solo
     *  lectura**: no registra clave de anillo (norma dura 2). */
    internal val weatherCard = skin.Card(KoveShape.CARD, KoveStroke.ACCENT, 10)
    internal val weatherText = skin.tv("", KoveSp.META, 0, lines = 3)

    /** **El aviso AEMET en ruta** (Todo Fase D, D2): pinta el texto que [AemetAlerts.cardLine] escribe
     *  en `core` — la misma mesa que lee la línea de aviso de la carta del teléfono (norma dura 3).
     *  Cuelga del `radarStack` (top-left), junto al aviso del tiempo, y es **superficie de solo
     *  lectura**: no registra clave de anillo (norma dura 2). */
    internal val aemetCard = skin.Card(KoveShape.CARD, KoveStroke.ACCENT, 10)
    internal val aemetText = skin.tv("", KoveSp.META, 0, lines = 3)

    /** **La hoja del roadbook** (Todo T4.2, lote 2d rehecho a petición del rider): la tira se
     *  lee como roadbook — **cada viñeta en la TFT, no el mapa**. Hoja opaca a lienzo completo
     *  (el último hijo del árbol, sobre todas las cartas) con cabecera y once viñetas de
     *  [RoadbookStrip.sheetWindow]; sólo pinta con roadbook cargado ([renderRoadbook] la deja
     *  `GONE` si no hay, y entonces el mapa vuelve). No registra clave de anillo (norma dura 2:
     *  la corrección manual vive en el móvil). */
    internal val roadbookSheet = skin.Card(KoveShape.CARD, KoveStroke.ACCENT, 10)
    internal val roadbookHeader = skin.tv("", KoveSp.SECTION, 0, bold = true)
    internal val roadbookRows = LinearLayout(context).apply { orientation = skin.VERTICAL }
    internal val pdfSheet = android.widget.ImageView(context).apply { scaleType = android.widget.ImageView.ScaleType.FIT_XY }

    /** **El rumbo a la siguiente parada** (Todo T2.1, receta C): pinta `CAP 235° · 4,2 km` con la
     *  flecha relativa — la misma mesa que lee el lectura del teléfono (`WaypointBearing.label`).
     *  Cuelga del `radarStack` (top-left), junto al banner de autonomía y al aviso del tiempo, y es
     *  **superficie de solo lectura**: no registra clave de anillo (norma dura 2). La flecha es un
     *  glifo de ocho direcciones (`WaypointBearing.arrowGlyph`): la TFT no gira glifos, y ocho basta. */
    internal val waypointCard = skin.Card(KoveShape.CARD, KoveStroke.ACCENT, 10, horizontal = true)
    internal val waypointArrow = skin.tv("↑", KoveSp.META, 0, bold = true)
    internal val waypointText = skin.tv("", KoveSp.META, 0, lines = 1)

    /** La **línea de la izquierda** de la TFT: la misma carta, la misma [RouteLine] y las mismas claves
     *  de color que `ui/PhoneRouteLine.kt` (ver [renderLine]). Cuelga del `radarStack` (top-left), debajo
     *  de la carta de radar, y es **read-only**: no registra clave, la puerta del
     *  aviso de radar sigue siendo `📷` de las capas.
     *
     *  El raíl ocupa el hueco medido entre capas y carta de ruta, como en el teléfono. El `lay` usa
     *  los píxeles medidos de la vista, con `railHdp` como fallback hasta el primer layout. */
    internal val lineCard = skin.Card(KoveShape.CARD, KoveStroke.ACCENT, KoveSpace.LINE_PAD.toInt())
    internal val lineTitle = skin.tv("", KoveSp.CARD, 0, bold = true)

    /** **La carta de telemetría de la Kove** (A35, la petición del rider del 2026-11-27): `Bat`, `Aut`, `Comb`,
     *  pegada al **borde de abajo a la derecha**, junto a la carta de ruta. Las filas vienen de
     *  `Telemetry.rows` (`core`), no de aquí (norma dura 3), y la carta es **superficie de solo lectura**: no
     *  registra clave de anillo (norma dura 2; el precedente es la **línea de progreso**). La altura **medida**
     *  de la carta es la que la banda de abajo paga, y la carta de ruta cuelga **encima** de ella. */
    internal val telemetryCard = skin.Card(KoveShape.CARD, KoveStroke.HAIR, KoveSpace.XS.toInt())
    /** La altura medida de la carta, en px del lienzo. `applyBandOffsets` la lee después del layout. */
    internal var telemetryHpx = 0

    internal val lineView = skin.LineView()
    internal val lineLabels = FrameLayout(context)
    /** Fallback del rail cuando la vista todavía no está medida: el tope de filas. Cuando el layout
     *  del panel da altura, la línea usa la altura medida del `lineView`, no este tope. */
    internal val railHdp = KoveSize.BAR_ROW * PanelBand.INITIAL_RAIL_ROWS
    /** Initial height until the measured guidance walls determine the available space. */
    internal val lineCardHpx = PanelBand.lineCardPx(skin.density, skin.scale).toInt()
    /** La fila de telemetría pintada la última vez, para dedupicar la línea de log (A35). */
    internal var lastTelemetryRows = -1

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

    init {
        routeCard.maxHeightPx = routeCardMaxPx
        // Field diagnosis: the card sizes depend on the density of the panel, so the log
        // says what the overlay is measuring its dp with.
        KoveLog.add(
            "TFT",
            "densidad del panel ${skin.density} · escala ${skin.scale} (pill ${KoveSize.PILL_H} dp = ${skin.dpf(KoveSize.PILL_H).toInt()} px, letra de " +
                "tarjeta 15 sp = ${skin.sp(KoveSp.CARD)} px, radar ${KoveSize.GUIDE_CARD_W} dp = ${skin.dpf(KoveSize.GUIDE_CARD_W).toInt()} px, píldora ${KoveSize.PHOTO_WIDE} dp = " +
                "${skin.dpf(KoveSize.PHOTO_WIDE).toInt()} px)",
        )
        buildPillRow()
        buildRadarStackTree()
        buildSearchColumn()
        attachPanelCards()
        buildTileColumn()
        attachRoadbookSheet()
        if (paintsGuidance) attachGuidance()
        registerPillKeys()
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
        val availW = MirrorService.TFT_WIDTH - tilesW - skin.dp(KoveSpace.PAD.toInt()) * 2
        // The layers card is `PANEL_W - PANEL_INSET` wide, and its chip rows must wrap **inside** it.
        // The card pays `GAP` of padding on each side, so the width the chips really have is the
        // card's inner width. Wrapping them at the panel width (the old `availW`) let the last chips
        // of a row hang outside the card border: the rider read the layers panel as desajustado.
        val cardInner =
            MirrorService.TFT_WIDTH - tilesW - skin.dp(KoveSpace.PAD.toInt()) * 3 - skin.dp(KoveSpace.GAP.toInt()) * 2
        val sig = panelSig(uiMirrored, night, nav)
        // La firma se construye en [TftPanelSig], y la respuesta es el conjunto de secciones que cambió.
        // **La firma es por sección**: la respuesta es el conjunto de secciones que cambiaron, y el
        // pintado paga sólo esas. `panel 46 ms` del banco era la firma única que reconstruía todo.
        val changed = PanelLayers.dirtySections(lastSig, sig)
        lastSig = sig
        if (changed.isEmpty()) return
        // The tree changed, so the cached layer of the paint mode must be painted again.
        dirty.panelDirty = true
        dirtySections = changed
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
        if (PanelLayers.PILL in changed) renderPill(p)
        if (PanelLayers.CHIPS in changed) renderChips(p, availW)
        if (PanelLayers.RESULTS in changed) renderResults(p)
        if (PanelLayers.CARD in changed) renderRouteCard(p, availW)
        if (PanelLayers.RADAR in changed) renderRadar(p, uiMirrored)
        if (PanelLayers.RANGE in changed) renderRange(p, uiMirrored)
        if (PanelLayers.WEATHER in changed) renderWeather(p, uiMirrored)
        if (PanelLayers.AEMET in changed) renderAemet(p, uiMirrored)
        if (PanelLayers.ROADBOOK in changed) { renderRoadbook(p, uiMirrored); renderPdf(p, uiMirrored) }
        if (PanelLayers.WAYPOINT in changed) renderWaypoint(p, uiMirrored)
        if (PanelLayers.LAYERS in changed) renderLayers(p, night, cardInner)
        if (PanelLayers.TILES in changed) renderTiles(p, night)
        if (PanelLayers.BAR in changed) renderLine(p, uiMirrored)
        if (PanelLayers.TELEMETRY in changed) renderTelemetry(p, uiMirrored)
        // The stack of the top-left is shared by the radar card, the range banner, the weather warning
        // and the line card: the stack is the gate, so it is recomputed when **any** of them was painted.
        if (PanelLayers.RADAR in changed || PanelLayers.BAR in changed || PanelLayers.RANGE in changed ||
            PanelLayers.WEATHER in changed || PanelLayers.AEMET in changed ||
            PanelLayers.WAYPOINT in changed
        ) {
            radarStack.visibility =
                if (uiMirrored && (radarCard.isVisible || lineCard.isVisible || rangeCard.isVisible ||
                            weatherCard.isVisible || aemetCard.isVisible || waypointCard.isVisible)
                )
                    VISIBLE
                else GONE
        }
        // The layers card is at the top band, so the tile column and the pill pay its measured
        // height: the offsets are the band rule, not a budget, and the `measure` + `layout` pass
        // se paga sólo cuando una sección que puede empujar la banda cambió ([PanelLayers.needsLayout]).
        if (PanelLayers.needsLayout(changed)) applyBandOffsets()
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
    internal var lastTilesBar = -1


    /** The band centre, in px, where the burst of the mode announcement is hung, and the height of its
     *  box: the tiles log prints them, because the burst pays **no slot** and the field has to know the
     *  band was not pushed. */
    internal fun burstEdgesLog(): String {
        val h = PanelBand.burstBoxPx(skin.density, skin.scale)
        val e = PanelBand.burstEdges(h, bandTop, bandBottom)
        return "${h.toInt()} px de caja, de y ${e.first.toInt()} a ${e.second.toInt()}"
    }

}
