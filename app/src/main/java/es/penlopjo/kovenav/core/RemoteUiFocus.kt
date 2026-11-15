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
 * action of the ringed control. The ring is painted on the phone **and** the panel,
 * because both screens read [focused].
 *
 * Registration is self-managing: the control registers on attach and unregisters on
 * detach, so the focus list is exactly what the rider sees, with no manual table to keep
 * in sync when a card closes.
 */
object RemoteUiFocus {

    /** One control the remote can ring and activate. `row`/`col` are the position in the
     *  grid the rider scans with ▲▼◀▶ (row 0 = the top of the screen). */
    data class Target(
        val id: String,
        val label: String,
        val row: Int,
        val col: Int,
        val onActivate: () -> Unit,
    )

    private val targets = CopyOnWriteArrayList<Target>()

    /** The ringed control, as its id. The UI paints a border + the label on it. */
    val focused = MutableStateFlow<String?>(null)

    fun register(target: Target) {
        if (targets.none { it.id == target.id }) targets.add(target)
        if (focused.value == null) focused.value = target.id
    }

    fun unregister(id: String) {
        targets.removeAll { it.id == id }
        if (focused.value == id) focused.value = targets.firstOrNull()?.id
    }

    /** The ringed control, `null` when nothing is on screen. */
    fun focusedTarget(): Target? = targets.firstOrNull { it.id == focused.value }

    fun activate() {
        val t = focusedTarget()
        if (t == null) {
            KoveLog.add("mando", "modo UI: no hay controles que accionar en pantalla")
            return
        }
        runCatching { t.onActivate() }.onFailure { e ->
            KoveLog.add("mando", "${t.label} falló: ${e.message}")
        }
    }

    fun moveUp() = move(-1, 0)

    fun moveDown() = move(1, 0)

    fun moveLeft() = move(0, -1)

    fun moveRight() = move(0, 1)

    /** Moves the ring. ▲▼ scan the whole list in visual order (row first), ◀▶ scan inside
     *  the row of the ringed control, so a long row of chips is walkable and a card below
     *  is reachable with ▼. */
    private fun move(dRow: Int, dCol: Int) {
        if (targets.isEmpty()) {
            KoveLog.add("mando", "modo UI: la app aún no registra controles en pantalla")
            return
        }
        val ordered = targets.sortedWith(compareBy({ it.row }, { it.col }))
        val cur = focusedTarget()
        val next = if (dCol == 0) {
            val i = ordered.indexOfFirst { it.id == cur?.id }
            ordered.getOrNull((i + dRow).coerceIn(0, ordered.size - 1))
        } else {
            val sameRow = ordered.filter { it.row == cur?.row }
            val i = sameRow.indexOfFirst { it.id == cur?.id }
            sameRow.getOrNull((i + dCol).coerceIn(0, sameRow.size - 1))
        } ?: return
        focused.value = next.id
        KoveLog.add("mando", "modo UI: foco en ${next.label}")
    }
}
