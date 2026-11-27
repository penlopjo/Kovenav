package es.penlopjo.kovenav.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The **bottom band**: the top edge (in px, root coordinates) of the thing the phone screen hangs
 * from the bottom. Today that is the **route card** — the only route surface, anchored bottom-left
 * in planning **and** guiding, `heightIn(max = cardH)` wide 0.78 of the screen — which grows when
 * `🛣` opens the routes block (`Calcular` + the 4 rows of the types) inside it, and grows again when
 * the POI list of the corridor opens inside it.
 *
 * The camera padding is a rectangle, and the side paid today is the SDK footer (168 dp + the nav
 * bar, measured). The card is not in that side, so a route the rider asked to see whole can be
 * drawn **behind** the card: the line the rider wanted is under a card of stops, and the rider
 * reads the card, not the road. So the card's measured edge belongs to the bottom padding — the
 * room the padding has to pay from the bottom edge is `screen height - card top`, and the padding
 * is the max of that room and the footer.
 *
 * The **SDK time/arrival card** (`nav_sheet_content`, the bottom bar with `33 min · 36 km · 16:34`)
 * is the other slot: its measured top is the wall the route line stops at, so the rail does not run
 * behind the SDK's ETA/arrival panel. The card closes at arrival (`■` stops guidance), so the slot is
 * cleared and the room comes back.
 *
 * **The top edge, not the bottom edge**: the card hangs at the bottom, so the bottom edge of the
 * card measures the gap under it (the 16 dp of padding), which is not the room the card takes. The
 * room the route has to clear is from the card's **top** down to the bottom of the screen, and the
 * frame the camera asks for has to land above it.
 *
 * Measured, never budgeted: the card's height is what the results list leaves, its POI section
 * opens and closes, its rows come and go with the route, and no dp formula keeps up with what the
 * screen ended up drawing. Each container publishes its top through
 * [androidx.compose.ui.layout.onGloballyPositioned], the slot is cleared when the container leaves
 * the composition, and the band is the **min** of the slots (the topmost edge is the tallest room).
 * `-1` is the empty band: nothing is hanging at the bottom, so the footer is the padding.
 *
 * [MapPreviewCamera] collects the band, re-applies the padding, and re-frames the route **in
 * planning** (the follow camera owns the frame while guiding, as always).
 *
 * The top band ([MapTopBand]) is the same rule on the other side: the layers panel, the pill, the
 * radar card, the strip. The two bands are the walls the framed route has to fit between, and the
 * routes block is in the **bottom** wall (it lives inside the card), never in the top.
 */
object MapBottomBand {

    const val SLOT_ROUTE_CARD = "route-card"
    /** **La carta de telemetría** (A35, la petición del rider del 2026-11-27): `Bat`, `Aut`, `Comb`, pegada al
     *  borde de abajo a la izquierda, y la carta de ruta **apilada encima**. Las dos cuelgan del borde, así que
     *  la banda es el **min** de los dos slots, y el padding de la cámara paga la franja entera. */
    const val SLOT_TELEMETRY = "telemetry"
    /** la carta de tiempo / llegada del SDK: su borde de arriba medido, en px de la raíz. */
    const val SLOT_SDK = "sdk"

    private val slots: MutableStateFlow<Map<String, Int>> = MutableStateFlow(emptyMap())
    private val _topPx = MutableStateFlow(-1)

    /** The top edge of the tallest bottom container, in px. `-1` = nothing hangs at the bottom. */
    val topPx: StateFlow<Int> = _topPx

    /** The room a slot takes from the bottom edge of a screen of `screenPx`. 0 when no band. */
    fun roomPx(topPx: Int, screenPx: Int): Int = if (topPx < 0) 0 else screenPx - topPx

    /** La medida de un slot (`route-card`, `sdk`), `-1` cuando no está pintado. */
    fun slotPx(slot: String): Int = slots.value[slot] ?: -1

    fun setSlot(slot: String, px: Int) {
        val next = slots.value + (slot to px.coerceAtLeast(0))
        if (next == slots.value) return
        slots.value = next
        _topPx.value = next.values.minOrNull() ?: -1
    }

    /** The container left the composition: its slot is not on screen, so it is not the band. */
    fun clearSlot(slot: String) {
        val next = slots.value - slot
        if (next == slots.value) return
        slots.value = next
        _topPx.value = next.values.minOrNull() ?: -1
    }

    /** The test resets, because the band is process state (the two screens share the process). */
    fun reset() {
        slots.value = emptyMap()
        _topPx.value = -1
    }
}
