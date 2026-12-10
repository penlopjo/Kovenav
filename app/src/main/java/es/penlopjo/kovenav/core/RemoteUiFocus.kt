package es.penlopjo.kovenav.core

import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The focus ring of the QXS-001 remote.
 *
 * The TFT panel window is `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE` (see [TftWindow]),
 * so the system never routes key events to it, and the accessibility tree has nothing to
 * focus on that display. The focus is therefore KoveNav's own: each screen registers the
 * controls it draws, the remote moves a ring over that list, and `●` runs the action of the
 * ringed control.
 *
 * Registration is self-managing: the phone controls register themselves on layout (see
 * `ui/RemoteUiCompose.kt`) and the panel controls register from the view tree after each
 * render (see `mirror/TftRemoteUi.kt`), so the focus list is exactly what the rider sees,
 * with no manual table to keep in sync when a card closes.
 *
 * ## One ring, two screens, one key
 *
 * The ring is a **key** (`Tráfico`, `card-start`, `res::place-id`), not a pixel position,
 * and a control is registered as `(owner, key)`. The key is the same word on the phone and
 * on the TFT, because the panel draws the same cards from the same Flows. So one key makes
 * the ring **drawn on both screens at once**: the phone paints a border on its chip, the
 * panel paints one on its own chip of the same key, and the rider reads the ring on the bike
 * screen while they look at the phone.
 *
 * ## Who is in control
 *
 * [activeOwner] is the screen the ring walks and the screen `●` fires:
 *
 * - `map` / `main` while the phone screen is awake (the activity answers in `onResume`);
 * - [OWNER_TFT] when the phone sleeps with the mirror on (see `mirror/TftRemoteUi.kt`): the
 *   phone's controls leave the list (its activity is stopped), so ▲▼◀▶ walk the panel's
 *   measured bounds and `●` runs the panel's lambda.
 *
 * Movement is measured on the **active owner's** bounds only: the geometry of the phone
 * (≈1080 px wide) and of the panel (600 px wide) are not the same screen, and a ring that
 * mixed the two lists would jump between screens.
 *
 * Positions are the measured bounds (`onGloballyPositioned` on the phone, the view tree's
 * rects on the panel), not a `row`/`col` grid: the controls live in lazy rows and columns,
 * so a fixed grid would be a table to maintain. The ring moves to the nearest control in the
 * direction pressed.
 *
 * ## What the ring cannot reach, and the scroll door
 *
 * A control is in the ring only while it is **composed**: a lazy row keeps the chips inside its
 * viewport registered and takes the ones outside out (`ui/RemoteUiCompose.kt`). So the ring
 * walks to the end of a row and stops, and `●` answers "no hay nada más en esa dirección": the
 * 10 quick chips of the paradas row are 11 controls and the phone composes ~5, so `Farmacia`, `Parking` and
 * the `✕` that closes the POI UI were never in the ring (see `TODO-mando-ui.md` P1).
 *
 * The door is a **viewport**: each scrollable section registers its visible rect and one
 * `onScroll` step, and when the ring is at the edge of a section and there is no control in the
 * pressed direction, the section that **contains the ringed control** scrolls one row in that
 * direction, so the rows that were outside get composed and enter the ring. The ring stays on
 * its key: the row that arrives under the ring is the row the rider wants to read.
 *
 * ## The escape door
 *
 * `● doble` on the remote and the **Android arrow atrás** are the same key: **one level back on
 * the screen the rider is looking at** (see [registerEscape], [escape] and the `BackHandler` of
 * `ui/RemoteUiCompose.kt`). Each screen registers the door with the levels it owns, so the same
 * press is the arrow atrás in the menu, in the map and on the panel, and the door answers true
 * when it took a level, so the log says the truth at the root instead of being silent. The app is
 * never turned off by the arrow: the root of the menu minimises with the activity alive.
 *
 * ## The visible rect rule
 *
 * Being **composed** is not being **drawn**. Two measured holes (see `TODO-mando-ui.md` P2):
 *
 * - the phone's layers panel is `heightIn(max = maxH)` + `verticalScroll`, which composes
 *   **every** child, so the chips below the card measured bounds outside the visible card; the
 *   ring landed on a chip the rider could not see and `●` pressed it with no answer on screen;
 * - the Kove panel draws inside `Clip` containers (the lists are `LinearLayout`, which does not
 *   clip) and inside the band the HUD leaves free — `topStrip` 128 px for the turn arrow and
 *   `bottomStrip` 256 px for the bike data — so the rows that overflow the card paint under the
 *   dashboard of the manillar, and were in the ring.
 *
 * So a control is registered at the rect the rider **sees**: [visibleRect] cuts its bounds by
 * the window that clips it (the scroll container it lives in, on the phone; the `Clip` containers
 * and the strip band, on the panel), and a control the window leaves nothing of is not
 * registered, so the ring cannot land on it and `●` cannot press it. [register] also refuses a
 * rect with no area: a key with a 0 px rect is a key that answers nothing.
 */
object RemoteUiFocus {

    /** The panel screen: the Kove TFT draws the same cards as the phone, and takes the ring
     *  over when the phone sleeps (see `mirror/TftRemoteUi.kt`). */
    const val OWNER_TFT = "tft"

    /** One control the remote can ring and activate.
     *  [owner] is the screen that draws it, [key] is the word the control is known by on
     *  **both** screens, and the bounds are the measured pixels of that screen's window. */
    data class Target(
        val owner: String,
        val key: String,
        val label: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val onActivate: () -> Unit,
    ) {
        /** The namespaced id: two screens can draw the same glyph, and `●` must press the
         *  one that is in front. */
        val id: String = "$owner::$key"
    }

    private val targets = CopyOnWriteArrayList<Target>()

    /**
     * A scrollable section the ring can be in: the list the rider is reading.
     *
     * [key] is the section (`ResultsList`, `RouteCardWaypoints`, `ChipsRow`…), the bounds are
     * its **visible** rect, and [onScroll] moves one row/item in the pressed direction, returning
     * true when it moved (false at the end of the list, so the log says the truth instead of a
     * silent no-op). [pageLabel] is the words the rider reads (`2/4`): the viewport knows its own
     * size and page count, [RemoteUiFocus] does not.
     *
     * On the phone the viewport is a `LazyListState` / `ScrollState`; on the panel it is a page
     * window over the full list (the panel window has no scroll at all, see
     * `mirror/TftPanelOverlay.kt`).
     */
    data class Viewport(
        val owner: String,
        val key: String,
        val label: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val onScroll: (dRow: Int, dCol: Int) -> Boolean,
        val pageLabel: () -> String = { "" },
        /**
         * The key that arrives **under the ring** when the section moves in the pressed
         * direction. The rows shift, so the ringed screen position now shows the row that was
         * outside, and the ring has to be painted on it: a ring that stays on the key that
         * scrolled out is a ring the rider cannot see, and `●` on it answers nothing.
         *
         * [rowsOf] is the section in list order (each row with the keys it draws: a results row
         * draws 4 keys, a chip row 1), and the viewport knows its own step, so the phone answers
         * with a one row shift and the panel with a page shift. A section whose rows carry no
         * keys (the radar list) answers `null`, and the ring stays on its key.
         */
        val keyAt: (fromKey: String, dRow: Int, dCol: Int) -> String? = { _, _, _ -> null },
    )

    private val viewports = CopyOnWriteArrayList<Viewport>()

    /**
     * The screen whose controls the ring walks and `●` fires: `main` (the menu of
     * [MainActivity]), `map` (the overlay of [MapPreviewActivity]) or [OWNER_TFT] (the Kove
     * panel). The ring can only walk what the rider is looking at: the composition of the
     * activity behind keeps running, so without this gate the tiles of the main menu stayed
     * in the focus list while the rider was on the map, and `●` pressed a tile nobody could
     * see. The activity answers this in `onResume`, and the panel takes it when the phone
     * sleeps (see `mirror/TftRemoteUi.kt`).
     */
    val activeOwner = MutableStateFlow("")

    /** A rect on a screen, in the measured px of that screen's window (the phone is ≈1080 px
     *  wide, the Kove panel canvas 600 px). It is not a Compose `Rect` so the rule can be
     *  written and tested without the composition. */
    data class UiRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width get() = right - left
        val height get() = bottom - top
    }

    /** The window that clips nothing: the controls of a screen that is not inside a scroll
     *  container (the tile column, the pill, the buttons of the menu) are seen whole. */
    val FULL_SCREEN = UiRect(-1e9f, -1e9f, 1e9f, 1e9f)

    /** A rect moved inside a rect. Immutable, so the accumulated clips of the panel's view walk
     *  cannot be shifted by a later parent. */
    fun shift(r: UiRect, dx: Float, dy: Float) =
        UiRect(r.left + dx, r.top + dy, r.right + dx, r.bottom + dy)

    /**
     * The rect a control is **seen** at, `null` when the clipping window leaves nothing of it on
     * screen. A control outside its window is not drawn, so it is not in the ring (the rider
     * cannot read a ring that is not painted, and `●` pressing a chip that is not on the screen
     * is the dead remote the field audit found).
     */
    fun visibleRect(r: UiRect, clip: UiRect): UiRect? {
        val l = maxOf(r.left, clip.left)
        val t = maxOf(r.top, clip.top)
        val rr = minOf(r.right, clip.right)
        val b = minOf(r.bottom, clip.bottom)
        if (rr - l <= 0f || b - t <= 0f) return null
        return UiRect(l, t, rr, b)
    }

    /**
     * Called by an activity in `onPause`/`onStop`: the controls of the screen that is
     * covered go out of the ring, so the list is exactly the visible screen.
     */
    fun dropOwner(owner: String) {
        targets.removeAll { it.owner == owner }
        viewports.removeAll { it.owner == owner }
        normalize()
    }

    /** Whether the menu ring must leave the ring when its activity stops.
     *
     * The ring is released only when the screen is on: another surface (the route card, another
     * app) covers KoveNav, and a `●` must not press a tile hidden behind it. With the screen off
     * the ring stays — the rider may still use the QXS remote from the pocket, and the focused
     * control is the ring's memory: dropping it on every stop reset the ring to the first control
     * when the screen woke, and `●` answered "no hay controles que accionar en pantalla"
     * (field 2026-12-09). The caller reads the screen with PowerManager.isInteractive, because
     * with the phone alone no mirror stamps the awake flag. */
    fun dropRingOnStop(screenInteractive: Boolean): Boolean = screenInteractive

    /** The activity stop door of a screen that owns its ring and its escape together (the map):
     *  the ring and the back door (`● doble`) leave only when the screen is interactive — another
     *  surface covers KoveNav, so `●` must not press a control hidden behind it and the screen
     *  cannot close a panel the rider is not looking at. With the screen off both stay: the rider
     *  drives the QXS remote from the pocket and the focused control is the ring's memory (field
     *  2026-12-09: the map's stop dropped the ring and the remote died on the map with the screen
     *  off; the menu ring was fixed in a8f4614 with [dropRingOnStop], the map follows with this
     *  door). The menu does not use it: its escape is registered in Compose (`ui/PhoneUi.kt`), so
     *  it survives `onStop` on its own. Returns true when the owner's doors went out. */
    fun releaseScreenOnStop(owner: String, screenInteractive: Boolean): Boolean {
        if (!dropRingOnStop(screenInteractive)) return false
        dropOwner(owner)
        unregisterEscape(owner)
        return true
    }

    /**
     * The escape door of each screen: **one level back** on the screen that is in front, run by the
     * two keys that mean "atrás" — `● doble` of the remote (see `kove/RemoteControlManager`) and the
     * Android arrow atrás (see the `BackHandler` of `ui/RemoteUiCompose.kt`), which call the same
     * ladder and pass the words of the key into the log line.
     *
     * The door is registered by the screen that owns its own levels:
     *
     * - `main` knows its sub-screens (buscar destino, tracks, conexión, ajustes), and at its root the
     *   door is the arrow of the system: the menu minimises to the launcher with the activity alive
     *   (see `MainActivity.onBack`), so the app is not turned off and the mirror keeps painting;
     * - `map` closes the shared panels (see [KoveState.escapePanels]) and, at its root, returns to
     *   the menu;
     * - [OWNER_TFT] closes the same panels (the panel draws them from the same Flows) and has no
     *   root: the panel window is an overlay, not a screen you go back from, so there the door
     *   answers false.
     *
     * One door per owner, in the same screen namespace as the ring: [escape] runs the door of
     * [activeOwner], so the arrow backs the screen the rider sees, never the composition of the
     * activity behind.
     */
    private val escapes = ConcurrentHashMap<String, () -> Boolean>()

    fun registerEscape(owner: String, door: () -> Boolean) {
        escapes[owner] = door
    }

    fun unregisterEscape(owner: String) {
        escapes.remove(owner)
    }

    /**
     * The door of the screen in front. It must be called **on the main thread**: the doors write
     * Compose state and finish activities, and the press can arrive on the binder thread of the
     * media session (see the main-thread post in `RemoteControlManager`).
     *
     * [by] names the key that ran the ladder (`● doble`, `el botón atrás del móvil`), so the log line
     * says which of the two arrows the rider used.
     *
     * Returns true when a level was taken, so the root case can be read in the log.
     */
    fun escape(by: String = "● doble"): Boolean {
        val owner = activeOwner.value
        val door = escapes[owner]
        if (door == null) {
            KoveLog.add("mando", "$by: ${screenName(owner)} no tiene pantalla que cerrar")
            return false
        }
        val took = runCatching { door() }.getOrDefault(false)
        if (!took) {
            KoveLog.add("mando", "$by: ${screenName(owner)} está en su raíz, nada que cerrar")
        }
        return took
    }


    /**
     * The ringed control, as its **key**. Both screens paint the ring on the control with
     * this key, so the ring the rider sees on the phone is the ring the rider sees on the
     * bike screen, and the key survives the phone going to sleep (the same chip is drawn on
     * the panel, so the ring does not reset when the panel takes control).
     */
    val focused = MutableStateFlow<String?>(null)

    /** Registers, replacing the bounds of a control that is already registered: a layout
     *  pass fires this again, and a scrolling row re-measures its rows.
     *
     * A control with no area is **not** registered: a key measured at a 0 px rect is the chip
     * that is not drawn, and the ring that lands on it is a ring the rider reads as a dead
     * remote (see the visible rect rule in the header). */
    fun register(target: Target) {
        if (target.right - target.left <= 0f || target.bottom - target.top <= 0f) return
        val i = targets.indexOfFirst { it.id == target.id }
        if (i >= 0) targets[i] = target else targets.add(target)
        // The ring lands on the first control of the screen that is in front, never on a
        // control of a screen that is behind.
        if (target.owner == activeOwner.value && focused.value == null) focused.value = target.key
    }

    fun unregister(owner: String, key: String) {
        targets.removeAll { it.owner == owner && it.key == key }
        if (owner == activeOwner.value) normalize()
    }

    fun clear() {
        targets.clear()
        viewports.clear()
        focused.value = null
    }

    /** The controls of the screen that is in front, in the order they are drawn. */
    fun activeTargets(): List<Target> = targets.filter { it.owner == activeOwner.value }

    /**
     * Registers a scrollable section, replacing the entry of the same section: the viewport
     * rect is re-measured on every layout pass, and a section that is not drawn goes out with
     * `unregisterViewport`.
     */
    fun registerViewport(v: Viewport) {
        val i = viewports.indexOfFirst { it.owner == v.owner && it.key == v.key }
        if (i >= 0) viewports[i] = v else viewports.add(v)
    }

    fun unregisterViewport(owner: String, key: String) {
        viewports.removeAll { it.owner == owner && it.key == key }
    }

    /** The sections of the screen that is in front. */
    fun activeViewports(): List<Viewport> = viewports.filter { it.owner == activeOwner.value }

    /**
     * The key that arrives under the ring. Pressing d rows shifts the section by d, so the
     * ringed screen position shows row `i + d`, and the ring keeps the **same glyph** of that
     * row, which is what the rider sees: the list moves, the ring does not.
     *
     * The glyphs of a row are drawn left to right, and the ring tracks a **horizontal** position,
     * so the glyph that arrives is the one at the same distance **from the right edge**: the `✕`
     * of the row that arrives lands under the `✕` that was ringed, and the `▲` under the `▲`. A
     * row with fewer glyphs than the ringed one (the first waypoint has no `▲`) takes the first
     * glyph it has, so the ring never lands on nothing.
     */
    fun keyUnderRing(rows: List<List<String>>, fromKey: String, d: Int): String? {
        if (rows.isEmpty() || d == 0) return null
        val i = rows.indexOfFirst { it.contains(fromKey) }
        if (i < 0) return null
        val nr = (i + d).coerceIn(0, rows.lastIndex)
        val row = rows[i]
        val fromEnd = row.lastIndex - row.indexOf(fromKey)
        return rows[nr].getOrNull((rows[nr].lastIndex - fromEnd).coerceAtLeast(0))
    }

    /** The section that **contains** a control: the ring scrolls the list the rider is
     *  reading, not whatever section was registered first. A control outside every section
     *  (the tile column, the pill) is not in a list, so it cannot be scrolled. */
    fun viewportOf(t: Target): Viewport? = activeViewports().firstOrNull { v ->
        val cx = (t.left + t.right) / 2f
        val cy = (t.top + t.bottom) / 2f
        cx >= v.left && cx <= v.right && cy >= v.top && cy <= v.bottom
    }

    /** The ringed control, `null` when the screen in front has nothing ringed. */
    fun focusedTarget(): Target? = activeTargets().firstOrNull { it.key == focused.value }

    /**
     * Puts the ring on the first control of the screen and names it in the log. Entering
     * UI mode must leave the ring **drawn**: the ring is painted on the phone **and** on the
     * panel, so if it is on nothing, a rider looking at the bike screen sees a dead remote
     * until the first ▲▼◀▶, and the mode line in the log named no control.
     */
    fun ringTheFirst() {
        val t = focusedTarget() ?: activeTargets().firstOrNull() ?: return
        focused.value = t.key
        KoveLog.add("mando", "modo UI: anillo en ${t.label}")
    }

    /**
     * Re-points the ring when a screen joins or leaves: the key the rider had is **kept**
     * when the screen in front draws it (the panel draws the same cards as the phone), and
     * lands on the first control of that screen when it does not. Nothing is ringed when
     * the screen in front has no controls.
     */
    fun normalize() {
        val act = activeTargets()
        if (act.isEmpty()) {
            focused.value = null
            return
        }
        if (act.none { it.key == focused.value }) focused.value = act.first().key
    }

    /** The word of a control in the screen that is in front (for the ring label on the
     *  panel, which paints the word on its own canvas). */
    fun labelOf(key: String): String =
        activeTargets().firstOrNull { it.key == key }?.label ?: targets.firstOrNull { it.key == key }?.label ?: key

    fun activate() {
        val t = focusedTarget()
        if (t == null) {
            KoveLog.add("mando", "modo UI: no hay controles que accionar en pantalla")
            return
        }
        // The press is named: the rider reads this log in the field, and the line has to
        // say which control `●` fired (the label is the word on the chip), and on which
        // screen it fired, because the phone and the panel can be ringed at the same time.
        KoveLog.add("mando", "modo UI: ● acciona ${t.label} (${screenName(t.owner)})")
        runCatching { t.onActivate() }.onFailure { e ->
            KoveLog.add("mando", "${t.label} falló: ${e.message}")
        }
    }

    fun moveUp() = move(-1, 0)

    fun moveDown() = move(1, 0)

    fun moveLeft() = move(0, -1)

    fun moveRight() = move(0, 1)

    /**
     * Moves the ring to the **nearest** control in the pressed direction, measured on the
     * bounds of the **screen that is in front** (the phone and the panel have different
     * geometries, and a ring that mixed the two lists would jump between screens).
     *
     * Two rules, and they are what the rider feels:
     *
     * - a control is in the pressed direction only when its **span** is in front of the
     *   ringed control's span (for ▶, `left >= right` of the ringed one). Comparing centers
     *   was the bug: the pill (0..300 px) has its center to the right of the last chip of
     *   the row (100..140), so ▶ on the last chip jumped to the pill and the row was not
     *   walkable to its end;
     * - the gap that counts is the **travel axis**, plus **double** the gap on the
     *   perpendicular axis (0 when the two spans overlap), so in ▲ the row above in the
     *   same column wins over a row above far to the side, and ◀▶ walk the row the rider is
     *   on. Nothing moves when there is no control in that direction, which is what the top
     *   row / the last chip of a row feels like.
     */
    private fun move(dRow: Int, dCol: Int) {
        val act = activeTargets()
        if (act.isEmpty()) {
            KoveLog.add(
                "mando",
                "modo UI: ${screenName(activeOwner.value)} no registra controles en pantalla",
            )
            return
        }
        val cur = focusedTarget()
        if (cur == null) {
            focused.value = act.first().key
            // The ring was on nothing (the screen in front changed, the chip that was ringed
            // closed), so the line has to name the screen that took it.
            KoveLog.add("mando", "modo UI: foco en ${act.first().label} (${screenName(activeOwner.value)})")
            return
        }
        val cand = act.filter { t ->
            if (t.key == cur.key) return@filter false
            if (dRow != 0) {
                if (dRow > 0) t.top >= cur.bottom else t.bottom <= cur.top
            } else {
                if (dCol > 0) t.left >= cur.right else t.right <= cur.left
            }
        }
        val viewport = viewportOf(cur)
        val tilePageEdge = viewport?.key == RemoteUiKeys.SECTION_TFT_TILES && dRow != 0 &&
            cand.none { viewportOf(it)?.key == RemoteUiKeys.SECTION_TFT_TILES }
        if (cand.isEmpty() || tilePageEdge) {
            // The ring is at the edge of its section: the rows outside the viewport are not
            // composed, so they are not candidates, and the press is a request to bring them
            // in. The section that scrolls is the one that contains the ringed control, and the
            // ring stays on its key: the row that arrives under the ring is the row the rider
            // wants to read, and its bounds re-register when it moves.
            val v = viewport
            if (v != null && v.onScroll(dRow, dCol)) {
                // The section moved: the ringed screen position now shows the row that was
                // outside, so the ring lands on it. A viewport that cannot say which key
                // arrives (the layers panel scrolls in pixels) leaves the ring on its key.
                val land = v.keyAt(cur.key, dRow, dCol)
                val page = v.pageLabel()
                KoveLog.add(
                    "mando",
                    "modo UI: ${v.label} se desplaza ${dirWord(dRow, dCol)}" +
                        (if (page.isNotEmpty()) " ($page)" else ""),
                )
                if (land != null && land != cur.key) {
                    focused.value = land
                    // The ring is named only when the row that arrives is already drawn: the
                    // phone animates the scroll, so the row registers on the next layout pass,
                    // and a log line naming a row that is not on screen yet is not the truth.
                    val name = activeTargets().firstOrNull { it.key == land }?.label
                    if (name != null) {
                        KoveLog.add("mando", "modo UI: foco en $name (${screenName(activeOwner.value)})")
                    }
                }
                return
            }
            if (cand.isEmpty()) {
                KoveLog.add("mando", "modo UI: no hay nada más en esa dirección")
                return
            }
        }
        val next = cand.minByOrNull { t ->
            if (dRow != 0) {
                val travel = if (dRow > 0) t.top - cur.bottom else cur.top - t.bottom
                travel + 2f * maxOf(cur.left - t.right, t.left - cur.right, 0f)
            } else {
                val travel = if (dCol > 0) t.left - cur.right else cur.right - t.left
                travel + 2f * maxOf(cur.top - t.bottom, t.top - cur.bottom, 0f)
            }
        } ?: return
        focused.value = next.key
        KoveLog.add("mando", "modo UI: foco en ${next.label} (${screenName(next.owner)})")
    }

    /** The screen in words, so the log line says where the ring is. */
    private fun screenName(owner: String) = when (owner) {
        OWNER_TFT -> "pantalla de la moto"
        "map" -> "mapa del móvil"
        "main" -> "menú del móvil"
        "" -> "sin pantalla en frente"
        else -> owner
    }

    /** The direction the section scrolled, in words, so the log is the answer the rider reads. */
    private fun dirWord(dRow: Int, dCol: Int) = when {
        dRow > 0 -> "abajo"
        dRow < 0 -> "arriba"
        dCol > 0 -> "a la derecha"
        dCol < 0 -> "a la izquierda"
        else -> ""
    }
}
