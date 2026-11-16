package es.penlopjo.kovenav.core

import kotlinx.coroutines.flow.MutableStateFlow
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
 * The ring is a **key** (`Tráfico`, `card-start`, `res+::place-id`), not a pixel position,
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
     * The screen whose controls the ring walks and `●` fires: `main` (the menu of
     * [MainActivity]), `map` (the overlay of [MapPreviewActivity]) or [OWNER_TFT] (the Kove
     * panel). The ring can only walk what the rider is looking at: the composition of the
     * activity behind keeps running, so without this gate the tiles of the main menu stayed
     * in the focus list while the rider was on the map, and `●` pressed a tile nobody could
     * see. The activity answers this in `onResume`, and the panel takes it when the phone
     * sleeps (see `mirror/TftRemoteUi.kt`).
     */
    val activeOwner = MutableStateFlow("")

    /**
     * Called by an activity in `onPause`/`onStop`: the controls of the screen that is
     * covered go out of the ring, so the list is exactly the visible screen.
     */
    fun dropOwner(owner: String) {
        targets.removeAll { it.owner == owner }
        normalize()
    }

    /**
     * The ringed control, as its **key**. Both screens paint the ring on the control with
     * this key, so the ring the rider sees on the phone is the ring the rider sees on the
     * bike screen, and the key survives the phone going to sleep (the same chip is drawn on
     * the panel, so the ring does not reset when the panel takes control).
     */
    val focused = MutableStateFlow<String?>(null)

    /** Registers, replacing the bounds of a control that is already registered: a layout
     *  pass fires this again, and a scrolling row re-measures its rows. */
    fun register(target: Target) {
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
        focused.value = null
    }

    /** The controls of the screen that is in front, in the order they are drawn. */
    fun activeTargets(): List<Target> = targets.filter { it.owner == activeOwner.value }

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
        if (cand.isEmpty()) {
            KoveLog.add("mando", "modo UI: no hay nada más en esa dirección")
            return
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
}
