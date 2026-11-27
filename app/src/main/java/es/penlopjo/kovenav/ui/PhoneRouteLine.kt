package es.penlopjo.kovenav.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import es.penlopjo.kovenav.core.LineMark
import es.penlopjo.kovenav.core.MapLeftBand
import es.penlopjo.kovenav.core.PositionArrow
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.ui.theme.KoveElev
import es.penlopjo.kovenav.ui.theme.KovePal
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.KoveType

/**
 * The **route line**: the vertical rail hung on the **left** of the map. The line is the whole
 * route, painted cyan (CartoDroid's `colorAccent`) **from the bottom (the start) up to the rider**, and
 * every mark that lies **beside the road ahead** gets a tick at its km and a label with the km that
 * **remain** to it (`⛽ 2,4 km`, `📷 950 m`). **The rail runs bottom-to-top**: the rider **arrow** climbs as
 * the ride advances, and the `🏁` waits at the top row (see `RouteLine.slotOf`), which is how the rider
 * asked for it (2026-11-23): reading a progress bar that fills downwards put the road ahead below the
 * thumb. The head says how far the ride is, and the rail rows are the only letters of the card: the card
 * paints **no POI summary under the rail** (the rider took it out on 2026-11-23), so one glance answers
 * "how far is left and what do I pass" without opening a card and without the SDK's footer, which the app
 * does not own.
 *
 * It is a **read-only** surface: it registers no ring key, and the door of the radar watch stays the
 * `📷` tile of the layers panel ([es.penlopjo.kovenav.core.RemoteUiKeys.LAYERS_RADAR_WATCH]). What
 * it paints is the **ticked POI kinds** (`KoveRuntime.roadPoiCats`, the rows of Ajustes) plus the
 * waypoints and the destination, filtered by [RouteLine] (ahead of the rider, ≤ 1,0 km of asphalt,
 * facing radars, capped).
 *
 * The rail publishes its **right edge** to [MapLeftBand] as the phone measures it, and the camera
 * padding pays that room (`MapCentre.leftPaddingPx` in `applyMapPadding`), so `newLatLngBounds`
 * centers a framed route to the **right** of the labels, not behind them. The height is the room
 * [MapCentre.railHeightPx] measures **between** the top band and the route card, so the rail never
 * reaches the SDK's footer, and never runs behind the route card.
 *
 * **Physical test required**: the rail hangs on the left of a 600x1024 TFT at 320 dpi, the labels
 * are read at a distance, and the fill must be seen moving with the ride.
 */
@Composable
internal fun PhoneRouteLine(marks: List<LineMark>, totalKm: Double, kmNow: Double?, railHdp: Int, night: Boolean) {
    val pal = kovePalNow(night)
    val fill = RouteLine.fillFrac(kmNow, totalKm)
    Column(
        modifier = Modifier
            .width(KoveSize.LINE_W.dp)
            .height(railHdp.dp)
            .koveSurface(
                radius = KoveShape.CARD,
                elev = KoveElev.CARD,
                stroke = KoveStroke.ACCENT,
                accent = pal.accent,
                fill = pal.fill,
            )
            // The slot is measured on the **card** node (before the padding), so the camera pays the
            // outer edge the rider sees, not the inner box of the labels.
            .leftBandSlot(MapLeftBand.SLOT_LINE)
            .padding(horizontal = KoveSpace.LINE_PAD.dp, vertical = KoveSpace.LINE_PAD.dp)
            .leftBandSlot(MapLeftBand.SLOT_LINE),
        verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
    ) {
        val kmNowV = kmNow
        Text(
            if (kmNowV != null) "${"%.1f".format(kmNowV)} km de ${"%.1f".format(totalKm)}"
            else "${"%.1f".format(totalKm)} km de ruta",
            style = KoveType.cardTitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            // The rail's room is what this Box measured, not a dp budget: the lay is computed in the
            // same unit the labels are drawn in, so the same two marks drop the same way here and on
            // the Kove panel (whose rail is shorter).
            val railH = maxHeight.value.toInt()
            val rowH = KoveSize.BAR_ROW.toInt()
            val placed = RouteLine.lay(marks, totalKm, railH, rowH, RouteLine.origin(kmNow, totalKm))
            val railW = KoveSize.MARK_R.dp * 2f
            Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp)) {
                Canvas(modifier = Modifier.width(railW).fillMaxHeight()) {
                    val cx = size.width / 2f
                    val h = size.height
                    val bar = KoveSize.BAR_H.dp.toPx()
                    // **La barra va del centro de la salida al centro de la llegada** (la petición del rider
                    // del 2026-11-27): `RouteLine.barTop` / `barBottom`. Pintarla de `0` a `h` la hacía salir
                    // por encima de la `🏁` y por debajo de la salida.
                    val top = RouteLine.barTop(railH, rowH).dp.toPx()
                    val bottom = RouteLine.barBottom(railH, rowH).dp.toPx()
                    drawLine(
                        pal.outline,
                        Offset(cx, top),
                        Offset(cx, bottom),
                        strokeWidth = bar,
                        cap = StrokeCap.Round,
                    )
                    if (fill > 0f) {
                        // El llenado **arranca en el centro de la salida** (`RouteLine.fillHead`), y la
                        // **flecha** del rider vive en la cabeza de ese llenado: km 0 = el centro de la
                        // salida, `🏁` = el centro de la llegada. La flecha apunta hacia arriba (la dirección
                        // que la ruta sube), así que dice *dónde está el rider* **y** *hacia dónde va la línea*
                        // (la petición del rider del 2026-11-29: el punto de la línea, sustituido por la flecha).
                        val y = RouteLine.fillHead(kmNow, totalKm, railH, rowH).dp.toPx()
                        drawLine(pal.accent, Offset(cx, bottom), Offset(cx, y), strokeWidth = bar, cap = StrokeCap.Round)
                        val a = KoveSize.ARROW.dp.toPx()
                        val pts = PositionArrow.scaled(cx, y, a)
                        val arrow = Path().apply {
                            moveTo(pts[0].first, pts[0].second)
                            pts.drop(1).forEach { lineTo(it.first, it.second) }
                            close()
                        }
                        drawPath(arrow, pal.accent)
                    }
                    placed.forEach { p ->
                        // `lay` answers **dp** (the same number the labels hang at, `p.y.dp`), and the
                        // canvas draws in **px**, so the mark goes to the centre of its row in px
                        val y = p.y.dp.toPx() + rowH.dp.toPx() / 2f
                        val r = KoveSize.MARK_R.dp.toPx() / 2f
                        drawCircle(colorOf(p.mark, pal), r, Offset(cx, y))
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    placed.forEach { p ->
                        Row(
                            modifier = Modifier
                                .offset(y = p.y.dp)
                                .fillMaxWidth()
                                .height(KoveSize.BAR_ROW.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
                        ) {
                            Text(
                                RouteLine.tag(p.mark),
                                style = KoveType.meta,
                                color = colorOf(p.mark, pal),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        // The card paints **no POI summary under the rail** (the rider took it out of the line on
        // 2026-11-23): the rail is the scale, and the rail rows are the only letters of the card. What
        // the scale drops is not painted here; it goes to the field log (`N caída(s)`), and the mark
        // lives in the map pin and in the chips row.
    }
}

/**
 * The tick and label colour of a kind: the **semantics** of the palette, not a pigment. A radar is
 * attention (`warn`, CartoDroid's flash yellow), the destination is attention, a POI of the corridor
 * is an action (`accent`, the cyan), a waypoint is the route itself (the primary ink).
 */
private fun colorOf(m: LineMark, pal: KovePal): Color = when (m.kind) {
    RouteLine.DEST, "radar" -> pal.warn
    RouteLine.WP -> pal.ink
    else -> pal.accent
}

/**
 * Publishes the **right edge** of this container (px, root coordinates) as one slot of the left band
 * ([MapLeftBand]), and clears the slot when the container leaves the composition. Measured, never
 * budgeted: the labels grow with the words of a place name, and the camera padding reads the px the
 * screen measured (see [MapLeftBand] and `MapCentre.leftPaddingPx`).
 */
@Composable
private fun Modifier.leftBandSlot(slot: String): Modifier {
    DisposableEffect(slot) {
        onDispose { MapLeftBand.clearSlot(slot) }
    }
    return this.onGloballyPositioned { coords ->
        MapLeftBand.setSlot(slot, coords.boundsInRoot().right.toInt())
    }
}
