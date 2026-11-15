package es.penlopjo.kovenav.core

import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The focus ring of the QXS-001 remote.
 *
 * The TFT panel window is `FLAG_NOT_FOCUSABLE | FLAG_NOT_TOUCHABLE` (see [TftWindow]),
 * so the system never routes key events to it, and the accessibility tree has nothing to
 * focus on that display. The focus is therefore KoveNav's own: the UI registers the
 * controls that are on screen, the remote moves a ring over that list, and `●` runs the
 * action of the ringed control.
 *
 * Registration is self-managing (see `ui/RemoteUiCompose.kt`): the control registers
 * itself on layout and unregisters on detach, so the focus list is exactly what the rider
 * sees, with no manual table to keep in sync when a card closes. A chip that is not drawn
 * (off the scroll viewport) is not composed, so it is not in the list: that is the property
 * that makes the ring walkable on the chip row, the results list, the layers panel and the
 * route card with one rule.
 *
 * Positions are the measured bounds (`onGloballyPositioned`), not a `row`/`col` grid: the
 * controls live in lazy rows and columns, so a fixed grid would be a table to maintain.
 * The ring moves to the nearest control in the direction pressed.
 */
object RemoteUiFocus {

    /** One control the remote can ring and activate, with its measured bounds in window
     *  pixels (`left`/`top`/`right`/`bottom`). */
    data class Target(
        val id: String,
        val label: String,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val onActivate: () -> Unit,
    )

    private val targets = CopyOnWriteArrayList<Target>()

    /**
     * The screen whose controls are registered: `main` (the menu of [MainActivity]), `map`
     * (the overlay of [MapPreviewActivity]) or `""` when KoveNav is not in front. The ring
     * can only walk what the rider is looking at: the composition of the activity behind
     * keeps running, so without this gate the tiles of the main menu stayed in the focus
     * list while the rider was on the map, and `●` pressed a tile nobody could see. The
     * activity answers this in `onResume` (see `ui/RemoteUiCompose.kt`).
     */
    val activeOwner = MutableStateFlow("")

    /**
     * Called by an activity in `onPause`: the controls of the screen that is covered go out
     * of the ring, so the list is exactly the visible screen.
     */
    fun dropOwner(owner: String) {
        targets.removeAll { it.id.startsWith("$owner::") }
        if (focused.value?.startsWith("$owner::") == true) focused.value = targets.firstOrNull()?.id
    }

    /** The ringed control, as its id. The UI paints a border + the label on it. */
    val focused = MutableStateFlow<String?>(null)

    /** Registers, replacing the bounds of a control that is already registered: a layout
     *  pass fires this again, and a scrolling row re-measures its rows. The id is namespaced
     *  by the screen that owns the control, so the two screens never share an id. */
    fun register(target: Target) {
        val i = targets.indexOfFirst { it.id == target.id }
        if (i >= 0) targets[i] = target else targets.add(target)
        if (focused.value == null) focused.value = target.id
    }

    fun unregister(id: String) {
        targets.removeAll { it.id == id }
        if (focused.value == id) focused.value = targets.firstOrNull()?.id
    }

    fun clear() {
        targets.clear()
        focused.value = null
    }

    /** The ringed control, `null` when nothing is on screen. */
    fun focusedTarget(): Target? = targets.firstOrNull { it.id == focused.value }

    fun activate() {
        val t = focusedTarget()
        if (t == null) {
            KoveLog.add("mando", "modo UI: no hay controles que accionar en pantalla")
            return
        }
        // The press is named: the rider reads this log in the field, and the line has to
        // say which control `●` fired (the label is the word on the chip).
        KoveLog.add("mando", "modo UI: ● acciona ${t.label}")
        runCatching { t.onActivate() }.onFailure { e ->
            KoveLog.add("mando", "${t.label} falló: ${e.message}")
        }
    }

    /**
     * Puts the ring on the first control of the screen and names it in the log. Entering
     * UI mode must leave the ring **drawn**: the ring is painted on the phone, so if it is
     * on nothing, a rider looking at the bike screen sees a dead remote until the first
     * ▲▼◀▶, and the mode line in the log named no control.
     */
    fun ringTheFirst() {
        val t = focusedTarget() ?: targets.firstOrNull() ?: return
        focused.value = t.id
        KoveLog.add("mando", "modo UI: anillo en ${t.label}")
    }

    fun moveUp() = move(-1, 0)

    fun moveDown() = move(1, 0)

    fun moveLeft() = move(0, -1)

    fun moveRight() = move(0, 1)

    /**
     * Moves the ring to the **nearest** control in the pressed direction, measured on the
     * measured bounds, not on centers.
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
        if (targets.isEmpty()) {
            KoveLog.add("mando", "modo UI: la app aún no registra controles en pantalla")
            return
        }
        val cur = focusedTarget()
        if (cur == null) {
            focused.value = targets.first().id
            KoveLog.add("mando", "modo UI: foco en ${targets.first().label}")
            return
        }
        val cand = targets.filter { t ->
            if (t.id == cur.id) return@filter false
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
        focused.value = next.id
        KoveLog.add("mando", "modo UI: foco en ${next.label}")
    }
}
