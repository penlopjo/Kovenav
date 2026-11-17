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
import es.penlopjo.kovenav.ui.theme.ChipGrayDark
import es.penlopjo.kovenav.ui.theme.GoogleBlue
import es.penlopjo.kovenav.ui.theme.GoogleBlueSoft
import es.penlopjo.kovenav.ui.theme.GoogleGreen
import es.penlopjo.kovenav.ui.theme.OnSurfaceDark
import es.penlopjo.kovenav.ui.theme.OnSurfaceLight
import es.penlopjo.kovenav.ui.theme.PillDark
import es.penlopjo.kovenav.ui.theme.PillLight
import es.penlopjo.kovenav.ui.theme.SubtleLight
import es.penlopjo.kovenav.ui.theme.SubtleDark
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.ui.theme.GoogleRed

/** The route card: the waypoints in order (last = destination), Google Maps style, with
 *  the routing chips, the POIs found in the corridor of the route, and the radars of the
 *  corridor (the OSM census, read-only: a camera is an alert, not a stop). */
@Composable
internal fun RouteCard(
    route: List<Prediction>,
    night: Boolean,
    moto: Boolean,
    noHighways: Boolean,
    noTolls: Boolean,
    poiCats: Set<String>,
    roadPois: List<RoadPoi>,
    radars: List<RadarOnRoute>,
    radarWatch: Boolean,
    /** `📍` opens/closes **both** POI lists of the card: the groups (the category chips)
     *  and the individual POIs (with the radar rows, searched on the same corridor). */
    poisOpen: Boolean,
    onStart: () -> Unit,
    onClear: () -> Unit,
    onRemove: (Prediction) -> Unit,
    onMove: (Prediction, Int) -> Unit,
    onOverview: () -> Unit,
    onMoto: () -> Unit,
    onNoHighways: () -> Unit,
    onNoTolls: () -> Unit,
    onPoiCat: (String) -> Unit,
    onAddPoi: (RoadPoi) -> Unit,
    onRadarWatch: () -> Unit,
    /** The state of the dataset the corridor was searched on (count, age, where it came
     *  from): the line under the radars of the card. The refresh is **not** here: the
     *  Ajustes form of the menu owns that door now (see [PhoneUi]), and a second button
     *  for one dataset would be two doors answering the same rider in two screens with
     *  different words. */
    census: String,
    /** The alternatives of this route, the state of the sweep, the SDK switch, and the key
     *  of the route the chips are on (see [VariantsSection]). */
    variants: List<RouteVariant>,
    variantsBusy: Boolean,
    showAlt: Boolean,
    activeKey: String,
    onCalcVariants: () -> Unit,
    onPickVariant: (RouteVariant) -> Unit,
    onShowAlt: () -> Unit,
) {
    if (route.isEmpty()) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (night) PillDark else PillLight, RoundedCornerShape(18.dp))
            .border(1.dp, if (night) SubtleDark else SubtleLight, RoundedCornerShape(18.dp))
            .padding(12.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // The routing of a motorbike, as Google Maps' route options: the SDK travel
            // mode for a two-wheeler, avoid autovías, avoid tolls. They are applied on
            // the `RoutingOptions` of `setDestinations`.
            // **LazyRow, not a plain Row**: the card is 62% of the screen (≈180 dp of
            // content) and these three chips need ≈260 dp, so a plain Row measured the
            // last chip with 0 px of width. It wrapped one letter per line (a 300 dp tall
            // column), ate the vertical space of the card, and the header line and the
            // waypoint list below it were measured with 0 height, so the destination the
            // rider had just picked was never drawn. The POI chips row is already a
            // LazyRow; this row scrolls like that one.
            //
            // It is a **section** (`route-chips`), not a bare LazyRow: the four chips are wider
            // than the card, so the lazy row composes chips in the buffer outside the row, and
            // those chips had bounds outside the card the rider is looking at → they entered the
            // ring, and `●` pressed a knob that is not drawn (P2 de `TODO-mando-ui.md`). La
            // sección publica su rect visible, el chip cortado por él no entra en el anillo, y ▶
            // en el último chip que cabe desplaza la fila y el anillo cae sobre el chip que llega
            // (las filas son las mismas que la TFT dibuja en su `chipFlow`).
            val routeChipsState = rememberLazyListState()
            RemoteUiLazyRow(
                RemoteUiKeys.SECTION_ROUTE_CHIPS,
                "chips de la ruta",
                routeChipsState,
                rowsOf = { RemoteUiKeys.rowsOfRouteChips() },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { MapChip(RemoteUiKeys.CHIP_MOTO, moto, night, onClick = onMoto) }
                item { MapChip(RemoteUiKeys.CHIP_NO_HIGHWAYS, noHighways, night, onClick = onNoHighways) }
                item { MapChip(RemoteUiKeys.CHIP_NO_TOLL, noTolls, night, onClick = onNoTolls) }
                // The SDK's own alternate-lines switch: `SHOW_ALL` asks for every route
                // Google Maps can find for this destination, drawn as the gray lines next
                // to the route being followed. It is a chip because it is the same kind of
                // switch as the three knobs next to it, and the numbers of the alternates
                // (`Calcular`, below the stop list) are computed by the app.
                item { MapChip("Alternativas", showAlt, night, id = RemoteUiKeys.CARD_ALT_KNOB, onClick = onShowAlt) }
            }
            // The row does not fit in the card, so the rider reads that it continues and that ◀▶
            // bring the chip that is out of the window (see `RemoteUiScrollHint`).
            RemoteUiScrollHint(routeChipsState, night, "chips de ruta")
            // Same overflow one level down: `Seguir ruta` + `Vaciar` eat ≈170 dp of the
            // ≈180 dp card, so the header line had ≈10 dp left, wrapped into a narrow
            // column and was clipped out of the tree (the rider saw the card without its
            // header). The header gets **its own line**, where the full width is free, and
            // it names the destination, so the rider reads *where* the route ends without
            // counting rows.
            Text(
                "${route.size} waypoint(s) · destino: ${route.last().primary}",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Seguir ruta",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = GoogleBlue,
                    maxLines = 1,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.CARD_START, "Seguir ruta", onStart)
                        .background(GoogleBlueSoft, RoundedCornerShape(16.dp))
                        .remoteUiRing(RemoteUiKeys.CARD_START, 16.dp)
                        .clickable(onClick = onStart)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
                Text(
                    "Vaciar",
                    fontSize = 13.sp,
                    color = GoogleBlue,
                    maxLines = 1,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.CARD_CLEAR, "Vaciar ruta", onClear)
                        .remoteUiRing(RemoteUiKeys.CARD_CLEAR, 10.dp)
                        .clickable(onClick = onClear)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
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
                modifier = Modifier.heightIn(max = 150.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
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
                            fontSize = 13.sp,
                            fontWeight = if (last) FontWeight.Bold else FontWeight.Normal,
                            color = if (last) GoogleRed else Color.Unspecified,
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
                                fontSize = 13.sp,
                                color = GoogleBlue,
                                modifier = Modifier
                                    .remoteUiTarget(RemoteUiKeys.wayUp(p.placeId), "▲ ${p.primary}", { onMove(p, -1) })
                                    .remoteUiRing(RemoteUiKeys.wayUp(p.placeId), 8.dp)
                                    .clickable { onMove(p, -1) }
                                    .padding(horizontal = 5.dp),
                            )
                        }
                        if (i < route.lastIndex) {
                            Text(
                                "▼",
                                fontSize = 13.sp,
                                color = GoogleBlue,
                                modifier = Modifier
                                    .remoteUiTarget(RemoteUiKeys.wayDown(p.placeId), "▼ ${p.primary}", { onMove(p, 1) })
                                    .remoteUiRing(RemoteUiKeys.wayDown(p.placeId), 8.dp)
                                    .clickable { onMove(p, 1) }
                                    .padding(horizontal = 5.dp),
                            )
                        }
                        Text(
                            "✕",
                            fontSize = 14.sp,
                            color = GoogleBlue,
                            modifier = Modifier
                                .remoteUiTarget(RemoteUiKeys.wayDel(p.placeId), "✕ ${p.primary}", { onRemove(p) })
                                .remoteUiRing(RemoteUiKeys.wayDel(p.placeId), 8.dp)
                                .clickable { onRemove(p) }
                                .padding(horizontal = 6.dp),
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
            VariantsSection(
                variants,
                variantsBusy,
                showAlt,
                activeKey,
                night,
                onCalcVariants,
                onPickVariant,
                onShowAlt,
                // The ring ids of the card: the same section is drawn in the layers panel,
                // and the rider can have both open (see the `prefix` parameter).
                RemoteUiKeys.PREFIX_CARD,
            )
            Spacer(Modifier.height(2.dp))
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
                fontSize = 11.sp,
                color = if (night) SubtleDark else SubtleLight,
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                    modifier = Modifier.heightIn(max = 120.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                .remoteUiRing(RemoteUiKeys.poiRow(poi.placeId), 10.dp)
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
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "en el km ${"%.1f".format(poi.kmAlong)} de la ruta",
                                    fontSize = 10.sp,
                                    color = if (night) SubtleDark else SubtleLight,
                                )
                            }
                            Text("＋", fontSize = 14.sp, color = GoogleBlue, modifier = Modifier.padding(horizontal = 6.dp))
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
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Radares del camino (${radars.size})",
                    fontSize = 11.sp,
                    color = if (night) SubtleDark else SubtleLight,
                    modifier = Modifier.weight(1f),
                )
                // The same switch as the layers panel: it is here because the radar list is
                // here, and the rider wants to see what the list does when it is flipped.
                // `Avisos` names the **switch**, not the list: the list above is the ticked
                // `Radar (lista)` category, and the caption under this row says what the
                // switch does, so the two radar words are not read as one thing.
                MapChip(RemoteUiKeys.CHIP_AVISOS, radarWatch, night, id = RemoteUiKeys.CARD_AVISOS, onClick = onRadarWatch)
            }
            // One line, and short on purpose: the card is 62 % of the screen (≈180 dp of
            // content), the header row has to fit `Radares del camino (N)` + the chip in
            // one line, and a caption that wraps eats the vertical space of the radar rows
            // below (`weight(1f, fill = false)` gives the card what is left, and the last
            // rows are clipped when it runs out).
            Text(
                "avisos 1 km / 500 m / 200 m · ${if (radarWatch) "ON" else "OFF"}",
                fontSize = 10.sp,
                color = if (night) SubtleDark else SubtleLight,
            )
            Text(census, fontSize = 10.sp, color = if (night) SubtleDark else SubtleLight)
            if (radars.isNotEmpty()) {
                val radarState = rememberLazyListState()
                RemoteUiLazyColumn(
                    RemoteUiKeys.SECTION_RADARS,
                    "radares del camino",
                    radarState,
                    // The radar rows draw **no** key (read-only), so `rowsOf` stays empty and
                    // `keyAt` answers null: the ring cannot be inside this section, and the
                    // door that reaches the rest of the list is P4 (voz/teclas).
                    modifier = Modifier.heightIn(max = 110.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(radars) { r ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "📷 ${r.radar.limitKmh?.toString() ?: "—"} · ${"%.1f".format(r.kmAlong)} km",
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f),
                            )
                            // `direction` in OSM is the bearing the camera looks at: a radar
                            // that looks away from this ride is not announced (the watch
                            // skips it), so the row must say why.
                            Text(
                                if (r.facing) "mira ✔" else "sentido contrario",
                                fontSize = 11.sp,
                                color = if (r.facing) GoogleGreen else GoogleRed,
                            )
                        }
                        if (r.radar.label.isNotBlank()) {
                            Text(r.radar.label, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (night) SubtleDark else SubtleLight)
                        }
                    }
                }
                RemoteUiScrollHint(radarState, night, "radares")
            }
            }
            Text(
                "Toca un lugar en el mapa para añadirlo · Ver ruta encuadra la ruta",
                fontSize = 11.sp,
                color = if (night) SubtleDark else SubtleLight,
            )
        }
    }
}
