package es.penlopjo.kovenav.ui
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.ui.theme.KoveElev
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.ui.theme.KoveScroll

/**
 * The routes panel: `🛣` of the right tile column, as a **sibling** of the button column pinned
 * `TopEnd`, exactly where `🗺` puts the layers panel ([LayersPanel]). One slot, one panel open at
 * a time — the rule lives in [KoveState].
 *
 * The panel owns the route list: `Calcular` and the rows of the routes the SDK computed for the
 * same stops (see [VariantsSection]). It is openable **while guiding**, so a route can be swapped
 * mid-ride with one panel open; the route card is planning-only, so before this panel the rider
 * had no door to the routes once the trip had started.
 *
 * The routing knobs are not in this panel: the route type is the one-choice block of the Ajustes
 * form (see [RouteType]), and pressing a row of this list moves that block to the type the row
 * was computed with and **draws that route in full on the map**. `Calcular` asks for the 4 types on
 * the same stops, every one drawn with its alternates, and the map ends on the chosen type.
 * Pressing a row never starts guidance: `Seguir ruta` of the route card (or of the bike panel) is
 * the door that starts it, and it runs the route the row left selected.
 *
 * The ring ids carry the `routes` prefix: the rows of the route card (prefix `card`) can be on
 * screen at the same time as the rows of the panel, and one id for two rows is the bug the `id`
 * parameter of [MapChip] exists to kill.
 *
 * Same budget as the layers panel: the width is the width the phone has (the tile column owns the
 * right edge), the height is the room left above the button column, and the content scrolls inside
 * it, so opening the routes can never push `N ◎ + − 🗺 🛣 📍` off the screen.
 */
@Composable
internal fun RoutesPanel(
    variants: List<RouteVariant>,
    variantsBusy: Boolean,
    /** The key of the route type the Ajustes block is on, so the row of the active route gets `✓`. */
    activeKey: String,
    onCalcVariants: () -> Unit,
    onPickVariant: (RouteVariant) -> Unit,
    /** The screen room the panel is allowed to take (see the layout note in [PhoneMapScreen]). */
    maxW: Dp,
    maxH: Dp,
) {
    val routesScroll = rememberScrollState()
    RemoteUiScrollColumn(
        RemoteUiKeys.SECTION_ROUTES,
        "panel de rutas",
        routesScroll,
        with(LocalDensity.current) { 44.dp.toPx().toInt() },
        modifier = Modifier
            .widthIn(max = maxW.coerceAtMost(340.dp))
            .heightIn(max = maxH),
    ) {
        Column(
            modifier = Modifier
                // The panel is the sheet language, the same as the layers panel: one radius,
                // one hairline, one fill, so the two panels in the same slot read as one family.
                .koveSurface(
                    radius = KoveShape.PANEL,
                    elev = KoveElev.PANEL,
                    fill = kovePalNow().fill,
                )
                .padding(KoveSpace.PAD.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
        ) {
            // The head names what the panel is the door of, in words: the tile is a glyph, and a
            // rider who opens it with the ring reads the line, not the glyph.
            Text(
                KoveType.head("Rutas de estos stops"),
                style = KoveType.section,
                color = kovePalNow().accent,
            )
            VariantsSection(
                variants,
                variantsBusy,
                activeKey,
                onCalcVariants,
                onPickVariant,
                // Ring ids of the panel, so the rows of the route card (which can be on screen at
                // the same time) are not mixed with these.
                RemoteUiKeys.PREFIX_ROUTES,
            )
        }
    }
}

/**
 * The routes of a destination: the 4 route types of the Ajustes block, each computed on the
 * **same** stops, with the km and the minutes the SDK reported for it, and `✓` on the type the
 * Ajustes block is on.
 *
 * `Calcular` asks the SDK for 4 route computations on the same waypoints, chained (the SDK
 * answers one `setDestinations` at a time). The Navigation SDK publishes no list of the routes it
 * found, so a route type is a route computed with the two avoids of that type (see [RouteType]).
 * The `Alternativas` switch of the SDK (the gray lines on the map) is **not** in this section: it
 * lives in the Ajustes block, next to the route types.
 *
 * Pressing a row moves the Ajustes block to that type and draws that route on the map; it does not
 * start guidance (`Seguir ruta` is the door that starts it). The section is drawn in the route card
 * (planning, prefix `card`) and in the routes panel (prefix `routes`, openable **while guiding**),
 * so a route can be swapped mid-ride, and the two copies are two keys of the ring.
 */
@Composable
internal fun VariantsSection(
    variants: List<RouteVariant>,
    busy: Boolean,
    activeKey: String,
    onCalc: () -> Unit,
    onPick: (RouteVariant) -> Unit,
    /** The ring ids carry a prefix: this section is drawn in the route card **and** in the routes
     *  panel, and the two can be on screen at the same time, so one id would be two rows (see the
     *  `id` parameter of [MapChip]).
     */
    prefix: String,
) {
    val pal = kovePalNow()
    Row(
        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Rutas por tipo (${variants.size})",
            style = KoveType.caption,
            color = pal.soft,
            modifier = Modifier.weight(1f),
        )
        Text(
            "Calcular",
            style = KoveType.bodyBold,
            color = pal.accent,
            maxLines = 1,
            modifier = Modifier
                .remoteUiTarget(RemoteUiKeys.calc(prefix), "Calcular rutas", onCalc)
                .background(pal.accentSoft, RoundedCornerShape(KoveShape.CHIP.dp))
                .remoteUiRing(RemoteUiKeys.calc(prefix), KoveShape.CHIP.dp)
                .clickable(onClick = onCalc)
                .padding(horizontal = KoveSpace.MD.dp, vertical = KoveSpace.SM.dp),
        )
    }
    if (busy) {
        Text(
            "pidiendo rutas al SDK…",
            style = KoveType.caption,
            color = pal.soft,
        )
    }
    if (variants.isNotEmpty()) {
        val varState = rememberLazyListState()
        RemoteUiLazyColumn(
            RemoteUiKeys.sectionVariants(prefix),
            "rutas alternativas",
            varState,
            rowsOf = { RemoteUiKeys.rowsOfVariants(prefix, variants) },
            modifier = Modifier.heightIn(max = KoveScroll.MIN.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            items(variants) { v ->
                val active = v.key == activeKey
                val varId = RemoteUiKeys.variant(prefix, v.key)
                Row(
                    modifier = Modifier
                        .remoteUiTarget(
                            varId,
                            if (v.ok) "${RouteVariants.kmOf(v.meters)} ${RouteVariants.label(v.type)}"
                            else v.status,
                            { onPick(v) },
                        )
                        .fillMaxWidth()
                        .remoteUiRing(varId, KoveShape.ACTION.dp)
                        .clickable { onPick(v) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        // The two numbers the SDK reports for this route. A route the SDK refused
                        // is named by its status, so `NO_ROUTE_FOUND` reads as the answer it is,
                        // not as a route of 0 km.
                        Text(
                            if (v.ok) "${RouteVariants.kmOf(v.meters)} · ${RouteVariants.minOf(v.seconds)}"
                            else v.status,
                            style = KoveType.bodyBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            RouteVariants.label(v.type),
                            style = KoveType.meta,
                            color = pal.soft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // `✓` is the type the Ajustes block is on; pressing a row moves that block to
                    // the type of the row, so the check answers "which of these am I riding".
                    Text(
                        if (active) "✓" else if (v.ok) "usar" else "—",
                        style = KoveType.caption,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) pal.ok else pal.accent,
                    )
                }
            }
        }
        // No help line and no page sentence under the rows. The rider reads the routes **on the
        // map** (the sweep paints them in full), and the page of the section is not a sentence: ▲▼
        // at the edge of the list bring the rows in, the rows that arrive are the page the rider
        // sees, and the log line (`KoveScrollLog`) is the diagnosis, not a caption. The last row of
        // the list was the row that got clipped by the Kove HUD strip on the bike panel, and this
        // panel shares its slot and its height with the layers card.
    } else if (!busy) {
        // The sweep takes the **route card as it is now**, so `Calcular` works before guidance: the
        // routes of the stops on screen are compared, and painted, without a trip started.
    }
}
