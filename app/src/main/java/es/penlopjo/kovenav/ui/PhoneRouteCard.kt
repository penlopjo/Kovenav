package es.penlopjo.kovenav.ui
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.RadarAhead
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.ProgressMark
import es.penlopjo.kovenav.core.RouteProgress
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoutingFlags
import es.penlopjo.kovenav.core.RoadPois
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.ui.kovePalNow

/** The route card: **the one and only route surface**, anchored bottom-left on the phone and
 *  painted in planning **and** guiding (see the layout note in [PhoneMapScreen]). It carries the
 *  waypoints in order (last = destination), the POIs found in the corridor of the route, the
 *  radars of the corridor (the OSM census, read-only: a camera is an alert, not a stop), and —
 *  with `🛣` open — `Calcular` and the rows of the 4 route types (see [VariantsSection]).
 *
 *  The `🛣` routes **panel** is gone: a card and a panel that showed the same list gave the ring
 *  two `Calcular` keys, two sets of row keys and the Kove screen two painted surfaces answering
 *  the same rider in two words. One card, one prefix `card`, one door per control.
 *
 *  The routing knobs are **not** in this card: the route type is the one-choice block of the
 *  Ajustes form (see [RouteType]), and the old chips `Moto`, `Sin autovías`, `Sin peajes` and
 *  `Alternativas` are retired with it. */
@Composable
internal fun RouteCard(
    route: List<Prediction>,
    night: Boolean,
    poiCats: Set<String>,
    roadPois: List<RoadPoi>,
    radars: List<RadarOnRoute>,
    radarWatch: Boolean,
    /** `📍` opens/closes **both** POI lists of the card: the groups (the category chips)
     *  and the individual POIs (with the radar rows, searched on the same corridor). */
    poisOpen: Boolean,
    /** `🛣` opens the routes block **inside this card** (`Calcular` and the rows of the 4 route
     *  types), in planning **and** guiding: swapping a route mid-ride is one press of the same tile,
     *  and the block is the only tenant of the routes door (the routes panel is gone; the SDK's
     *  `Alternativas` switch lives in the Ajustes block, next to the route types). */
    routesOpen: Boolean,
    onStart: () -> Unit,
    onClear: () -> Unit,
    onRemove: (Prediction) -> Unit,
    onMove: (Prediction, Int) -> Unit,
    onOverview: () -> Unit,
    onPoiCat: (String) -> Unit,
    onAddPoi: (RoadPoi) -> Unit,
    onRadarWatch: () -> Unit,
    /** The state of the dataset the corridor was searched on (count, age, where it came
     *  from): the line under the radars of the card. The refresh is **not** here: the
     *  Ajustes form of the menu owns that door now (see [PhoneUi]), and a second button
     *  for one dataset would be two doors answering the same rider in two screens with
     *  different words. */
    census: String,
    /** The routes of this trip, the state of the sweep, and the key of the route the Ajustes
     *  block is on (see [VariantsSection]). */
    variants: List<RouteVariant>,
    variantsBusy: Boolean,
    activeKey: String,
    onCalcVariants: () -> Unit,
    onPickVariant: (RouteVariant) -> Unit,
) {
    val pal = kovePalNow(night)
    if (route.isEmpty()) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            // The card is the **card** language: the card radius, the lift, the hairline and the
            // surface the palette gives a card (white by day, the night sheet by night). It is
            // not the panel sheet, so it does not share the panel radius in the same screen.
            .koveCard()
            .padding(KoveSpace.PAD.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp)) {
            // The routing knobs are not here any more: `Moto`, `Sin autovías`, `Sin peajes` and
            // the `Alternativas` chip of this head are retired, and the route type is the
            // one-choice block of the Ajustes form (see [RouteType]). `Moto` is gone because the
            // SDK two-wheeler mode answers `NO_ROUTE_FOUND` outside the US (this app rides in
            // Spain), and the two avoids are the four options of the block, so the row of four
            // chips that needed ≈260 dp in a card of ≈257 dp is not a row the card has to buy.
            // Same overflow one level down: `Seguir ruta` + `Vaciar` eat ≈170 dp of the
            // ≈257 dp card, so the header line had ≈87 dp left, wrapped into a narrow
            // column and was clipped out of the tree (the rider saw the card without its
            // header). The header gets **its own line**, where the full width is free, and
            // it names the destination, so the rider reads *where* the route ends without
            // counting rows.
            Text(
                "${route.size} waypoint(s) · destino: ${route.last().primary}",
                fontSize = KoveSp.BODY.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Seguir ruta",
                    fontSize = KoveSp.BODY.sp,
                    fontWeight = FontWeight.Bold,
                    color = pal.accent,
                    maxLines = 1,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.CARD_START, "Seguir ruta", onStart)
                        .background(pal.accentSoft, RoundedCornerShape(KoveShape.CARD.dp))
                        .remoteUiRing(RemoteUiKeys.CARD_START, KoveShape.CARD.dp)
                        .clickable(enabled = route.isNotEmpty(), onClick = onStart)
                        .padding(horizontal = KoveSpace.MD.dp, vertical = KoveSpace.SM.dp),
                )
                Text(
                    "Vaciar",
                    fontSize = KoveSp.BODY.sp,
                    color = pal.accent,
                    maxLines = 1,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.CARD_CLEAR, "Vaciar ruta", onClear)
                        .remoteUiRing(RemoteUiKeys.CARD_CLEAR, KoveShape.ACTION.dp)
                        .clickable(onClick = onClear)
                        .padding(horizontal = KoveSpace.SM.dp, vertical = KoveSpace.SM.dp),
                )
            }
            // `heightIn`, not `height`: as a weighted child of the planning column the
            // card gets the space the results leave, so a fixed 150 dp list would eat
            // space the card does not have and clip what is below it.
            val wayState = rememberLazyListState()
            RemoteUiLazyColumn(
                RemoteUiKeys.SECTION_WAYPOINTS,
                "paradas de la ruta",
                wayState,
                rowsOf = { RemoteUiKeys.rowsOfWaypoints(route) },
                // `heightIn`, not `height`: as a weighted child of the planning column the
                // card gets the space the results leave, so a fixed 150 dp list would eat
                // space the card does not have and clip what is below it.
                modifier = Modifier.heightIn(max = KoveScroll.WAYPOINTS.dp),
                verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
            ) {
                itemsIndexed(route) { i, p ->
                    // The last waypoint **is** the destination, and Google Maps marks it
                    // as the end of the route (red flag, bold letter), so the rider reads
                    // the destination in the card instead of guessing which row is it.
                    val last = i == route.lastIndex
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            (if (last) "🏁 " else "· ") + p.primary,
                            fontSize = KoveSp.BODY.sp,
                            fontWeight = if (last) FontWeight.Bold else FontWeight.Normal,
                            color = if (last) pal.warn else Color.Unspecified,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        // `▲`/`▼` reorder with the thumb (swap with the neighbour): the
                        // arrow that can only do nothing is not drawn, so the first row
                        // has no `▲` and the destination has no `▼`.
                        if (i > 0) {
                            Text(
                                "▲",
                                fontSize = KoveSp.BODY.sp,
                                color = pal.accent,
                                modifier = Modifier
                                    .remoteUiTarget(RemoteUiKeys.wayUp(p.placeId), "▲ ${p.primary}", { onMove(p, -1) })
                                    .remoteUiRing(RemoteUiKeys.wayUp(p.placeId), KoveShape.FIELD.dp)
                                    .clickable { onMove(p, -1) }
                                    .padding(horizontal = KoveSpace.SM.dp),
                            )
                        }
                        if (i < route.lastIndex) {
                            Text(
                                "▼",
                                fontSize = KoveSp.BODY.sp,
                                color = pal.accent,
                                modifier = Modifier
                                    .remoteUiTarget(RemoteUiKeys.wayDown(p.placeId), "▼ ${p.primary}", { onMove(p, 1) })
                                    .remoteUiRing(RemoteUiKeys.wayDown(p.placeId), KoveShape.FIELD.dp)
                                    .clickable { onMove(p, 1) }
                                    .padding(horizontal = KoveSpace.SM.dp),
                            )
                        }
                        Text(
                            "✕",
                            fontSize = KoveSp.CARD.sp,
                            color = pal.accent,
                            modifier = Modifier
                                .remoteUiTarget(RemoteUiKeys.wayDel(p.placeId), "✕ ${p.primary}", { onRemove(p) })
                                .remoteUiRing(RemoteUiKeys.wayDel(p.placeId), KoveShape.FIELD.dp)
                                .clickable { onRemove(p) }
                                .padding(horizontal = KoveSpace.SM.dp),
                        )
                    }
                }
            }
            RemoteUiScrollHint(wayState, night, "paradas")
            Spacer(Modifier.height(2.dp))
            // The alternatives of the route, one press: the same destination computed with
            // the three knobs above, each route with the km and the minutes the SDK
            // reports. The SDK publishes no list of the routes it found, so the app asks
            // for them as a probe sweep (see NavCoordinator.sweepVariants).
            Spacer(Modifier.height(2.dp))
            // `🛣` is the door of this block, in **both** modes: `Calcular`, the rows of the 4 types
            // and the `✓` of the active type. The ring keys are the `card` keys the bike panel
            // paints, so the rider of the phone and the rider of the Kove press the same ids.
            if (routesOpen) {
                VariantsSection(
                    variants,
                    variantsBusy,
                    activeKey,
                    onCalcVariants,
                    onPickVariant,
                )
                Spacer(Modifier.height(2.dp))
            }
            // The POIs of the way: the categories are ticked here (one billable
            // `SearchNearby` per tick, in the corridor of the route), and the results
            // come in route order with the km of the corridor where they sit. `＋` drops
            // the POI into the route at its km, between the waypoints that bracket it.
            // The whole section (groups + individual POIs + radar rows) is the `📍` list:
            // one button opens it and the same button closes it, so the card can be
            // cleared with one tap when the rider wants only the map.
            if (poisOpen) {
            Text(
                "POIs del camino",
                fontSize = KoveSp.META.sp,
                color = pal.soft,
            )
            val catsState = rememberLazyListState()
            RemoteUiLazyRow(
                RemoteUiKeys.SECTION_POI_CATS,
                "categorias de paradas",
                catsState,
                rowsOf = {
                    RemoteUiKeys.rowsOfCats(
                        RoadPois.CATS.map {
                            if (it.key == "radar") RemoteUiKeys.CHIP_RADAR_LIST else it.label
                        },
                    )
                },
                horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
            ) {
                items(RoadPois.CATS) { cat ->
                    // `Radar` is the **list** of the corridor (the OSM census), not the
                    // watch, and both words sit in the same card. On the phone the label
                    // says it: `Radar (lista)` ticks the census search, `Avisos` below is
                    // the 1 Hz watch. The TFT panel keeps `RoadPois.CATS` with the short
                    // label: `TftPanelOverlay.chipFlow` **drops** the chips that do not fit
                    // in its 2 rows, so a longer word can make `Parking`/`Radar` vanish.
                    MapChip(if (cat.key == "radar") RemoteUiKeys.CHIP_RADAR_LIST else cat.label, poiCats.contains(cat.key), night) { onPoiCat(cat.key) }
                }
            }
            RemoteUiScrollHint(catsState, night, "categorias")
            if (roadPois.isNotEmpty()) {
                val poiState = rememberLazyListState()
                RemoteUiLazyColumn(
                    RemoteUiKeys.SECTION_POIS,
                    "POIs del camino",
                    poiState,
                    rowsOf = { RemoteUiKeys.rowsOfPois(roadPois) },
                    modifier = Modifier.heightIn(max = KoveScroll.MIN.dp),
                    verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
                ) {
                    items(roadPois) { poi ->
                        Row(
                            modifier = Modifier
                                .remoteUiTarget(
                                    RemoteUiKeys.poiRow(poi.placeId),
                                    "${poi.icon} ${poi.name} · km ${"%.1f".format(poi.kmAlong)}",
                                    { onAddPoi(poi) },
                                )
                                .fillMaxWidth()
                                .remoteUiRing(RemoteUiKeys.poiRow(poi.placeId), KoveShape.ACTION.dp)
                                .clickable { onAddPoi(poi) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Two numbers, and they say different things: the distance to the
                            // rider is what Google Maps puts next to a POI (and the reason a
                            // 2,7 km station reads as "near me"), the km of the route is where
                            // `＋` will drop it, between the waypoints that bracket that km.
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${poi.icon} ${poi.name} · ${RoadPois.distLabel(poi.distRiderM)} a mí",
                                    fontSize = KoveSp.BODY.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "en el km ${"%.1f".format(poi.kmAlong)} de la ruta",
                                    fontSize = KoveSp.META.sp,
                                    color = pal.soft,
                                )
                            }
                            Text("＋", fontSize = KoveSp.CARD.sp, color = pal.accent, modifier = Modifier.padding(horizontal = KoveSpace.SM.dp))
                        }
                    }
                }
                RemoteUiScrollHint(poiState, night, "POIs")
            }
            Spacer(Modifier.height(2.dp))
            // The radars of the corridor: the OSM census that ships in the APK
            // (`highway=speed_camera`, ~3.100 in Spain), searched on the same corridor
            // polyline the POIs are searched on, and ordered by the km they fall at.
            // They are **read-only**: a speed camera is an alert, not a stop, so there is
            // no `＋` here (`＋` on a POI inserts it between the waypoints that bracket its
            // km; inserting a radar as a waypoint would send the rider to stop at a camera).
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
            ) {
                Text(
                    "Radares del camino (${radars.size})",
                    fontSize = KoveSp.META.sp,
                    color = pal.soft,
                    modifier = Modifier.weight(1f),
                )
                // The same switch as the layers panel: it is here because the radar list is
                // here, and the rider wants to see what the list does when it is flipped.
                // `Avisos` names the **switch**, not the list: the list above is the ticked
                // `Radar (lista)` category, and the caption under this row says what the
                // switch does, so the two radar words are not read as one thing.
                MapChip(RemoteUiKeys.CHIP_AVISOS, radarWatch, night, id = RemoteUiKeys.CARD_AVISOS, onClick = onRadarWatch)
            }
            // One line, and short on purpose: the card is 78 % of the screen (≈257 dp of
            // content), the header row has to fit `Radares del camino (N)` + the chip in
            // one line, and a caption that wraps eats the vertical space of the radar rows
            // below (`weight(1f, fill = false)` gives the card what is left, and the last
            // rows are clipped when it runs out).
            Text(
                "avisos 1 km / 500 m / 200 m · ${if (radarWatch) "ON" else "OFF"}",
                fontSize = KoveSp.META.sp,
                color = pal.soft,
            )
            Text(census, fontSize = KoveSp.META.sp, color = pal.soft)
            if (radars.isNotEmpty()) {
                val radarState = rememberLazyListState()
                RemoteUiLazyColumn(
                    RemoteUiKeys.SECTION_RADARS,
                    "radares del camino",
                    radarState,
                    // The radar rows draw **no** key (read-only), so `rowsOf` stays empty and
                    // `keyAt` answers null: the ring cannot be inside this section, and the
                    // door that reaches the rest of the list is P4 (voz/teclas).
                    modifier = Modifier.heightIn(max = KoveScroll.REMARK.dp),
                    verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
                ) {
                    items(radars) { r ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "📷 ${r.radar.limitKmh?.toString() ?: "—"} · ${"%.1f".format(r.kmAlong)} km",
                                fontSize = KoveSp.BODY.sp,
                                modifier = Modifier.weight(1f),
                            )
                            // `direction` in OSM is the bearing the camera looks at: a radar
                            // that looks away from this ride is not announced (the watch
                            // skips it), so the row must say why.
                            Text(
                                if (r.facing) "mira ✔" else "sentido contrario",
                                fontSize = KoveSp.META.sp,
                                color = if (r.facing) pal.ok else pal.warn,
                            )
                        }
                        if (r.radar.label.isNotBlank()) {
                            Text(r.radar.label, fontSize = KoveSp.META.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = pal.soft)
                        }
                    }
                }
                RemoteUiScrollHint(radarState, night, "radares")
            }
            }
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
 * start guidance (`Seguir ruta` is the door that starts it). The section lives **only** in the
 * route card, behind `🛣`, in planning **and** guiding: the routes panel that repeated it with a
 * second prefix is gone (one card = one `Calcular` key, one set of row keys, one painted card on
 * the Kove screen).
 */
@Composable
internal fun VariantsSection(
    variants: List<RouteVariant>,
    busy: Boolean,
    activeKey: String,
    onCalc: () -> Unit,
    onPick: (RouteVariant) -> Unit,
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
                .remoteUiTarget(RemoteUiKeys.calc(RemoteUiKeys.PREFIX_CARD), "Calcular rutas", onCalc)
                .background(pal.accentSoft, RoundedCornerShape(KoveShape.CHIP.dp))
                .remoteUiRing(RemoteUiKeys.calc(RemoteUiKeys.PREFIX_CARD), KoveShape.CHIP.dp)
                .clickable(enabled = !busy, onClick = onCalc)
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
            RemoteUiKeys.sectionVariants(RemoteUiKeys.PREFIX_CARD),
            "rutas alternativas",
            varState,
            rowsOf = { RemoteUiKeys.rowsOfVariants(RemoteUiKeys.PREFIX_CARD, variants) },
            modifier = Modifier.heightIn(max = KoveScroll.MIN.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            items(variants) { v ->
                val active = v.key == activeKey
                val varId = RemoteUiKeys.variant(RemoteUiKeys.PREFIX_CARD, v.key)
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
        // sees, and the log line (`KoveScrollLog`) is the diagnosis, not a caption.
    } else if (!busy) {
        // The sweep takes the **route card as it is now**, so `Calcular` works before guidance: the
        // routes of the stops on screen are compared, and painted, without a trip started.
    }
}
