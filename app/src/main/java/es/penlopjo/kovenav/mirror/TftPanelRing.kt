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
import es.penlopjo.kovenav.core.ModeBurstRules
import es.penlopjo.kovenav.core.RadarStore
import kotlin.math.min
import kotlin.math.max
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RemoteUiFocus.UiRect
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RingMount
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
import es.penlopjo.kovenav.ui.theme.kovePalInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.KoveSpace

/**
 * The **ring of the remote** on the panel window: the key registration of the chips
 * (the same keys the phone controls carry, see [RemoteUiFocus]), the page windows of the
 * paginated lists, and the focus ring painted on the overlay canvas after layout (the
 *
 * Split from [TftPanelOverlay]: the overlay calls [ringSpec] when it builds a control,
 * [pageStart]/[sectionViewport] when it draws a paginated section, [syncRing] after its
 * own layout pass, and [paintRing] on its own canvas. The `onLayout`/`dispatchDraw`
 * overrides stay in the overlay (they are view-tree overrides), and the page-turn
 * callback ([rerender]) rebuilds the cards when ▲▼◀▶ moves a window.
 */
internal class PanelRing(
    private val root: TftPanelOverlay,
    private val skin: PanelSkin,
    private val topStrip: Int,
    private val bottomStrip: Int,
    private val rerender: () -> Unit,
) {
    // ---------------------------------------------------------- the ring of the remote
    //
    // The panel is a **screen of the ring**, not a picture of the phone: `RemoteUiScreen("tft")`
    // (see `TftRemoteUi.kt`) names this window [RemoteUiFocus.OWNER_TFT], and every control the
    // panel draws registers itself with the key the phone control of the same word carries, so
    // the ring the rider sees on the phone **is** the ring the rider sees on the bike screen
    // (one key, two screens, see [RemoteUiFocus]), and when the phone sleeps the panel is the
    // screen the ring walks and `●` fires.
    //
    // The keys are filled on every render (the chips are rebuilt, so a chip that is not drawn
    // is not in the ring), the bounds are the rects of the view tree **after layout**, and the
    // ring is painted on this canvas: the panel window is a plain view tree, so the ring is
    // drawn by `dispatchDraw`, not by a Compose `Modifier.border`.

    internal class RingSpec(val key: String, val label: String, val view: View, val action: () -> Unit)

    /**
     * The mount flag of the paint-path tree (see [RingMount]). `TftPaintPanel` mounts the tree the
     * frame source draws into a bitmap, and that tree has **no window**, so `isAttachedToWindow` is
     * false for every control it draws. The field measured what that did to the ring on 2026-11-24:
     * `syncRing` unregistered every key of the panel (`mando: modo UI: pantalla de la moto no registra
     * controles en pantalla`) and `paintRing` answered before drawing the ring, so the rider read
     * *no se marcan los iconos activos en modo UI* with the frames already reaching the bike. The flag
     * is written by the doors that mount and close the tree, never by a layout, and the ring answers
     * with [RingMount.mounted]: window **or** mounted tree, and the control visible.
     */
    internal var treeLive = false

    /** The one answer of the mount rule: a control is on the ring when its tree is mounted and it is
     *  drawn. A `GONE` container draws nothing, so its control is not on the screen. */
    private fun mounted(v: View): Boolean =
        RingMount.mounted(v.isAttachedToWindow, treeLive, v.visibility == View.VISIBLE)

    /** The keys of the chips rebuilt on every render, and the keys of the tile column, which
     *  is a static view tree repainted on every render. */
    internal val ringDynamic = LinkedHashMap<String, RingSpec>()
    internal val ringStatic = LinkedHashMap<String, RingSpec>()

    /** **The section the render pass is building**, and the section each dynamic key and each page
     *  window belongs to. The panel is painted in sections ([PanelLayers]), and a frame rebuilds only
     *  the section whose state changed. The old pass cleared **all** dynamic keys at the start of every
     *  render, so a render that rebuilt one section took the keys of the sections it did not rebuild out
     *  of the ring — the ring that the rider walks with `●` would lie (hard rule 2: one control, one key).
     *  Registering by section is the door: `beginSection` takes out the keys of the section that is being
     *  rebuilt, and the rebuild puts them back with the measured rect. */
    private var currentSection = ""
    private val dynamicSection = HashMap<String, String>()
    private val viewportSection = HashMap<String, String>()

    /** Start the render pass of one section: its keys and its page windows go out of the ring, and the
     *  rows built by the pass register them again. */
    internal fun beginSection(section: String) {
        currentSection = section
        ringDynamic.keys.filter { dynamicSection[it] == section }.forEach {
            ringDynamic.remove(it)
            dynamicSection.remove(it)
        }
        sections.keys.filter { viewportSection[it] == section }.forEach {
            sections.remove(it)
            viewportSection.remove(it)
        }
    }

    /** The section of the key, for the log and for the JVM rule. */
    internal fun sectionOf(key: String): String = dynamicSection[key] ?: ""

    /** **El rect de una sección.** La unión de las vistas que la sección pinta (su viewport y sus claves
     *  dinámicas), en el espacio del lienzo de la panel. Es **el área que la sección paga**: la frame recorta
     *  el `draw` a la unión de los rects de las secciones que cambió, y no a los rects que sube el sistema de
     *  vistas (la raíz se invalida entera a 1 Hz sin cambio de contenido, `quien raiz` en
     *  `tmp/bench/2026-11-27-bank19/`). Una sección con todas sus vistas `GONE` no paga nada. */
    internal fun sectionRect(section: String): IntArray? {
        var l = Int.MAX_VALUE; var t = Int.MAX_VALUE; var r = -1; var b = -1
        fun add(v: View) {
            val vis = visibleInOverlay(v) ?: return
            l = minOf(l, vis.left.toInt()); t = minOf(t, vis.top.toInt())
            r = maxOf(r, vis.right.toInt()); b = maxOf(b, vis.bottom.toInt())
        }
        sections.keys.filter { viewportSection[it] == section }.forEach { sections[it]?.view?.let(::add) }
        ringAll.keys.filter { dynamicSection[it] == section }.forEach { ringAll[it]?.view?.let(::add) }
        if (r < 0 || b < 0) return null
        return intArrayOf(l, t, r, b)
    }

    internal fun ringSpec(
        key: String,
        label: String,
        v: View,
        action: () -> Unit,
        static: Boolean = false,
    ) {
        val spec = RingSpec(key, label, v, action)
        if (static) ringStatic[key] = spec else {
            ringDynamic[key] = spec
            dynamicSection[key] = currentSection
        }
    }
    /** The two maps merged, so `paintRing` does not build a map on every frame. */
    internal val ringAll = LinkedHashMap<String, RingSpec>()
    private val ringRegistered = HashSet<String>()

    /** A glyph of a row that `●` can press on the panel (`🏁`, `▲`, `▼`, `✕`). */
    internal fun glyph(v: TextView, key: String, label: String, action: () -> Unit): TextView {
        ringSpec(key, label, v, action)
        return v
    }

    /**
     * The position of a view in this overlay's coordinates, **cut by what clips it**: the chips
     * live inside the cards and the rows, so the ring rect is the view's rect **plus** the
     * offsets of its parents (minus their scroll), and then the intersection of every window that
     * clips it:
     *
     * - every [PanelSkin.Clip] container the view lives in (a plain `LinearLayout` does not clip,
     *   so a list taller than its slot paints over the strip the Kove HUD draws on top of the
     *   video);
     * - the band the rider can see: `topStrip` (128 px, the turn arrow) and `bottomStrip`
     *   (256 px, the bike data) are the HUD of the manillar, and a row that lands under them is
     *   **not on the bike screen**.
     *
     * `null` when the window leaves nothing of the view: a key registered at a rect the rider
     * cannot see is the dead button the rider reads when they press `●` (P2 of the TODO list),
     * so it never enters the ring, and the ring that was on it moves to what is drawn.
     */
    private fun visibleInOverlay(v: View): UiRect? {
        var r = UiRect(v.left.toFloat(), v.top.toFloat(), v.right.toFloat(), v.bottom.toFloat())
        val clips = ArrayList<UiRect>()
        var p = v.parent
        while (p is View && p !== root) {
            // A container that is GONE draws **nothing** of what is inside it, so a row of a closed
            // card is not on the bike screen: the key registered at its rect is the dead button `●`
            // presses with no answer on the screen (the same rule the strip and the `Clip` windows
            // answer), and the ring that was on it goes out with the container.
            if (p.visibility != View.VISIBLE) return null
            val dx = (p.left - p.scrollX).toFloat()
            val dy = (p.top - p.scrollY).toFloat()
            r = RemoteUiFocus.shift(r, dx, dy)
            // The clips collected below are in the coordinate space we are leaving, so they move
            // with the rect on every parent.
            for (i in clips.indices) clips[i] = RemoteUiFocus.shift(clips[i], dx, dy)
            if (p is PanelSkin.Clip) {
                clips.add(
                    UiRect(
                        (p.left - p.scrollX).toFloat(),
                        (p.top - p.scrollY).toFloat(),
                        (p.right - p.scrollX).toFloat(),
                        (p.bottom - p.scrollY).toFloat(),
                    ),
                )
            }
            p = p.parent
        }
        clips.add(
            UiRect(
                0f,
                topStrip.toFloat(),
                root.width.toFloat(),
                (root.height - bottomStrip).toFloat(),
            ),
        )
        var out = r
        for (c in clips) out = RemoteUiFocus.visibleRect(out, c) ?: return null
        return out
    }

    /** Registers the keys of this render with their measured bounds, and takes out the keys of
     *  the cards that closed. */
    internal fun syncRing() {
        // The tile column is static, the chips are rebuilt on every render, and a chip that is
        // drawn twice in the same render (the `Alternativas` chip of the card head and of the
        // routing row) keeps the **last** spec, exactly the rule `●` runs on the phone.
        ringAll.clear()
        ringAll.putAll(ringStatic)
        ringAll.putAll(ringDynamic)
        if (root.visibility != View.VISIBLE) {
            // The panel is not on the bike screen: its controls leave the ring, so `●` cannot
            // press a chip the rider cannot see, and `modo UI: no hay controles` is the honest
            // answer of the log. The page windows of its lists go out with them.
            ringRegistered.forEach { RemoteUiFocus.unregister(RemoteUiFocus.OWNER_TFT, it) }
            ringRegistered.clear()
            sectionRegistered.forEach { RemoteUiFocus.unregisterViewport(RemoteUiFocus.OWNER_TFT, it) }
            sectionRegistered.clear()
            return
        }
        ringRegistered.filter { k ->
            val spec = ringAll[k]
            spec == null || !mounted(spec.view)
        }.forEach {
            RemoteUiFocus.unregister(RemoteUiFocus.OWNER_TFT, it)
            ringRegistered.remove(it)
        }
        // The sections whose window is not drawn go out of the viewport list: a list that
        // closed (a search with no results) cannot be scrolled, and the ring that was in it has
        // no door.
        sectionRegistered.filter { k ->
            val s = sections[k]
            s == null || !mounted(s.view)
        }.forEach {
            RemoteUiFocus.unregisterViewport(RemoteUiFocus.OWNER_TFT, it)
            sectionRegistered.remove(it)
        }
        ringAll.forEach { (key, spec) ->
            if (!mounted(spec.view)) return@forEach
            val r = visibleInOverlay(spec.view)
            // A view that has not been measured has no ring, and a view the strip or a `Clip`
            // erases has no ring: a key registered on a rect the rider cannot see lets `●` press a
            // chip that is not on the bike screen, and ▲▼◀▶ measure a jump to a point that is not
            // on the screen.
            if (r == null) return@forEach
            RemoteUiFocus.register(
                RemoteUiFocus.Target(
                    owner = RemoteUiFocus.OWNER_TFT,
                    key = key,
                    label = spec.label,
                    left = r.left,
                    top = r.top,
                    right = r.right,
                    bottom = r.bottom,
                    onActivate = spec.action,
                ),
            )
            ringRegistered.add(key)
        }
        // The page windows, registered with their **measured** rect: the window of a section is
        // the viewport the ring is in, and ▲▼◀▶ at its edge moves the page (see `scrollPage`).
        // The rect is taken after layout, exactly like the rects of the chips.
        sections.forEach { (key, s) ->
            if (!mounted(s.view)) return@forEach
            val r = visibleInOverlay(s.view) ?: return@forEach
            RemoteUiFocus.registerViewport(
                RemoteUiFocus.Viewport(
                    owner = RemoteUiFocus.OWNER_TFT,
                    key = s.key,
                    label = s.label,
                    left = r.left,
                    top = r.top,
                    right = r.right,
                    bottom = r.bottom,
                    onScroll = { dRow, dCol -> scrollPage(s, dRow, dCol) },
                    pageLabel = {
                        val lastPage = (s.total - 1) / s.perPage
                        "pág ${((pages[s.key] ?: 0) + 1).coerceAtMost(lastPage + 1)} de ${lastPage + 1}"
                    },
                    keyAt = { fromKey, dRow, dCol ->
                        // The window moves a whole page, and the rows shift by one at the ring's
                        // screen position: the row that arrives there is the row the rider reads.
                        RemoteUiFocus.keyUnderRing(s.rowsOf(), fromKey, if (s.vertical) dRow else dCol)
                    },
                )
            )
            sectionRegistered.add(key)
        }
        // The ring rects are the rects of this layout pass, and the ring is painted on this
        // canvas: when a chip moves (the rows wrap), the ring must follow it on the next frame.
        // **La invalidación es el rect del anillo, no el lienzo entero**: la barra de datos se mueve a
        // 1 Hz, pide layout, y la invalidación vieja hacía que cada frame pagara el `draw` de los
        // 600x1024 (`panel 18 ms ninguna clip 600x1024` en `tmp/bench/2026-11-27-bank7/`). El anillo
        // vive en la capa superior: un anillo que no se mueve no toca las cartas. Un anillo que gana o
        // pierde claves es un cambio de geometría, y ese sí paga el lienzo entero.
        val focusKey = RemoteUiFocus.focused.value
        val rr = ringAll[focusKey]?.let { spec ->
            visibleInOverlay(spec.view)?.let { vis -> ringPaintRect(vis, RemoteUiFocus.labelOf(focusKey!!)) }
        }
        val r = Rect()
        if (rr != null) r.union(rr)
        r.union(lastRingRect)
        lastRingRect = r
        // **La geometría paga el rect de la sección que cambió, no el lienzo entero.** El censo de claves por
        // sección es el estado: si una sección ganó o perdió una clave, es su rect el que se repinta
        // (`panel 9 ms ninguna clip 600x1024` en los 1654 frames de `tmp/bench/2026-11-27-bank23/`; la
        // puerta `ring-count` pagaba los 600x1024 por una sola fila de la carta). La raíz entera la pagan
        // las puertas de la panel (el espejo `UI en TFT`, el modo noche).
        val counts = HashMap<String, Int>()
        for ((k, _) in ringAll) {
            val s = dynamicSection[k] ?: viewportSection[k] ?: continue
            counts[s] = (counts[s] ?: 0) + 1
        }
        val changed = counts.filter { lastSectionCounts[it.key] != it.value }.keys.toList()
        lastSectionCounts = counts
        if (changed.isNotEmpty()) {
            for (s in changed) {
                val sr = sectionRect(s) ?: continue
                root.invalidateTaggedRect("ring-$s", sr)
            }
        } else if (!r.isEmpty) {
            root.invalidate(r.left, r.top, r.right, r.bottom)
        }
    }

    /** **El rect que el pintado del anillo cubre**: el trazo del anillo por fuera de la teja, la palabra
     *  del anillo arriba y la línea de página debajo. Es el rect que [syncRing] invalida. */
    private fun ringPaintRect(vis: RemoteUiFocus.UiRect, label: String?): Rect {
        val r = Rect(
            vis.left.toInt(),
            vis.top.toInt(),
            vis.right.toInt(),
            vis.bottom.toInt(),
        )
        r.inset(-skin.px(KoveStroke.ACCENT), -skin.px(KoveStroke.ACCENT))
        val padY = (skin.sp(KoveSp.META) + skin.dpf(KoveSpace.XS)).toInt()
        r.top -= padY
        r.bottom += padY
        val w = if (label.isNullOrEmpty()) 0 else ringLabel.measureText(label).toInt()
        r.left -= w + skin.dpf(KoveSpace.MD).toInt()
        r.right += w + skin.dpf(KoveSpace.MD).toInt()
        r.intersect(0, 0, root.width, root.height)
        return r
    }

    private var lastRingRect = Rect()
    private var lastRingCount = 0
    /** Censo de claves por sección: la geometría cambia cuando una sección gana o pierde una clave. */
    private var lastSectionCounts = HashMap<String, Int>()

    /** **La invalidación del anillo, por rect.** El dueño del anillo cambia (la pantalla que manda la
     *  cámara, el foco que se normaliza) y lo que se repinta es el anillo con su palabra y su página: el
     *  rect del anillo, no el lienzo entero (`panel 18 ms ninguna clip 600x1024` en
     *  `tmp/bench/2026-11-27-bank16/`). La raíz se invalida entera sólo cuando el anillo gana o pierde
     *  claves, porque entonces es la geometría la que cambia. */
    internal fun invalidateRingRect() {
        val key = RemoteUiFocus.focused.value ?: run {
            root.invalidateTagged("ring-empty")
            return
        }
        val spec = ringAll[key] ?: return
        val vis = visibleInOverlay(spec.view) ?: return
        val r = ringPaintRect(vis, RemoteUiFocus.labelOf(key))
        val prev = lastRingRect
        val out = Rect(r)
        out.union(prev)
        lastRingRect = out
        if (!out.isEmpty) root.invalidateTaggedRect("focus-anillo", intArrayOf(out.left, out.top, out.right, out.bottom))
    }
    private val ringStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = kovePalInt(KoveState.nightMode.value).ring
        strokeWidth = skin.dpf(KoveStroke.RING)
    }
    private val ringLabel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = kovePalInt(KoveState.nightMode.value).ring
        textSize = skin.sp(KoveSp.META)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    /** The burst of the mode announcement: the words of `● largo`, drawn **over** the band, on the
     *  canvas that paints after the children (the top layer of the panel), with the life of
     *  [ModeBurstRules]. The box pays no band slot: no column, card, sheet or pill moves for it, because
     *  the rider refused the fixed card (2026-11-24: *what I see on the TFT is a fixed panel, not a
     *  toast; the announcement has to sit over the rest of the elements and last a small time*). The box
     *  takes the letters floor (`KoveSp.TITLE` + `KoveSp.BODY`), the card fill, the accent outline, the
     *  centre of the band, and `KoveSize.GUIDE_CARD_W` as its width cap.
     *
     *  The log guard is **inside** the paint (rule 5): this paint runs on every frame, so the line is
     *  written only when the words change, and the field reads one line per press. */
    private val burstBox = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val burstEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val burstTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val burstKeys = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var lastBurstWords = ""
    private val burstRect = Rect()

    internal fun paintModeBurst(canvas: Canvas) {
        val b = RemoteControlManager.modeBurst.value ?: return
        val now = System.currentTimeMillis()
        if (!ModeBurstRules.visible(b, now)) {
            // **El estallido se va con su rect**: la caja se pinta en la capa superior, y al morir hay que
            // invalidar la caja que se ha ido, no el lienzo entero. Sin esto, la última frame del estallido
            // deja las palabras pintadas sobre el mapa.
            if (lastBurstWords.isNotEmpty()) {
                lastBurstWords = ""
                val br = burstRect
                if (!br.isEmpty) root.invalidate(br.left, br.top, br.right, br.bottom)
            }
            return
        }
        val p = skin.pal(KoveState.nightMode.value)
        val padX = skin.dpf(KoveSpace.PAD)
        val padY = skin.dpf(KoveSpace.SM)
        burstTitle.textSize = skin.sp(KoveSp.TITLE)
        burstKeys.textSize = skin.sp(KoveSp.BODY)
        burstTitle.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        // The box is as wide as the widest row it prints, capped at the card width the table gives: a
        // burst wider than the card is a banner over the map.
        val textW = max(burstTitle.measureText(b.title), burstKeys.measureText(b.keys))
        val w = min(textW + 2f * padX, skin.dpf(KoveSize.GUIDE_CARD_W))
        val cx = root.width / 2f
        val left = (cx - w / 2f).coerceAtLeast(padX)
        val right = (cx + w / 2f).coerceAtMost(root.width - padX)
        val boxH = PanelBand.burstBoxPx(skin.density, skin.scale)
        val (top, bottom) = PanelBand.burstEdges(boxH, topStrip, root.height - bottomStrip)
        burstBox.color = p.fill
        burstEdge.color = p.accent
        burstEdge.strokeWidth = skin.dpf(KoveStroke.ACCENT)
        val r = skin.dpf(KoveShape.CARD)
        canvas.drawRoundRect(left, top, right, bottom, r, r, burstBox)
        canvas.drawRoundRect(left, top, right, bottom, r, r, burstEdge)
        val midX = (left + right) / 2f
        val fmT = burstTitle.fontMetrics
        val baselineTitle = top + padY - fmT.ascent
        burstTitle.color = p.accent
        canvas.drawText(b.title, midX, baselineTitle, burstTitle)
        // The second row hangs under the first with the `GAP` of the type scale: the name of the mode and
        // what the keys do in it are two rows, never one line the rider has to parse.
        val fmK = burstKeys.fontMetrics
        val baselineKeys = baselineTitle + fmT.descent + skin.dpf(KoveSpace.GAP) - fmK.ascent
        burstKeys.color = p.ink
        canvas.drawText(b.keys, midX, baselineKeys, burstKeys)
        val words = "${b.title}|${b.keys}"
        if (words != lastBurstWords) {
            lastBurstWords = words
            // El estallido entra por su rect, y la frame que lo pinta lo registra para poder salir por él.
            burstRect.set(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())
            root.invalidate(burstRect.left, burstRect.top, burstRect.right, burstRect.bottom)
            KoveLog.add(
                "pintado",
                "el aviso del modo pintado **encima** de la banda: \"${b.title}\" · \"${b.keys}\" · letra " +
                    "${skin.sp(KoveSp.TITLE).toInt()} px y ${skin.sp(KoveSp.BODY).toInt()} px · caja " +
                    "${(right - left).toInt()}x${boxH.toInt()} px · centro de la banda, de y " +
                    "${top.toInt()} a ${bottom.toInt()} · vive ${b.lifeMs} ms · ninguna carta paga ranura",
            )
        }
    }

    /**
     * The ring on the screen of the bike.
     *
     * It is painted on the measured rect of the panel view that carries the ringed key, so the
     * ring is drawn **on the two screens at the same time**: with the phone awake, the phone
     * paints a border on its chip and the panel paints one on the chip of the same key, and the
     * rider reads the ring on the bike screen while looking at the phone; with the phone asleep,
     * the panel is the screen the ring walks and the screen `●` fires.
     *
     * The **words of the mode** are not painted here: they live in the mode card of the band (see
     * `TftPanelOverlay.renderMode`), which the radar card, the tile column, the pill and the layers sheet
     * pay as a slot. A line painted on this canvas pays no slot: the one that used to hang at
     * `topStrip + tile` measured 1,68 mm over the tile column and the rider did not read it.
     * In modo mapa no se pinta el anillo: ▲▼◀▶ son la cámara, y un borde de
     * focus sobre un glyph dice que el anillo vive cuando no vive.
     *
     * The ring takes the palette ring of the current night flag (brown by day, yellow at
     * night, see `RingDay` / `RingNight`): one colour cannot read on the white card and on
     * `#222222` at the same time, and the ring is painted on the two cards of one ride.
     */
    internal fun paintRing(canvas: Canvas) {
        // The ring colour is repainted on this pass: `🌙` mid-ride changes the card, and a
        // brown ring on the night card is 2.4:1.
        val ringCol = kovePalInt(KoveState.nightMode.value).ring
        ringStroke.color = ringCol
        ringLabel.color = ringCol
        val owner = RemoteUiFocus.activeOwner.value
        // The burst of the press is painted **over** everything, in this canvas, which the overlay draws
        // after its children. It lives a small time and pays no band slot.
        paintModeBurst(canvas)
        // **The canvas does not paint the mode line.** The words of `● largo` are painted by the mode
        // card of the band (`TftPanelOverlay.renderMode`), which is a layout slot the radar card, the tile
        // column, the pill and the layers sheet pay. The line used to be drawn here, at `topStrip + tile`,
        // at `KoveSp.META` (16,8 px = 1,68 mm), over the tile column (`x 18..450`, `y 133..144` measured on
        // `tmp/field/2026-11-24-toast-tft/pulls/tft_service.png`), and the rider read nothing: the report
        // of the field was *no se ven los toast de cambio de modo del mando remoto en la TFT* with the
        // frames already reaching the bike. Keeping the words on this canvas put them outside the band
        // rule, so no slot paid them.
        //
        // The ring is painted while it is **live** (see [RemoteControlManager.ringLive]):
        // modo UI on a map screen, and any mode on a screen that shows no map — the two
        // map modes only exist on the mapa screens, so a menu answer with a map mode set
        // rings on the phone and the panel keeps painting the same key on its chips.
        if (!RemoteControlManager.ringLive(RemoteControlManager.mode.value, owner)) return
        val key = RemoteUiFocus.focused.value ?: return
        val spec = ringAll[key] ?: return
        if (!mounted(spec.view)) return
        // The ring is painted on the rect the rider sees: a row cut by the strip is not ringed,
        // and a ring painted on a row the rider cannot see is the lie the panel paints.
        val vis = visibleInOverlay(spec.view) ?: return
        val r = Rect(
            vis.left.toInt(),
            vis.top.toInt(),
            vis.right.toInt(),
            vis.bottom.toInt(),
        )
        r.inset(-skin.px(KoveStroke.ACCENT), -skin.px(KoveStroke.ACCENT))
        canvas.drawRoundRect(
            r.left.toFloat(),
            r.top.toFloat(),
            r.right.toFloat(),
            r.bottom.toFloat(),
            skin.dpf(KoveShape.ACTION),
            skin.dpf(KoveShape.ACTION),
            ringStroke,
        )
        // The word the rider reads, painted above the ring: the ringed control is named on the
        // bike screen too, so `●` says what it is about to press.
        val label = RemoteUiFocus.labelOf(key)
        val w = ringLabel.measureText(label)
        val x = r.left.toFloat().coerceAtMost(root.width - w - skin.dpf(KoveSpace.SM)).coerceAtLeast(skin.dpf(KoveSpace.MD))
        val y = (r.top - skin.dpf(KoveSpace.XS)).coerceAtLeast(topStrip + skin.dpf(KoveSpace.MD))
        canvas.drawText(label, x, y, ringLabel)
        // The page of the section the ring is in, painted under the ring: the panel window has
        // **no scroll**, so the rider has to read that the list continues past the rows drawn,
        // and that ▲▼ at the edge of the section brings them in. The phone prints its own window
        // line (`RemoteUiScrollHint`), so the rider reads the same rule on both screens.
        val ft = RemoteUiFocus.focusedTarget()
        val page = ft?.let { RemoteUiFocus.viewportOf(it)?.pageLabel() }
        if (!page.isNullOrEmpty()) {
            val pw = ringLabel.measureText(page)
            val pxx = (r.right - pw).coerceAtLeast(skin.dpf(KoveSpace.MD)).coerceAtMost(root.width - pw - skin.dpf(KoveShape.TILE))
            val py = (r.bottom + skin.dpf(KoveSpace.MD)).coerceAtMost(root.height - bottomStrip - skin.dpf(KoveStroke.HAIR))
            canvas.drawText(page, pxx, py, ringLabel)
        }
    }

    /** A paginated section drawn on this render: the container that gives the measured rect, and
     *  the window math. Registered as a viewport in [syncRing], after layout. */
    internal class SectionSpec(
        val key: String,
        val label: String,
        val view: View,
        val total: Int,
        val perPage: Int,
        val vertical: Boolean,
        val rowsOf: () -> List<List<String>>,
    )

    /** The page of every paginated section, and the sections drawn on this render. */
    internal val pages = HashMap<String, Int>()
    internal val sections = LinkedHashMap<String, SectionSpec>()

    /** **La sección de un punto del lienzo**: el contenedor registrado que contiene el punto. Es el
     *  `quien` de la línea de costes. El centro del rect sucio cae en el contenedor que se ha invalidado,
     *  y el field compara el `quien` con el `clip`: un `clip 600x1024 quien raiz` es una invalidación de la
     *  root, y un `clip 300x20 quien barra` es la barra. */
    internal fun sectionAt(x: Int, y: Int): String? {
        for ((k, s) in sections) {
            val v = s.view
            if (v.visibility != View.VISIBLE) continue
            if (x in v.left..v.right && y in v.top..v.bottom) return k
        }
        return null
    }
    private val sectionRegistered = HashSet<String>()

    /** The first row of the page window, clamped to the last page: a list that got shorter (a
     *  search with fewer results) cannot leave the window pointing at rows that do not exist. */
    internal fun pageStart(key: String, total: Int, perPage: Int): Int {
        val lastPage = maxOf(0, (total - 1) / perPage)
        val page = (pages[key] ?: 0).coerceIn(0, lastPage)
        pages[key] = page
        return page * perPage
    }

    /** Registers the page window of a section. A section that fits in its window has no rows
     *  outside, so it registers nothing: the log line at its edge is then the honest `no hay
     *  nada más en esa dirección` and not a silent press. */
    internal fun sectionViewport(
        key: String,
        label: String,
        v: View,
        total: Int,
        perPage: Int,
        vertical: Boolean,
        rowsOf: () -> List<List<String>>,
    ) {
        if (total <= perPage) {
            sections.remove(key)
            viewportSection.remove(key)
            return
        }
        sections[key] = SectionSpec(key, label, v, total, perPage, vertical, rowsOf)
        viewportSection[key] = currentSection
    }

    /** Moves the page window of a section one page in the pressed direction. The ring stays on
     *  its key (see [RemoteUiFocus.keyUnderRing]): the rows shift by one, so the row that arrives
     *  at the ring's screen position is the row the rider wants to read. */
    private fun scrollPage(s: SectionSpec, dRow: Int, dCol: Int): Boolean {
        val d = if (s.vertical) dRow else dCol
        if (d == 0) return false
        val lastPage = (s.total - 1) / s.perPage
        val next = (pages[s.key] ?: 0) + d
        if (next < 0 || next > lastPage) return false
        pages[s.key] = next
        rerender()
        return true
    }

    /** The chips rebuilt on this render and the sections drawn on it: their keys and
     *  page windows go out of the ring until the next [syncRing]. **The whole-tree version** is
     *  only for a pass that rebuilds every section (the mirror switch, night). */
    internal fun clearDynamic() {
        ringDynamic.clear()
        dynamicSection.clear()
        sections.clear()
        viewportSection.clear()
    }

    /** The keys are registered **after layout**; the overlay asks for the post at the end
     *  of every render. */
    internal fun postSync() {
        root.post { syncRing() }
    }
}
