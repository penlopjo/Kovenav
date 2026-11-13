package es.penlopjo.kovenav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.ui.theme.GoogleBlue
import es.penlopjo.kovenav.ui.theme.GoogleBlueSoft
import es.penlopjo.kovenav.ui.theme.PillDark
import es.penlopjo.kovenav.ui.theme.PillLight
import es.penlopjo.kovenav.ui.theme.SubtleLight
import es.penlopjo.kovenav.ui.theme.SubtleDark
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap

/**
 * The phone map screen, in the Google Maps shape:
 *
 * - the map fills the whole screen: the `map` slot is the SDK `NavigationView`, which
 *   paints the route over the roads, the gray trail already driven, the blue dot, and
 *   its own cards (turn header, ETA card, trip progress, speedometer, speed limit,
 *   recenter button, traffic cards, report-incident button, stop chip in the footer);
 * - a white rounded **search pill** with a mic, the **quick chips** row of bike stops
 *   (shown only when the `📍` button in the left column is on), and the autocomplete
 *   results as white cards with photo square, distance, category and the place card
 *   line (rating · address · open/closed);
 * - the **right column of map buttons**, stacked like Google Maps' controls: `N` (the
 *   camera back to north-up), `+` and `−` (one zoom step each), `🗺` (the layers panel:
 *   `Mapa`/`Relieve`/`Foto`, `Tráfico`, `Noche`, `Voz`, `Ver ruta`), `📍` (the quick POI
 *   chips on/off) and `■` (stop, shown while guiding). They stay on the **right** while
 *   guiding, because the SDK's cards and footer sit bottom-center, so the thumb reaches
 *   them without covering the turn card;
 * - the route card on the **left** when planning: the waypoints in order, `Seguir ruta`,
 *   `Vaciar`, and the **POIs of the way** — the categories ticked in the card
 *   (`Gasolinera`, `Taller`, `Comida`, `Café`, `Super`, `Parking`, `Radar`) and the
 *   results in route order, each at the km of the corridor where it sits.
 *
 * Everything here is **planning UI**: the pill, chips, results and route card all
 * disappear while guiding, because during navigation Google Maps shows the map and the
 * SDK's own cards, and the stop chip lives inside the SDK's footer. Two turn cards
 * stacked, or a search box over the ETA card, read as a bug on a bike screen.
 *
 * [onSearch] takes the text, `establishmentsOnly` (the quick chips restrict results to
 * businesses, so a chip never returns a bare street), and the result callback.
 */
@Composable
fun PhoneMapScreen(
    map: @Composable () -> Unit,
    onSearch: (String, Boolean, (List<Prediction>) -> Unit) -> Unit,
    onPick: (Prediction) -> Unit,
    onDetail: (Prediction, (PlaceCard) -> Unit) -> Unit,
    onRemove: (Prediction) -> Unit,
    onClearRoute: () -> Unit,
    onStartNav: () -> Unit,
    onOverview: () -> Unit,
    onMapType: (Int) -> Unit,
    onTraffic: (Boolean) -> Unit,
    onVoiceGuidance: (Boolean) -> Unit,
    onMoto: (Boolean) -> Unit,
    onNoHighways: (Boolean) -> Unit,
    onNoTolls: (Boolean) -> Unit,
    onNight: (Boolean) -> Unit,
    onVoice: () -> Unit,
    onNorth: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onStop: () -> Unit,
    onPoiCat: (String) -> Unit,
    onAddPoi: (RoadPoi) -> Unit,
) {
    val route by KoveRuntime.route.collectAsState()
    val navRunning by KoveState.navRunning.collectAsState()
    val mapType by KoveState.mapType.collectAsState()
    val traffic by KoveState.trafficEnabled.collectAsState()
    val voiceGuidance by KoveState.voiceGuidance.collectAsState()
    val motoRouting by KoveState.motoRouting.collectAsState()
    val noHighways by KoveState.avoidHighways.collectAsState()
    val noTolls by KoveState.avoidTolls.collectAsState()
    val night by KoveState.nightMode.collectAsState()
    val roadPois by KoveRuntime.roadPois.collectAsState()
    val poiCats by KoveRuntime.roadPoiCats.collectAsState()

    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Prediction>>(emptyList()) }
    var chipQuery by remember { mutableStateOf("") }
    /** The layers panel and the quick POI chips are switched by the left column. */
    var layersOpen by remember { mutableStateOf(false) }
    var poisOpen by remember { mutableStateOf(true) }
    /** Place cards fetched per result (rating · address · status · photo), by place id. */
    var details by remember { mutableStateOf(mapOf<String, PlaceCard>()) }

    // The dictated phrase from the mic: it lands in the pill (one-shot channel, the
    // same one the phone panel uses, cleared here so it does not re-fire).
    val voice by KoveState.voiceSearch.collectAsState()
    LaunchedEffect(voice) {
        val v = voice
        if (v != null) {
            query = v
            KoveState.voiceSearch.value = null
        }
    }

    // Debounced autocomplete, the same 350 ms rhythm as the phone panel.
    LaunchedEffect(query, chipQuery) {
        val text = if (chipQuery.isNotEmpty()) chipQuery else query
        if (text.isBlank()) {
            results = emptyList()
            return@LaunchedEffect
        }
        delay(350)
        onSearch(text, chipQuery.isNotEmpty()) { preds -> results = preds }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        map()

        // ------------------------------------------------ planning UI (hidden guiding)
        if (!navRunning) {
            Column(modifier = Modifier.fillMaxWidth()) {
                SearchPill(
                    query = query,
                    onQuery = { query = it; chipQuery = "" },
                    onVoice = onVoice,
                    night = night,
                )
                if (poisOpen) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(PlacesSearch.QUICK_CHIPS) { (label, q) ->
                            MapChip(
                                label = label,
                                selected = chipQuery == q,
                                night = night,
                                onClick = {
                                    chipQuery = q
                                    query = label
                                },
                            )
                        }
                    }
                }
                if (results.isNotEmpty()) {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(260.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        items(results) { p ->
                            ResultRow(
                                p,
                                night,
                                details[p.placeId],
                                onPick,
                                // The place card is fetched on an explicit press: FetchPlace
                                // is billable, so it never runs on the whole autocomplete list.
                                { onDetail(p) { card -> details = details + (p.placeId to card) } },
                            )
                        }
                    }
                }
            }
        }

        // ------------------------------------------------ route card (left) + POIs of the way
        // The planning card lives on the **left** and the map buttons on the right, the
        // way Google Maps lays the phone out while riding: the thumb works on the right
        // edge, the list of stops is read on the left. The POI section is part of the
        // card: the categories are ticked here, and the POIs found in the corridor of
        // the route are listed in route order, so a stop can be dropped mid-ride.
        if (!navRunning) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(0.62f)
                    .padding(start = 12.dp, end = 6.dp, bottom = 12.dp),
            ) {
                RouteCard(
                    route,
                    night,
                    motoRouting,
                    noHighways,
                    noTolls,
                    poiCats,
                    roadPois,
                    onStartNav,
                    onClearRoute,
                    onRemove,
                    onOverview,
                    { onMoto(!motoRouting) },
                    { onNoHighways(!noHighways) },
                    { onNoTolls(!noTolls) },
                    onPoiCat,
                    onAddPoi,
                )
            }
        }

        // ------------------------------------------------ the right button column
        // Google Maps' map controls stacked on the **right**: north, zoom, layers, quick
        // POIs and stop. **Drawn last**, so the layers panel paints over the route card
        // instead of under it. The bottom padding clears the SDK's **recenter button**
        // (`Centrar`), which the NavigationView lays out in the corner: left uncovered,
        // it sits on top of the last button of the column and eats its taps.
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(start = 12.dp, end = 12.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            if (layersOpen) {
                LayersPanel(
                    night,
                    mapType,
                    traffic,
                    voiceGuidance,
                    route.size > 1,
                    onMapType,
                    onTraffic,
                    onVoiceGuidance,
                    onNight,
                    onOverview,
                )
            }
            MapBtn("N", night, onClick = onNorth)
            MapBtn("+", night, onClick = onZoomIn)
            MapBtn("−", night, onClick = onZoomOut)
            MapBtn("🗺", night, layersOpen, { layersOpen = !layersOpen })
            if (!navRunning) {
                MapBtn("📍", night, poisOpen, { poisOpen = !poisOpen })
            }
            if (navRunning) {
                // The stop lives here, not in the SDK footer: the rider reaches it in the
                // same column as the zoom, and the SDK's footer stays free for its own
                // ETA card.
                MapBtn("■", night, false, onStop, GoogleRed)
            }
        }
    }
}

@Composable
private fun SearchPill(query: String, onQuery: (String) -> Unit, onVoice: () -> Unit, night: Boolean) {
    Box(
        modifier = Modifier
            .padding(12.dp)
            .fillMaxWidth()
            .height(52.dp)
            .background(if (night) PillDark else PillLight, RoundedCornerShape(26.dp))
            .border(1.dp, if (night) SubtleDark else SubtleLight, RoundedCornerShape(26.dp)),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("🔍", fontSize = 16.sp)
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    color = if (night) SubtleDark else MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(GoogleBlue),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text("Buscar lugar…", fontSize = 15.sp, color = SubtleLight)
                    }
                    inner()
                },
            )
            Text(
                "🎤",
                fontSize = 16.sp,
                color = GoogleBlue,
                modifier = Modifier.clickable(onClick = onVoice),
            )
        }
    }
}

@Composable
private fun MapChip(label: String, selected: Boolean, night: Boolean, onClick: () -> Unit) {
    val bg = if (selected) GoogleBlueSoft else if (night) PillDark else PillLight
    val fg = if (selected) GoogleBlue else if (night) SubtleDark else MaterialTheme.colorScheme.onSurface
    Text(
        label,
        fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        color = fg,
        modifier = Modifier
            .background(bg, RoundedCornerShape(18.dp))
            .border(1.dp, if (night) SubtleDark else SubtleLight, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** Google Maps' square map button: white tile (dark pill at night), thin border, glyph
 *  centred. `selected` paints it in Google blue (the layers and POI switches), `accent`
 *  is the Google red of the stop. */
@Composable
private fun MapBtn(
    glyph: String,
    night: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit,
    accent: Color = Color.Unspecified,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .background(if (night) PillDark else PillLight, RoundedCornerShape(12.dp))
            .border(1.dp, if (night) SubtleDark else SubtleLight, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            glyph,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = when {
                accent != Color.Unspecified -> accent
                selected -> GoogleBlue
                night -> SubtleDark
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

/** The layers panel the `🗺` button opens: the map type, the traffic layer, night, the
 *  SDK voice guidance, and `Ver ruta`. They are chips, the same shape as the rest of
 *  the planning UI, so the night palette and the selection state read the same. */
@Composable
private fun LayersPanel(
    night: Boolean,
    mapType: Int,
    traffic: Boolean,
    voiceGuidance: Boolean,
    showOverview: Boolean,
    onMapType: (Int) -> Unit,
    onTraffic: (Boolean) -> Unit,
    onVoiceGuidance: (Boolean) -> Unit,
    onNight: (Boolean) -> Unit,
    onOverview: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(300.dp)
            .background(if (night) PillDark else PillLight, RoundedCornerShape(18.dp))
            .border(1.dp, if (night) SubtleDark else SubtleLight, RoundedCornerShape(18.dp))
            .padding(10.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MapChip("Mapa", mapType == GoogleMap.MAP_TYPE_NORMAL, night) {
                    onMapType(GoogleMap.MAP_TYPE_NORMAL)
                }
                MapChip("Relieve", mapType == GoogleMap.MAP_TYPE_TERRAIN, night) {
                    onMapType(GoogleMap.MAP_TYPE_TERRAIN)
                }
                MapChip("Foto", mapType == GoogleMap.MAP_TYPE_SATELLITE, night) {
                    onMapType(GoogleMap.MAP_TYPE_SATELLITE)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MapChip("Tráfico", traffic, night) { onTraffic(!traffic) }
                // The Google Maps voice guidance switch: voice + alerts + vibration, to
                // the Bluetooth the rider listens to. Off = silent cards + Kove HUD.
                MapChip("Voz", voiceGuidance, night) { onVoiceGuidance(!voiceGuidance) }
                MapChip("Noche", night, night) { onNight(!night) }
            }
            if (showOverview) {
                MapChip("Ver ruta", false, night) { onOverview() }
            }
        }
    }
}

/** Google red, the colour Google Maps uses for the stop and for over-limit. */
private val GoogleRed = Color(0xFFEA4335)

@Composable
private fun ResultRow(
    p: Prediction,
    night: Boolean,
    card: PlaceCard?,
    onPick: (Prediction) -> Unit,
    onShowDetail: () -> Unit,
) {
    val distance = p.distanceLabel()
    val category = p.categoryLabel()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (night) PillDark else PillLight, RoundedCornerShape(14.dp))
            .clickable { onPick(p) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // The place's own photo (FetchPhoto), in the square Google Maps puts at the
        // left of each result row.
        Box(
            modifier = Modifier
                .size(52.dp)
                .background(GoogleBlueSoft, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center,
        ) {
            val photo = card?.photo
            if (photo != null) {
                Image(
                    bitmap = photo.asImageBitmap(),
                    contentDescription = "Foto de ${p.primary}",
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Text("📍", fontSize = 20.sp)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.primary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (distance.isNotEmpty()) {
                    Text(distance, fontSize = 12.sp, color = GoogleBlue, fontWeight = FontWeight.Bold)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    p.secondary,
                    fontSize = 12.sp,
                    color = if (night) SubtleDark else SubtleLight,
                    modifier = Modifier.weight(1f),
                )
                if (category.isNotEmpty()) {
                    Text(category, fontSize = 12.sp, color = GoogleBlue)
                }
            }
            if (card != null) {
                Text(
                    "${card.rating} · ${card.address} · ${card.status}",
                    fontSize = 11.sp,
                    color = GoogleBlue,
                    maxLines = 2,
                )
                // The Places Terms oblige showing the photo attribution, so the credit
                // line travels with the photo (the HTML links are stripped, no clicks).
                if (card.photo != null) {
                    Text(
                        "Foto: ${card.photoCredit}",
                        fontSize = 9.sp,
                        color = if (night) SubtleDark else SubtleLight,
                        maxLines = 1,
                    )
                }
            }
        }
        Text(
            "★",
            fontSize = 14.sp,
            color = GoogleBlue,
            modifier = Modifier
                .clickable(onClick = onShowDetail)
                .padding(horizontal = 6.dp),
        )
    }
}

/** The route card: the waypoints in order (last = destination), Google Maps style, with
 *  the routing chips and the POIs found in the corridor of the route. */
@Composable
private fun RouteCard(
    route: List<Prediction>,
    night: Boolean,
    moto: Boolean,
    noHighways: Boolean,
    noTolls: Boolean,
    poiCats: Set<String>,
    roadPois: List<RoadPoi>,
    onStart: () -> Unit,
    onClear: () -> Unit,
    onRemove: (Prediction) -> Unit,
    onOverview: () -> Unit,
    onMoto: () -> Unit,
    onNoHighways: () -> Unit,
    onNoTolls: () -> Unit,
    onPoiCat: (String) -> Unit,
    onAddPoi: (RoadPoi) -> Unit,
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MapChip("Moto", moto, night, onMoto)
                MapChip("Sin autovías", noHighways, night, onNoHighways)
                MapChip("Sin peajes", noTolls, night, onNoTolls)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "${route.size} waypoint(s) · el último es el destino",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "Seguir ruta",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = GoogleBlue,
                    modifier = Modifier
                        .background(GoogleBlueSoft, RoundedCornerShape(16.dp))
                        .clickable(onClick = onStart)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
                Text(
                    "Vaciar",
                    fontSize = 13.sp,
                    color = GoogleBlue,
                    modifier = Modifier
                        .clickable(onClick = onClear)
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
            LazyColumn(modifier = Modifier.height(150.dp)) {
                items(route) { p ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            p.primary,
                            fontSize = 13.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            "✕",
                            fontSize = 14.sp,
                            color = GoogleBlue,
                            modifier = Modifier
                                .clickable { onRemove(p) }
                                .padding(horizontal = 8.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            // The POIs of the way: the categories are ticked here (one billable
            // `SearchNearby` per tick, in the corridor of the route), and the results
            // come in route order with the km of the corridor where they sit. `＋` drops
            // the POI into the route at its km, between the waypoints that bracket it.
            Text(
                "POIs del camino",
                fontSize = 11.sp,
                color = if (night) SubtleDark else SubtleLight,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(RoadPois.CATS) { cat ->
                    MapChip(cat.label, poiCats.contains(cat.key), night) { onPoiCat(cat.key) }
                }
            }
            if (roadPois.isNotEmpty()) {
                LazyColumn(modifier = Modifier.height(120.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(roadPois) { poi ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onAddPoi(poi) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${poi.icon} ${poi.name} · ${"%.1f".format(poi.kmAlong)} km",
                                fontSize = 12.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text("＋", fontSize = 14.sp, color = GoogleBlue, modifier = Modifier.padding(horizontal = 6.dp))
                        }
                    }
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
