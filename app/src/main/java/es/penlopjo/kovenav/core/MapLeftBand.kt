package es.penlopjo.kovenav.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The **left band**: the right edge (in px, in root coordinates) of the widest thing the phone
 * screen hangs from the left edge — today the route line ([RouteLine]), the vertical rail that
 * fills with the ride. The top-left guidance stack (turn card, radar card, progress strip) is a
 * **top** band slot ([MapTopBand]), and the route card is a **bottom** band slot
 * ([MapBottomBand]); the rail is the one surface that runs down the left side, and the camera
 * padding is what keeps the framed route out of it.
 *
 * The same measured rule as the other two bands: each left container publishes its own **right
 * edge** through `onGloballyPositioned`, the slot is cleared when the container leaves the
 * composition, and the band is the **max** of the slots. The padding is the door that moves the
 * visible center to the **right** of the rail: `newLatLngBounds` centers the route bounds in the
 * padded area, so with the old left padding (the safe inset only) the left half of a framed route
 * lands behind the labels the rider is reading.
 *
 * The band is **measured, not budgeted**: the rail width follows the design table, the labels grow
 * with the words of a place name, and no hand-counted dp formula keeps up with what the screen
 * really drew.
 */
object MapLeftBand {

    const val SLOT_LINE = "line"

    private val slots: MutableStateFlow<Map<String, Int>> = MutableStateFlow(emptyMap())
    private val _edgePx = MutableStateFlow(0)

    /** The right edge of the widest left container, in px. 0 = nothing is hung on the left. */
    val edgePx: StateFlow<Int> = _edgePx

    fun setSlot(slot: String, px: Int) {
        val next = slots.value + (slot to px.coerceAtLeast(0))
        if (next == slots.value) return
        slots.value = next
        _edgePx.value = next.values.maxOrNull() ?: 0
    }

    /** The container left the composition: its slot is not on screen, so it is not the band. */
    fun clearSlot(slot: String) {
        val next = slots.value - slot
        if (next == slots.value) return
        slots.value = next
        _edgePx.value = next.values.maxOrNull() ?: 0
    }

    /** The test resets, because the band is process state (the two screens share the process). */
    fun reset() {
        slots.value = emptyMap()
        _edgePx.value = 0
    }
}
