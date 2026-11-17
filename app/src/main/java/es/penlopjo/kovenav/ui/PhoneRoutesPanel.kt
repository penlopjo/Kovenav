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
import es.penlopjo.kovenav.ui.theme.GoogleBlue
import es.penlopjo.kovenav.ui.theme.GoogleBlueSoft
import es.penlopjo.kovenav.ui.theme.GoogleGreen
import es.penlopjo.kovenav.ui.theme.PillDark
import es.penlopjo.kovenav.ui.theme.PillLight
import es.penlopjo.kovenav.ui.theme.SubtleDark
import es.penlopjo.kovenav.ui.theme.SubtleLight

/**
 * The routes panel: `🛣` of the right tile column, as a **sibling** of the button column pinned
 * `TopEnd`, exactly where `🗺` puts the layers panel ([LayersPanel]). One slot, one panel open at
 * a time — the rule lives in [KoveState].
 *
 * The panel owns the route list: `Calcular`, `Alternativas` and the rows of the routes the SDK
 * computed for the same stops (see [VariantsSection]). It is openable **while guiding**, so a route
 * can be swapped mid-ride with one panel open; the route card is planning-only, so before this
 * panel the rider had no door to the routes once the trip had started.
 *
 * The ring ids carry the `routes` prefix: the rows of the route card (prefix `card`) can be on
 * screen at the same time as the rows of the panel, and one id for two rows is the bug the `id`
 * parameter of [MapChip] exists to kill.
 *
 * Same budget as the layers panel: the width is the width the phone has (the tile column owns the
 * right edge), the height is the room left above the button column, and the content scrolls inside
 * it, so opening the routes can never push `N ◎ + − 🗺 📍` off the screen.
 */
@Composable
internal fun RoutesPanel(
    night: Boolean,
    variants: List<RouteVariant>,
    variantsBusy: Boolean,
    showAlt: Boolean,
    /** The flags key of the route the chips are on, so the row of the active route gets `✓`. */
    activeKey: String,
    onCalcVariants: () -> Unit,
    onPickVariant: (RouteVariant) -> Unit,
    onShowAlt: () -> Unit,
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
                .background(if (night) PillDark else PillLight, RoundedCornerShape(18.dp))
                .border(1.dp, if (night) SubtleDark else SubtleLight, RoundedCornerShape(18.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // The head names what the panel is the door of, in words: the tile is a glyph, and a
            // rider who opens it with the ring reads the line, not the glyph.
            Text(
                "Rutas de estos stops",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = if (night) SubtleDark else GoogleBlue,
            )
            VariantsSection(
                variants,
                variantsBusy,
                showAlt,
                activeKey,
                night,
                onCalcVariants,
                onPickVariant,
                onShowAlt,
                // Ring ids of the panel, so the rows of the route card (which can be on screen at
                // the same time) are not mixed with these.
                RemoteUiKeys.PREFIX_ROUTES,
            )
        }
    }
}

/**
 * The alternatives of a destination: the routes the SDK computed for the **same** stops with the
 * three knobs (moto / autovías / peajes), each with the km and the minutes the SDK reported for
 * it, and `✓` on the route the chips are on.
 *
 * `Calcular` asks the SDK for up to 4 route computations on the same waypoints, chained (the SDK
 * answers one `setDestinations` at a time). The Navigation SDK publishes no list of the routes it
 * found, so an alternative is a route computed with other knobs: this app probes them and keeps
 * the numbers, and `Alternativas` is the SDK's own switch that paints Google Maps' gray lines on
 * the map so the rider sees the **shape** of the alternates, not only the kilometres.
 *
 * Pressing a row moves the chips to that route and re-computes the guided route. The section is
 * drawn in the route card (planning, prefix `card`) and in the routes panel (prefix `routes`,
 * openable **while guiding**), so a route can be swapped mid-ride, and the two copies are two
 * keys of the ring.
 */
@Composable
internal fun VariantsSection(
    variants: List<RouteVariant>,
    busy: Boolean,
    showAlt: Boolean,
    activeKey: String,
    night: Boolean,
    onCalc: () -> Unit,
    onPick: (RouteVariant) -> Unit,
    onShowAlt: () -> Unit,
    /** The ring ids carry a prefix: this section is drawn in the route card **and** in the routes
     *  panel, and the two can be on screen at the same time, so one id would be two rows (see the
     *  `id` parameter of [MapChip]).
     */
    prefix: String,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Rutas alternativas (${variants.size})",
            fontSize = 11.sp,
            color = if (night) SubtleDark else SubtleLight,
            modifier = Modifier.weight(1f),
        )
        MapChip("Alternativas", showAlt, night, id = RemoteUiKeys.alt(prefix), onClick = onShowAlt)
        Text(
            "Calcular",
            fontSize = 12.sp,
            color = GoogleBlue,
            maxLines = 1,
            modifier = Modifier
                .remoteUiTarget(RemoteUiKeys.calc(prefix), "Calcular rutas", onCalc)
                .background(GoogleBlueSoft, RoundedCornerShape(14.dp))
                .remoteUiRing(RemoteUiKeys.calc(prefix), 14.dp)
                .clickable(onClick = onCalc)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
    if (busy) {
        Text(
            "pidiendo rutas al SDK…",
            fontSize = 10.sp,
            color = if (night) SubtleDark else SubtleLight,
        )
    }
    if (variants.isNotEmpty()) {
        val varState = rememberLazyListState()
        RemoteUiLazyColumn(
            RemoteUiKeys.sectionVariants(prefix),
            "rutas alternativas",
            varState,
            rowsOf = { RemoteUiKeys.rowsOfVariants(prefix, variants) },
            modifier = Modifier.heightIn(max = 120.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(variants) { v ->
                val active = v.flags.key == activeKey
                val varId = RemoteUiKeys.variant(prefix, v.flags.key)
                Row(
                    modifier = Modifier
                        .remoteUiTarget(
                            varId,
                            if (v.ok) "${RouteVariants.kmOf(v.meters)} ${RouteVariants.label(v.flags)}"
                            else v.status,
                            { onPick(v) },
                        )
                        .fillMaxWidth()
                        .remoteUiRing(varId, 10.dp)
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
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            RouteVariants.label(v.flags),
                            fontSize = 10.sp,
                            color = if (night) SubtleDark else SubtleLight,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // `✓` is the route the chips are on; pressing a row moves the chips to that
                    // route, so the check answers "which of these am I riding".
                    Text(
                        if (active) "✓" else if (v.ok) "usar" else "—",
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) GoogleGreen else GoogleBlue,
                    )
                }
            }
        }
        RemoteUiScrollHint(varState, night, "rutas alternativas")
        Text(
            "tocar una ruta la pone y arranca la guía · Alternativas pinta las líneas grises",
            fontSize = 10.sp,
            color = if (night) SubtleDark else SubtleLight,
        )
    } else if (!busy) {
        // The sweep takes the **route card as it is now**, so `Calcular` works before guidance:
        // the routes of the stops on screen are compared without a trip started.
        Text(
            "Calcular compara las rutas de estos stops · tocar una arranca la guía",
            fontSize = 10.sp,
            color = if (night) SubtleDark else SubtleLight,
        )
    }
}
