package es.penlopjo.kovenav.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The top band: the bottom edge (in px, in root coordinates) of the tallest thing the phone
 * screen hangs from the top — the layers panel (`🗺`), the search pill with its chips and results,
 * the top-left guidance stack (turn card, radar card), the SDK turn card, and the radar card. The
 * route **line** is not in the top band: it is the left band ([MapLeftBand]), so the top-left stack
 * is not painted as a horizontal strip. The **routes** are not here: `🛣` opens the routes block inside
 * the route card, which hangs at the **bottom** ([MapBottomBand]), so opening `🛣` never pushes a top
 * band down over the map.
 *
 * The camera padding is what turns the map into the **visible area**, and `newLatLngBounds`
 * centers the route bounds in that area: the layers panel is at the top, so a route framed with
 * the old top padding lands under the panel. Measured: the panel of the bike phone (1080x2400 at
 * 450 dpi) measured 300 dp from its 96 dp top offset, so its bottom sat at ~850 px, and the route
 * centered at ~1050 px of 2400 — inside the panel's own rows.
 *
 * The band is **measured, not budgeted**: Compose lays the panel out (`heightIn`), the results
 * list grows with the rows that arrive, the radar card comes and goes, and no hand-counted dp
 * formula keeps up with what the screen really drew. Each top container publishes its own bottom
 * through [androidx.compose.ui.layout.onGloballyPositioned], the slot is cleared when the
 * container leaves the composition, and the padding is the **max** of the slots: the panel closing
 * gives the whole screen back, the results list opening takes part of it.
 *
 * `MapPreviewActivity` collects the band, re-applies the camera padding, and re-frames the route
 * **in planning** (the follow camera owns the frame while guiding, see [MapCentre]).
 */
object MapTopBand {
    const val SLOT_PANEL = "panel"
    const val SLOT_SEARCH_PLANNING = "search-planning"
    const val SLOT_SEARCH_GUIDING = "search-guiding"
    const val SLOT_RADAR = "radar"

    /**
     * el panel de giros del **SDK**: la app pinta su propia carta de giros y la línea de progreso, y
     * ninguna de las dos puede tocar el panel del SDK, que repinta él. La altura la da `trip_pager_container`
     * (carta de giro + siguiente maniobra), el `setPadding` de `applyMapPadding` no la toca, así que el
     * margen de la app sí la respeta, y la banda la mide la app en px de la raíz, en la misma unidad
     * de `MapCentre.topPaddingPx`.
     */
    const val SLOT_SDK = "sdk"
    /** The top-left guidance stack: turn card, radar card. One column, one slot. */
    const val SLOT_GUIDANCE = "guidance"

    private val slots: MutableStateFlow<Map<String, Int>> = MutableStateFlow(emptyMap())
    private val _bandPx = MutableStateFlow(0)

    /** The bottom edge of the tallest top container, in px. 0 = nothing is hanging at the top. */
    val bandPx: StateFlow<Int> = _bandPx

    /** La medida de un slot (`sdk`, `panel`, `guidance`), 0 cuando no está pintado. */
    fun slotPx(slot: String): Int = slots.value[slot] ?: 0

    /**
     * The measured slots as a Flow: a surface that hangs **under** a measured wall (the guiding search
     * pill hangs under the SDK turn card, which the app cannot move) reads this table, so the wall
     * grows and the surface goes down on the next frame. Reading [slotPx] once inside the composition
     * is not enough: the SDK repaints its card, and the pill stays where the last recomposition put it.
     */
    val slotMeasures: StateFlow<Map<String, Int>> = slots

    fun setSlot(slot: String, px: Int) {
        val next = slots.value + (slot to px.coerceAtLeast(0))
        if (next == slots.value) return
        slots.value = next
        _bandPx.value = next.values.maxOrNull() ?: 0
    }

    /** The container left the composition: its slot is not on screen, so it is not the band. */
    fun clearSlot(slot: String) {
        val next = slots.value - slot
        if (next == slots.value) return
        slots.value = next
        _bandPx.value = next.values.maxOrNull() ?: 0
    }

    /** The test resets, because the band is process state (the two screens share the process). */
    fun reset() {
        slots.value = emptyMap()
        _bandPx.value = 0
    }
}
