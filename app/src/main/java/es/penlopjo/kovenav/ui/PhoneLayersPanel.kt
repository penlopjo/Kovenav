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

/** The layers panel the `🗺` button opens: the map type, the traffic layer, night, the
 *  SDK voice guidance, the radar watch (with the state of the OSM census) and
 *  `Ver ruta`. They are chips, the same shape as the rest of the planning UI, so the
 *  night palette and the selection state read the same. */
@Composable
internal fun LayersPanel(
    night: Boolean,
    mapType: Int,
    traffic: Boolean,
    voiceGuidance: Boolean,
    showOverview: Boolean,
    radarWatch: Boolean,
    census: String,
    onMapType: (Int) -> Unit,
    onTraffic: (Boolean) -> Unit,
    onVoiceGuidance: (Boolean) -> Unit,
    onNight: (Boolean) -> Unit,
    onOverview: () -> Unit,
    onRadarWatch: (Boolean) -> Unit,
    onUpdateCensus: () -> Unit,
    mirrorCam: Boolean,
    cameraOwnerLine: String,
    onMirrorCam: (Boolean) -> Unit,
    tftUi: Boolean,
    onTftUi: (Boolean) -> Unit,
    /** The alternatives of the route: the panel is openable **while guiding** (the route
     *  card is planning-only), so picking a route mid-ride lives here. */
    variants: List<RouteVariant>,
    variantsBusy: Boolean,
    showAlt: Boolean,
    activeKey: String,
    onCalcVariants: () -> Unit,
    onPickVariant: (RouteVariant) -> Unit,
    onShowAlt: () -> Unit,
    /** The screen room the panel is allowed to take (see the layout note in
     *  [PhoneMapScreen]): the width keeps the pills from wrapping, the height is the
     *  room left above the button column, and the content scrolls inside it. */
    maxW: Dp,
    maxH: Dp,
) {
    Box(
        modifier = Modifier
            // The panel keeps its 340 dp cap and takes as much of it as the screen
            // leaves, so the `LazyRow`s never clip a chip at the edge: the widest row is
            // the census line + `Actualizar censo` (221 dp). The switch row is four 44 dp
            // icon tiles (200 dp inside the 10 dp padding) after the words were replaced
            // by glyphs, so it no longer overflows the panel.
            .widthIn(max = maxW.coerceAtMost(340.dp))
            .heightIn(max = maxH)
            .background(if (night) PillDark else PillLight, RoundedCornerShape(18.dp))
            .border(1.dp, if (night) SubtleDark else SubtleLight, RoundedCornerShape(18.dp))
            .padding(10.dp),
    ) {
        val layersScroll = rememberScrollState()
        Column(
            // `verticalScroll` **composes every child**, so the chips the panel clips are in the
            // ring with bounds outside the visible card: the scroll door scrolls the visible part
            // of the panel, and the ring line names the section (P2 of the TODO list keeps the
            // invisible registration out).
            modifier = Modifier
                .verticalScroll(layersScroll)
                .remoteUiSection(
                    RemoteUiKeys.SECTION_LAYERS,
                    "panel de capas",
                    layersScroll,
                    with(LocalDensity.current) { 44.dp.toPx().toInt() },
                ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // `LazyRow`, not `Row`: see the comment of the panel — the rows overflow the
            // 300 dp card, and a `Row` squeezes the last chip into wrapped lines, which
            // is what made the panel tall enough to overflow the button column.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    MapChip(RemoteUiKeys.CHIP_MAP, mapType == GoogleMap.MAP_TYPE_NORMAL, night) {
                        onMapType(GoogleMap.MAP_TYPE_NORMAL)
                    }
                }
                item {
                    MapChip(RemoteUiKeys.CHIP_TERRAIN, mapType == GoogleMap.MAP_TYPE_TERRAIN, night) {
                        onMapType(GoogleMap.MAP_TYPE_TERRAIN)
                    }
                }
                item {
                    MapChip(RemoteUiKeys.CHIP_SATELLITE, mapType == GoogleMap.MAP_TYPE_SATELLITE, night) {
                        onMapType(GoogleMap.MAP_TYPE_SATELLITE)
                    }
                }
            }
            // The four switches are **icon tiles**, not words: at 25 km/h a rider reads a
            // glyph in a glance and cannot read a four-word chip, and the tile is the same
            // 44 dp square as the button column under it, so the two blocks line up. The
            // words are not lost: each tile carries its own name as `contentDescription`
            // (TalkBack reads `Tráfico`, `Voz`, `Noche`, `Radares avisos`), and the TFT
            // panel keeps the word chips — the screen of the bike has no touch and is read
            // at a distance, so there the labels stay (see `TftPanelOverlay.renderLayers`).
            // `selected` paints the tile in Google blue, exactly as `🗺`/`📍` do.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // The traffic layer of the map.
                item { MapBtn(RemoteUiKeys.LAYERS_TRAFFIC, night, traffic, { onTraffic(!traffic) }, desc = "Tráfico") }
                // The Google Maps voice guidance switch: voice + alerts + vibration, to
                // the Bluetooth the rider listens to. Off = silent cards + Kove HUD.
                item { MapBtn(RemoteUiKeys.LAYERS_VOICE, night, voiceGuidance, { onVoiceGuidance(!voiceGuidance) }, desc = "Voz") }
                item { MapBtn(RemoteUiKeys.LAYERS_NIGHT, night, night, { onNight(!night) }, desc = "Noche") }
                // The radar watch: the 1 Hz loop alerts 1000/500/200 m before each radar
                // of the corridor. Off = the list stays in the card, no voice, no buzz.
                // `📷` is the camera glyph the progress bar and the radar rows already use
                // for a speed camera, so the tile means the same thing here as everywhere
                // else in the app. `Radar` as a POI category tick (`Radar (lista)` in the
                // route card) is a **different** switch (the census list), and the two are
                // read in the same session: only the tile is a glyph, the route card keeps
                // `Avisos` as a word so the pair is not read as one thing.
                item { MapBtn(RemoteUiKeys.LAYERS_RADAR_WATCH, night, radarWatch, { onRadarWatch(!radarWatch) }, desc = "Radares avisos") }
            }
            // The camera mirror: the phone map and the TFT panel share **one** camera, so
            // what the rider does on the phone shows on the screen of the bike. Off = two
            // independent maps, the escape hatch on the road when the mirror misbehaves.
            // The line says which screen drives the camera: the phone while its screen is
            // awake, the TFT when the phone sleeps (the handlebar keys act on it).
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item { MapChip(RemoteUiKeys.CHIP_MIRROR, mirrorCam, night) { onMirrorCam(!mirrorCam) } }
                // The UI mirror: the pill, the results, the route card, the radar card and
                // the layers panel are drawn on the panel window, so the rider reads on the
                // bike screen what they are doing on the phone. Off = only the map and the
                // SDK cards travel to the TFT.
                item { MapChip(RemoteUiKeys.CHIP_UI_IN_TFT, tftUi, night) { onTftUi(!tftUi) } }
            }
            // The two info lines and `Actualizar censo` share **one row**: the panel gets
            // the height the screen leaves above the button column, and on this phone
            // (853 dp, bars 84 dp, 120 dp of recenter clearance, 304 dp of tiles) that
            // room is 279 dp, while the panel with one row per line measured 297 dp — the
            // census line ended clipped and the panel had to scroll. One row is 221 dp.
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // The camera mirror: the phone map and the TFT panel share **one** camera,
                // so what the rider does on the phone shows on the screen of the bike. Off
                // = two independent maps, the escape hatch on the road when the mirror
                // misbehaves. The state of the radar dataset: the count and the age of the
                // census, the line that tells the rider whether the alerts are backed by
                // today's data (the census ships in the APK and is refreshed once a day by
                // Overpass). Which screen drives the camera: the phone while its screen is
                // awake, the TFT when the phone sleeps (the handlebar keys act on it).
                Text(
                    "$cameraOwnerLine · $census",
                    fontSize = 10.sp,
                    color = if (night) SubtleDark else SubtleLight,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Actualizar censo",
                    fontSize = 12.sp,
                    color = GoogleBlue,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.CENSUS, "Actualizar censo", onUpdateCensus)
                        .background(GoogleBlueSoft, RoundedCornerShape(14.dp))
                        .remoteUiRing(RemoteUiKeys.CENSUS, 14.dp)
                        .clickable(onClick = onUpdateCensus)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            if (showOverview) {
                MapChip(RemoteUiKeys.CHIP_OVERVIEW, false, night) { onOverview() }
            }
            // The route list is drawn **last** in the panel: the panel scrolls inside the
            // room the screen leaves above the button column, so the rows of the
            // alternatives never push the map buttons off the screen (see the layout note).
            VariantsSection(
                variants,
                variantsBusy,
                showAlt,
                activeKey,
                night,
                onCalcVariants,
                onPickVariant,
                onShowAlt,
                // Ring ids of the panel, so the rows of the card (which can be on screen at
                // the same time) are not mixed with these.
                RemoteUiKeys.PREFIX_PANEL,
            )
        }
    }
}


/**
 * The alternatives of a destination: the routes the SDK computed for the **same** stops
 * with the three knobs (moto / autovías / peajes), each with the km and the minutes the
 * SDK reported for it, and `✓` on the route the chips are on.
 *
 * `Calcular` asks the SDK for up to 4 route computations on the same waypoints, chained
 * (the SDK answers one `setDestinations` at a time). The Navigation SDK publishes no list
 * of the routes it found, so an alternative is a route computed with other knobs: this
 * app probes them and keeps the numbers, and `Alternativas` is the SDK's own switch that
 * paints Google Maps' gray lines on the map so the rider sees the **shape** of the
 * alternates, not only the kilometres.
 *
 * Pressing a row moves the chips to that route and re-computes the guided route. It is
 * drawn in the route card (planning) and in the layers panel, which is openable **while
 * guiding**, so a route can be swapped mid-ride with one panel open.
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
    /** The ring ids carry a prefix: this section is drawn in the route card **and** in the
     *  layers panel, and the two can be on screen at the same time, so one id would be two
     *  rows (see the `id` parameter of [MapChip]). */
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
        LazyColumn(
            state = varState,
            modifier = Modifier
                .heightIn(max = 120.dp)
                .remoteUiSection(
                    RemoteUiKeys.sectionVariants(prefix),
                    "rutas alternativas",
                    varState,
                    rowsOf = { RemoteUiKeys.rowsOfVariants(prefix, variants) },
                ),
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
                        // The two numbers the SDK reports for this route. A route the SDK
                        // refused is named by its status, so `NO_ROUTE_FOUND` reads as the
                        // answer it is, not as a route of 0 km.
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
                    // `✓` is the route the chips are on; pressing a row moves the chips to
                    // that route, so the check answers "which of these am I riding".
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
        // The sweep takes the **route card as it is now**, so `Calcular` works before
        // guidance: the routes of the stops on screen are compared without a trip started.
        Text(
            "Calcular compara las rutas de estos stops · tocar una arranca la guía",
            fontSize = 10.sp,
            color = if (night) SubtleDark else SubtleLight,
        )
    }
}
