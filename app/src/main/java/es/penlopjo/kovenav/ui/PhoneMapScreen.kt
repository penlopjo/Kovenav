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
 *   `Mapa`/`Relieve`/`Foto`, the icon tiles `🚗` (traffic), `🔊` (voice), `🌙` (night),
 *   `📷` (radar alerts) + the census line,
 *   `Ver
 *   ruta`), `📍` (the quick POI chips **on**, never off: the row closes on its own `✕`)
 *   and `■` (stop, shown while guiding). They
 *   stay on the **right** while guiding, because the SDK's cards and footer sit
 *   bottom-center, so the thumb reaches them without covering the turn card. `🗺` opens
 *   the panel as an **overlay pinned to the top-right**, never inside the column: as a
 *   column child the tiles slid down and off the bottom of the screen when the panel
 *   opened (see the layout note in the code);
 * - the route card on the **left** when planning: the waypoints in order, `Seguir ruta`,
 *   `Vaciar`, and the **POIs of the way** — the categories ticked in the card
 *   (`Gasolinera`, `Taller`, `Comida`, `Café`, `Super`, `Parking`, `Radar (lista)`) and the
 *   results in route order, each with the distance to the rider and the km of the corridor
 *   where it sits. The corridor is sampled in **circles of 3 km along the polyline,
 *   starting on the rider** (see [RoadPois]): `SearchNearby` ranks by distance only for a
 *   circular bias, so the box of the route was answering with the most prominent places of
 *   a 300 km region and never the station 2,7 km away. The radar rows
 *   are not POI results: they come from the OSM census in the APK ([RadarStore]), and
 *   they are **read-only** (a speed camera is not a stop the rider can add);
 * - the **radar card** at top-left, shown **while guiding**: the radar ahead, its limit
 *   and the metres left, in Google red. It is the **1000 m band** of the 1 Hz radar watch
 *   ([RadarWatch]), the switch of `Radares avisos` / `Avisos`: **500 m** adds the voice
 *   (`Radar 50, 500 metros`, only when `Voz` is on) and **200 m** the voice + the buzz.
 *   Each band is announced once per radar per ride, radars that look the other way are
 *   skipped, and the watch runs on the projected route metres, not as the crow flies. The
 *   card is mirrored to the TFT as everything on this screen is.
 * - the **progress bar** at top-left, under the radar card, **while guiding**: the whole
 *   route as a line painted blue up to the rider, with one tick per mark at its kilometre
 *   — `●` waypoint, `🏁` destination, `⛽` gas station, `📷` radar that faces the rider —
 *   and the counts of what is ahead. The SDK's own trip progress bar cannot be marked
 *   (`setTripProgressBarEnabled` only shows/hides it, `StylingOptions` only tints it), so
 *   the marks of a Kove ride are laid out by the app on the same geometry the radar watch
 *   uses ([RouteProgress]).
 *
 * The overlays are laid out inside `WindowInsets.safeDrawing` (the union of the
 * system bars, the display cutout and the keyboard), so **nothing is drawn under the
 * status bar (the notifications zone) or under the navigation bar (the system
 * buttons)**: with `targetSdk 37` the app is edge-to-edge by force, the map keeps
 * full-bleed under the bars — as Google Maps does — and the Compose pills, chips,
 * cards and buttons stay in the safe area. The SDK's own cards are moved by the
 * insets padding the activity applies on the `NavigationView` (see
 * [MapPreviewActivity]), and the map camera padding adds the bar heights on top of
 * the space the cards take, so the blue dot stays in what the rider can see.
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
    /** `▲`/`▼` on a waypoint row: swap it with its neighbour (delta -1 / +1). */
    onMove: (Prediction, Int) -> Unit,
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
    /** The camera mirror switch of the layers panel (see [CameraMirror]). */
    onMirrorCam: (Boolean) -> Unit,
    /** The UI mirror switch: the planning UI is drawn on the Kove panel window too (see
     *  [TftMirrorScreen]). */
    onTftUi: (Boolean) -> Unit,
    onVoice: () -> Unit,
    onNorth: () -> Unit,
    onCenter: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onStop: () -> Unit,
    onPoiCat: (String) -> Unit,
    onAddPoi: (RoadPoi) -> Unit,
    onRadarWatch: (Boolean) -> Unit,
    onUpdateCensus: () -> Unit,
    /** `Calcular` in the route card / the layers panel: the SDK is asked for the routes
     *  of the same destination with other knobs (see NavCoordinator.sweepVariants). */
    onCalcVariants: () -> Unit,
    /** A row of the list is pressed: that route becomes the guided route. */
    onPickVariant: (RouteVariant) -> Unit,
    /** The SDK's own alternate-lines switch (`AlternateRoutesStrategy`). */
    onShowAlt: (Boolean) -> Unit,
    /** `＋` on a result row: the stop goes **into** the route at the km it projects to
     *  (the same rule as `＋` on a corridor POI), and the guided route is recomputed. */
    onAddStop: (Prediction) -> Unit,
    /** `🏁` on a result row: Google Maps' `Llegar aquí` — the place is the destination of
     *  the ride, so guidance (re)starts on the card as it is now. */
    onSetDestination: (Prediction) -> Unit,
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
    // The routes the SDK computed for the same destination, the state of the probe sweep,
    // and its own alternate-lines switch. The `✓` of the list is the route the chips are
    // on, so the key is built from the same values the chips show.
    val routeVariants by KoveState.routeVariants.collectAsState()
    val variantsBusy by KoveState.variantsBusy.collectAsState()
    val showAlt by KoveState.showAltRoutes.collectAsState()
    val activeKey = RoutingFlags(motoRouting, noHighways, noTolls).key
    // The camera mirror switch, and which screen owns the camera: the line tells the rider
    // where the map they are looking at is driven from (see [CameraMirror]).
    val mirrorCam by KoveState.mirrorOn.collectAsState()
    val cameraOwner by CameraMirror.owner.collectAsState()
    val cameraLine =
        if (cameraOwner == CameraMirror.OWNER_PHONE) "la cámara la manda el móvil" else "la cámara la manda la TFT"
    // The UI mirror switch (see [TftMirrorScreen]).
    val tftUi by KoveState.tftUiMirror.collectAsState()
    val roadPois by KoveRuntime.roadPois.collectAsState()
    val poiCats by KoveRuntime.roadPoiCats.collectAsState()
    // The radars of the corridor (OSM census), the radar watch switch, the radar ahead,
    // and the state of the census dataset: all Flows, no polling.
    val radars by KoveRuntime.radars.collectAsState()
    val radarWatch by KoveState.radarWatchOn.collectAsState()
    val radarAhead by KoveState.radarAhead.collectAsState()
    val census by RadarStore.census.collectAsState()
    // The bar needs the two things the radar watch already uses: the road-snapped position
    // (`KoveState.position`, written once by the SDK's road-snapped listener) and the
    // waypoint coordinates Places resolved ([RouteStore.coords]).
    val pos by KoveState.position.collectAsState()
    val coords by RouteStore.coords.collectAsState()
    val barPts = route.mapNotNull { p -> coords[p.placeId] }
    val barMarks = RouteProgress.marks(route, coords, roadPois, radars)
    val barTotal = RouteProgress.totalKm(coords, route)
    val barKm = pos?.let { RouteProgress.kmAt(barPts, it.latitude, it.longitude) }

    // The pill state is shared state, not local `remember`: the TFT mirror window draws
    // the same pill, the same results and the same cards from the same source (see
    // [TftMirrorScreen]). With local state, the panel window had a map and nothing else:
    // the rider typed on the phone and the screen of the bike showed no list, no card.
    val query by KoveState.searchQuery.collectAsState()
    val results by KoveRuntime.searchResults.collectAsState()
    val chipQuery by KoveState.searchChipQuery.collectAsState()
    /** The layers panel and the quick POI chips are switches of the **same** state on
     *  the phone and on the TFT mirror. */
    val layersOpen by KoveState.layersOpen.collectAsState()
    /**
     * The POI UI is **closed by default**: on a bike screen the rider starts with the
     * map and the route, not with two rows of chips. `📍` opens the groups row and the
     * individual POI lists, and ticking a group in the route card opens them too (see
     * the wrapper in the route card call), so every group button is a switch of its
     * list.
     */
    val poisOpen by KoveState.poisOpen.collectAsState()
    /**
     * `📍` off, the `✕` of the chips row and unticking a group in the route card are the
     * same door: they close the **whole** POI UI. Closing only `poisOpen` left the list of
     * the active group on screen with its row of groups gone, so the rider read a list of
     * POIs with no group to explain it (the chip row is what says which category the list
     * is). The pill text stays: closing the POI UI is not clearing a search the rider
     * typed. The ticked categories of the card are **not** unticked here: a tick is a
     * billable `SearchNearby`, and closing a panel must not spend one.
     */
    fun closePois() {
        KoveState.poisOpen.value = false
        // When the pill text comes from a group chip, it goes with the chip: closing the
        // POI UI and leaving `Gasolinera` in the pill re-fired the debounced search as a
        // free-text query, so the list came back (with `establishmentsOnly` off, and the
        // answer was a PEMEX 8925 km away). The typed text is not a chip, so it stays.
        if (chipQuery.isNotEmpty()) KoveState.searchQuery.value = ""
        KoveState.searchChipQuery.value = ""
        KoveRuntime.searchResults.value = emptyList()
    }
    /** Place cards fetched per result (rating · address · status · photo), by place id. */
    var details by remember { mutableStateOf(mapOf<String, PlaceCard>()) }

    // The dictated phrase from the mic: it lands in the pill (one-shot channel, the
    // same one the phone panel uses, cleared here so it does not re-fire).
    val voice by KoveState.voiceSearch.collectAsState()
    LaunchedEffect(voice) {
        val v = voice
        if (v != null) {
            KoveState.searchQuery.value = v
            KoveState.voiceSearch.value = null
        }
    }

    // Debounced autocomplete, the same 350 ms rhythm as the phone panel.
    LaunchedEffect(query, chipQuery) {
        val text = if (chipQuery.isNotEmpty()) chipQuery else query
        if (text.isBlank()) {
            KoveRuntime.searchResults.value = emptyList()
            return@LaunchedEffect
        }
        delay(350)
        onSearch(text, chipQuery.isNotEmpty()) { preds -> KoveRuntime.searchResults.value = preds }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        map()

        // The typed results are **not** part of the `📍` switch: `poisOpen` defaults
        // to false, so gating the results on it made the pill search with a list
        // that was never drawn — typing dictated a `SearchNearby` session that read
        // as doing nothing (the debounced `onSearch` fired, the answer landed in
        // `results`, and the row list stayed closed). Google Maps shows suggestions
        // as soon as you type, so the list opens on its own when there is a query
        // (typed text or a quick chip); `poisOpen` keeps being the switch of the
        // row of groups and of the POI lists of the route card, and the `✕` at the
        // end of the chips row is the door that closes the results too.
        //
        // `searching` is read **outside** the planning gate: the pill, the quick chips
        // and the results also live **while guiding** (see the guiding search block
        // below), so the same condition drives the list in both modes.
        val searching = query.isNotEmpty() || chipQuery.isNotEmpty()

        // ------------------------------------------------ planning UI (hidden guiding)
        // Insets first, then the 12 dp margins: the pill hangs below the status bar
        // (the notifications shade) and the results list never eats the system buttons.
        if (!navRunning) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                SearchPill(
                    query = query,
                    // Typing in the pill is always a free-text query: the active quick chip
                    // is dropped, so a chip query for `gasolinera` does not silently filter
                    // what the rider types.
                    // The pill writes the shared Flow, so the TFT mirror shows what the
                    // rider is typing as they type it.
                    onQuery = { KoveState.searchQuery.value = it; KoveState.searchChipQuery.value = "" },
                    onVoice = onVoice,
                    onClear = {
                        KoveState.searchQuery.value = ""
                        KoveState.searchChipQuery.value = ""
                        KoveRuntime.searchResults.value = emptyList()
                    },
                    // `●` on the pill is `📍`: the same switch as the tile, so the ring opens
                    // the quick chips from the pill row itself.
                    onOpenChips = { if (poisOpen) closePois() else KoveState.poisOpen.value = true },
                    night = night,
                )
                if (poisOpen) {
                    ChipsRow(night, chipQuery) { closePois() }
                }
                if (results.isNotEmpty() && (searching || poisOpen)) {
                    ResultsList(
                        results,
                        details,
                        night,
                        route.isNotEmpty(),
                        guiding = false,
                        listH = 260.dp,
                        // In planning, pressing a row adds the place to the route, as today.
                        onPick,
                        { p -> onDetail(p) { card -> details = details + (p.placeId to card) } },
                        onAddStop,
                        onSetDestination,
                    )
                }

                // ------------------------------------------------ route card (left) + POIs of the way
                // The planning card lives on the **left** and the map buttons on the right, the
                // way Google Maps lays the phone out while riding: the thumb works on the right
                // edge, the list of stops is read on the left. The POI section is part of the
                // card: the categories are ticked here, and the POIs found in the corridor of
                // the route are listed in route order, so a stop can be dropped mid-ride.
                //
                // It is the **last child of the same column** as the pill and the results, not
                // a sibling aligned `BottomStart`: as a sibling the card is measured with the
                // whole screen height and painted **over** the results list, so the rider
                // picked a result that the card was covering. As a weighted child it gets the
                // space the results leave (`fill = false`, so it never steals their 260 dp) and
                // hangs at the bottom of the free area.
                if (route.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .weight(1f, fill = false)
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
                            radars,
                            radarWatch,
                            poisOpen,
                            onStartNav,
                            onClearRoute,
                            onRemove,
                            onMove,
                            onOverview,
                            { onMoto(!motoRouting) },
                            { onNoHighways(!noHighways) },
                            { onNoTolls(!noTolls) },
                            // The group chips are **switches of the POI list**: ticking a group
                            // opens the list (the rider has asked for that category), and tapping
                            // a group that is **already active** unticks it and hides the list, so
                            // one press on the chip is the whole switch. `poiCats` is the Flow
                            // value read at the press, so the state is computed here, not read back
                            // after `onPoiCat` (the Flow updates asynchronously).
                            { key ->
                                val wasOn = poiCats.contains(key)
                                onPoiCat(key)
                                // Unticking a group closes the POI UI as a whole, the same
                                // door as `📍` and the `✕` of the chips row.
                                if (wasOn) closePois() else KoveState.poisOpen.value = true
                            },
                            onAddPoi,
                            { onRadarWatch(!radarWatch) },
                            census,
                            onUpdateCensus,
                            routeVariants,
                            variantsBusy,
                            showAlt,
                            activeKey,
                            onCalcVariants,
                            onPickVariant,
                            { onShowAlt(!showAlt) },
                        )
                    }
                }
            }
        }

        // ------------------------------------------------ the radar card (top-left, while guiding)
        // Google Maps puts its speed-camera card at the top-left of the map, and this is
        // the same slot: the radar ahead, its limit and the metres of route left to it.
        // It is drawn **while guiding**, because the 1 Hz radar watch only runs on the
        // guidance feed; the planning list lives in the route card. `radarAhead` is a
        // delegated Flow value, so it is copied to a local before the null check (a smart
        // cast on a delegate is not allowed).
        val ahead = radarAhead
        if (radarWatch && ahead != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 12.dp, top = if (navRunning) 12.dp else 72.dp),
            ) {
                RadarCard(ahead, night, navRunning)
            }
        }

        // ------------------------------------------------ the progress bar (guiding)
        // The bar the rider asked for, on the **same geometry** the radar watch uses. The
        // SDK's trip progress bar lives inside the `NavigationView`: its content is not
        // readable and its marks are not ours to place, so the marks of a Kove ride (the
        // waypoints, the gas stations, the radars that face us) go on a bar the app lays
        // out. It hangs under the radar card, in the same top-left slot, because the SDK's
        // cards and footer sit bottom-center.
        if (navRunning && barTotal > 0 && barMarks.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(
                        start = 12.dp,
                        top = if (radarWatch && ahead != null) 96.dp else 12.dp,
                    ),
            ) {
                GuidanceProgressStrip(barMarks, barTotal, barKm, night)
            }
        }

        // ------------------------------------------------ the search **while guiding**
        // The rider adds a stop mid-ride: `📍` in the button column opens this block, the
        // same pill, the same quick chips and the same results the planning UI has, so a
        // search while guiding answers in the same top-left slot. It is drawn **after**
        // the radar card and the progress bar, so the search covers them, and the full-width
        // list covers the SDK's own turn card while it is open: the radar alerts keep
        // running (the 1 Hz watch, the voice, the buzz and the Kove HUD are not UI), the SDK
        // keeps guiding in the background, and closing the search (`✕` in the chips row, or
        // `📍` again, in the phone and on the TFT mirror) gives the turn card back. The list
        // is capped at 200 dp so the pill, the chips and the list never reach the SDK's
        // footer (the ETA card) at the bottom.
        //
        // With a route active, each row carries `＋` (the stop **in the km of the route**,
        // the same `＋` the corridor POIs use) and `🏁` (the destination of the ride), and
        // both re-compute the guided route. The SDK re-announces the turn card, the voice
        // and the Kove HUD (NAVI JSON) on the new route, so pressing `＋` on the bike is a
        // **physical-device test**, not a preview.
        if (navRunning && poisOpen) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                SearchPill(
                    query = query,
                    onQuery = { KoveState.searchQuery.value = it; KoveState.searchChipQuery.value = "" },
                    onVoice = onVoice,
                    onClear = {
                        KoveState.searchQuery.value = ""
                        KoveState.searchChipQuery.value = ""
                        KoveRuntime.searchResults.value = emptyList()
                    },
                    // The guiding block is drawn only when `📍` is open, so `●` on the pill
                    // is the door that gives the SDK's turn card back (the same `✕` of the
                    // chips row).
                    onOpenChips = { closePois() },
                    night = night,
                )
                ChipsRow(night, chipQuery) { closePois() }
                if (results.isNotEmpty()) {
                    ResultsList(
                        results,
                        details,
                        night,
                        route.isNotEmpty(),
                        guiding = true,
                        listH = 200.dp,
                        // Pressing a row while guiding **inserts** the stop in the route (at
                        // its km), the same press as `＋`: appending a stop at the end of a
                        // ride the rider is already on is not what a press on a result means
                        // in the middle of a route.
                        { p -> if (route.isNotEmpty()) onAddStop(p) else onPick(p) },
                        { p -> onDetail(p) { card -> details = details + (p.placeId to card) } },
                        onAddStop,
                        onSetDestination,
                    )
                }
            }
        }

        // ------------------------------------------------ the layers panel (top-right)
        // `🗺` opens the panel as a **sibling** of the button column, pinned `TopEnd`,
        // and not as the column's first child. Measured on the bike phone (1080x2400 at
        // 450 dpi, 853 dp tall): as a child of the bottom-aligned column, opening the
        // panel grew the column; the column clamps its own height to the screen and
        // lays its children from the top, so the tiles that come after the panel are
        // painted **below** the bottom edge — `N` slid from y 1093 to y 1240 and `■` went
        // out of the screen when `🗺` opened. As a sibling, the panel drops under the
        // pill like Google Maps' layers card, and the tiles keep their fixed bottom
        // anchor whatever the panel measures.
        //
        // `heightIn` + `verticalScroll`: the panel gets the height the screen leaves
        // above the button block, and its chips scroll inside it, so the panel can never
        // push the buttons. The chip rows are `LazyRow` for the same reason the route
        // card's row is: with the word chips, `Tráfico` `Voz` `Noche` `Radares` needed
        // 281 dp against the panel's 280 dp inner width, so a plain `Row` squeezed the
        // last chip into four wrapped lines, the panel measured 369 dp, and that is what
        // overflowed the column. The switch row is icon tiles now (4 × 44 dp + 8 dp =
        // 200 dp), the map-type row is words, so `LazyRow` stays for both.
        //
        // The bars are budgeted by hand (the insets are not readable in
        // `BoxWithConstraints`), and so is the 64 dp of the pill: the panel starts
        // **under** the pill, so it never covers the search box.
        if (layersOpen) {
            // `maxWidth`/`maxHeight` are read **outside** the `Box` content lambda: they
            // belong to the `BoxWithConstraintsScope` receiver, and the lambda brings
            // `BoxScope` in as the implicit receiver, so Kotlin refuses the implicit
            // access inside it (the compile error is exactly this).
            // The bars are budgeted at their real size on the bike phone (48 dp of status
            // bar + 48 dp of navigation bar), and the 8 dp of the gap: with the 48 dp the
            // panel bottom landed **on top** of the `N` tile.
            val btnBlock = 44.dp * 6 + 8.dp * 5 + 120.dp + 96.dp
            val panelW = (maxWidth - 24.dp).coerceAtLeast(180.dp)
            val panelH = (maxHeight - btnBlock - 64.dp - 8.dp).coerceAtLeast(96.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 64.dp, start = 12.dp, end = 12.dp),
            ) {
                LayersPanel(
                    night,
                    mapType,
                    traffic,
                    voiceGuidance,
                    route.size > 1,
                    radarWatch,
                    census,
                    onMapType,
                    onTraffic,
                    onVoiceGuidance,
                    onNight,
                    onOverview,
                    onRadarWatch,
                    onUpdateCensus,
                    mirrorCam,
                    cameraLine,
                    onMirrorCam,
                    tftUi,
                    onTftUi,
                    routeVariants,
                    variantsBusy,
                    showAlt,
                    activeKey,
                    onCalcVariants,
                    onPickVariant,
                    { onShowAlt(!showAlt) },
                    maxW = panelW,
                    maxH = panelH,
                )
            }
        }

        // ------------------------------------------------ the right button column
        // Google Maps' map controls stacked on the **right**: north, zoom, layers, quick
        // POIs and stop. **Drawn last**, so they paint over the layers panel and the
        // route card. The bottom padding clears the SDK's **recenter button**
        // (`Centrar`), which the NavigationView lays out in the corner: left uncovered,
        // it sits on top of the last button of the column and eats its taps.
        // The inset padding lands **before** the 120 dp: the column is measured from
        // the edge of the safe area, so the last button clears the system buttons of
        // the navigation bar, not just the SDK footer.
        //
        // The tiles **shrink** when the screen is not tall enough for six 44 dp tiles,
        // their spacing, the 120 dp and the bars (a landscape phone is 384 dp tall): as
        // with the panel, fixed tiles overflow the bottom-aligned column and the last
        // tiles are drawn under the bottom edge, so the tile size is the height the
        // screen leaves divided by the six tiles, capped at 44 dp. Measured with the size
        // clamped at 36 dp: 6×36 + 5×8 + 120 + the bars = 400 dp on a 384 dp screen, and
        // the last two glyphs came out of their tiles, squeezed. The glyph **follows** the
        // tile, so a small tile keeps its sign inside.
        //
        // **Seven** tiles while guiding: `📍` (the door of the guiding search block) is drawn
        // in both modes, and `■` (stop) joins the column while guiding, so the budget counts
        // the tiles the column has in each mode, not a fixed six.
        val tiles = if (navRunning) 7 else 6
        val tile = ((maxHeight - 120.dp - 96.dp - 8.dp * (tiles - 1)) / tiles).coerceIn(20.dp, 44.dp)
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(start = 12.dp, end = 12.dp, bottom = 120.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            MapBtn(RemoteUiKeys.TILE_NORTH, night, onClick = onNorth, tile = tile)
            // Google Maps' recenter: the camera goes back to the rider. The SDK recenter
            // button is off on the phone (it lives in the column the rider reaches), and
            // the handlebar ENTER does the same through `CameraMirror.phoneCenter`.
            MapBtn(RemoteUiKeys.TILE_CENTER, night, onClick = onCenter, tile = tile)
            MapBtn(RemoteUiKeys.TILE_ZOOM_IN, night, onClick = onZoomIn, tile = tile)
            MapBtn(RemoteUiKeys.TILE_ZOOM_OUT, night, onClick = onZoomOut, tile = tile)
            MapBtn(RemoteUiKeys.TILE_LAYERS, night, layersOpen, { KoveState.layersOpen.value = !layersOpen }, tile = tile)
            // `📍` is the switch of **both** POI lists (groups + individual POIs, in the pill
            // row, the results and the route card): it is one switch for both, and closing
            // takes the active group and its list with it (`closePois`).
            //
            // The tile is drawn **while guiding too**: it is the door of the guiding search
            // block above, so a stop can be looked up and added mid-ride. The `✕` of the
            // chips row closes the same state, so the two modes share one switch.
            MapBtn(
                RemoteUiKeys.TILE_POIS,
                night,
                poisOpen,
                { if (poisOpen) closePois() else KoveState.poisOpen.value = true },
                tile = tile,
            )
            if (navRunning) {
                // The stop lives here, not in the SDK footer: the rider reaches it in the
                // same column as the zoom, and the SDK's footer stays free for its own
                // ETA card.
                MapBtn(RemoteUiKeys.TILE_STOP, night, false, onStop, GoogleRed, tile = tile)
            }
        }
    }
}

@Composable
private fun SearchPill(
    query: String,
    onQuery: (String) -> Unit,
    onVoice: () -> Unit,
    onClear: () -> Unit,
    /** The pill with `●` on the remote: the pill is a **door**, not a keyboard. Pressing the
     *  ringed pill opens the quick chips (`📍`), because a rider with gloves cannot type on
     *  the phone, and the chip row is what a ring can reach without a keyboard. */
    onOpenChips: () -> Unit,
    night: Boolean,
) {
    Box(
        modifier = Modifier
            .remoteUiTarget(RemoteUiKeys.PILL, "Buscar lugar", onOpenChips)
            .padding(12.dp)
            .fillMaxWidth()
            .height(52.dp)
            .background(if (night) PillDark else PillLight, RoundedCornerShape(26.dp))
            .border(1.dp, if (night) SubtleDark else SubtleLight, RoundedCornerShape(26.dp))
            .remoteUiRing(RemoteUiKeys.PILL, 26.dp),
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
                    // Same rule as the map buttons: the ink follows the **map's** night
                    // flag, because the pill is `PillLight`/`PillDark`, not the theme.
                    color = if (night) OnSurfaceDark else OnSurfaceLight,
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
            // `✕` clears the pill: the query and the results go back to empty, so the
            // debounced search stops with them and the list closes. Without it, the only
            // way to clear the pill was backspacing the text one char at a time.
            if (query.isNotEmpty()) {
                Text(
                    "✕",
                    fontSize = 16.sp,
                    color = GoogleBlue,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.PILL_CLEAR, "Borrar búsqueda", onClear)
                        .remoteUiRing(RemoteUiKeys.PILL_CLEAR, 8.dp)
                        .clickable(onClick = onClear)
                        .padding(horizontal = 4.dp),
                )
            }
            Text(
                "🎤",
                fontSize = 16.sp,
                color = GoogleBlue,
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.PILL_VOICE, "Voz para buscar", onVoice)
                    .remoteUiRing(RemoteUiKeys.PILL_VOICE, 8.dp)
                    .clickable(onClick = onVoice),
            )
        }
    }
}

/**
 * The row of quick POI chips (`📍`), the same in the two modes: the planning column and the
 * guiding search block draw it from the same shared Flows, so a chip pressed on the phone
 * (or on the TFT mirror) writes the query once. A group chip is a **switch**: tapping the
 * active one deactivates it and hides its list, tapping an off chip sets the query and the
 * list comes with the search. `✕` at the end is the door that closes the POI UI as a whole
 * (the same door as `📍`).
 */
@Composable
private fun ChipsRow(night: Boolean, chipQuery: String, onClose: () -> Unit) {
    // The row is a **lazy** row: the quick chips are 11 controls and the phone composes ~5, so
    // `Farmacia`, `Parking` and the `✕` que cierra la UI de paradas no entran en el anillo
    // mientras la fila no se desplazara (see `remoteUiSection`, the scroll door of
    // `RemoteUiFocus`, and `TODO-mando-ui.md` P1).
    val chipsState = rememberLazyListState()
    LazyRow(
        state = chipsState,
        modifier = Modifier.remoteUiSection(
            RemoteUiKeys.SECTION_CHIPS,
            "chips de paradas",
            chipsState,
            vertical = false,
            // The rows of the section, in the order the LazyRow draws them, with the `✕` at the
            // end: the row that arrives under the ring is the chip the rider wants to read.
            rowsOf = { RemoteUiKeys.rowsOfChips(PlacesSearch.QUICK_CHIPS.map { it.first }) },
        ),
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(PlacesSearch.QUICK_CHIPS) { (label, q) ->
            MapChip(
                label = label,
                selected = chipQuery == q,
                night = night,
                onClick = {
                    val wasOn = chipQuery == q
                    KoveState.searchChipQuery.value = if (wasOn) "" else q
                    KoveState.searchQuery.value = if (wasOn) "" else label
                    if (wasOn) KoveRuntime.searchResults.value = emptyList()
                },
            )
        }
        item {
            MapChip(RemoteUiKeys.CHIPS_CLOSE, false, night) { onClose() }
        }
    }
    RemoteUiScrollHint(chipsState, night, "chips")
}

/**
 * The autocomplete results as Google Maps' white cards. The list is drawn in the planning
 * column (260 dp, as today) **and** in the guiding search block (200 dp, so the SDK's own
 * cards and footer stay free at the bottom of the screen), and the rows carry the two
 * route actions when a route is active:
 *
 * - `＋` drops the place **in the route**, at the km it projects to on the corridor (the
 *   same `＋` the POI rows of the route card use), not at the end;
 * - `🏁` is Google Maps' `Llegar aquí`: the place is the destination of the ride.
 *
 * Both re-compute the guided route (`startGuidance`), so the SDK line, the voice and the
 * Kove HUD follow the new stops. The place card is fetched on an explicit press (`★`),
 * because `FetchPlace` is billable and must never run on the whole autocomplete list.
 */
@Composable
private fun ResultsList(
    results: List<Prediction>,
    details: Map<String, PlaceCard>,
    night: Boolean,
    routeActive: Boolean,
    guiding: Boolean,
    listH: Dp,
    onPick: (Prediction) -> Unit,
    /** `★` on a row: the place card is fetched on the explicit press. The **caller** owns
     *  the `details` map (the phone screen keeps it as state), so the callback lands the
     *  card there; a `val` parameter of this composable cannot be reassigned.
     */
    onShowDetail: (Prediction) -> Unit,
    onAddStop: (Prediction) -> Unit,
    onSetDestination: (Prediction) -> Unit,
) {
    val resultsState = rememberLazyListState()
    LazyColumn(
        state = resultsState,
        modifier = Modifier
            .fillMaxWidth()
            .height(listH)
            .remoteUiSection(
                RemoteUiKeys.SECTION_RESULTS,
                "resultados",
                resultsState,
                rowsOf = { RemoteUiKeys.rowsOfResults(results, routeActive, starRung = true) },
            ),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
    ) {
        items(results) { p ->
            ResultRow(
                p,
                night,
                details[p.placeId],
                routeActive,
                onPick,
                // The place card is fetched on an explicit press: FetchPlace is billable, so
                // it never runs on the whole autocomplete list.
                { onShowDetail(p) },
                onAddStop,
                onSetDestination,
            )
        }
    }
    RemoteUiScrollHint(resultsState, night, "resultados")
    if (routeActive) {
        Text(
            "＋ lo pone en el km de la ruta · 🏁 lo pone como destino · la guía se recalcula",
            fontSize = 10.sp,
            color = if (night) SubtleDark else SubtleLight,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    } else if (guiding) {
        Text(
            "sin ruta activa: la fila añade el stop al final",
            fontSize = 10.sp,
            color = if (night) SubtleDark else SubtleLight,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

@Composable
private fun MapChip(
    label: String,
    selected: Boolean,
    night: Boolean,
    /** The id the ring walks on. It defaults to the label, which is unique inside a screen,
     *  and is a parameter because the **same** chip lives in two places at the same time:
     *  `Alternativas` is drawn in the route card **and** in the layers panel, and two
     *  targets with one id replace each other in the ring list, so the rider rings the
     *  chip they see and `●` presses the one they cannot see. */
    id: String = label,
    onClick: () -> Unit,
) {
    val bg = if (selected) GoogleBlueSoft else if (night) PillDark else PillLight
    // A chip that is **not** ticked is read before it is pressed, so its letter is the
    // darkest value the palette has in each mode: Google's dark gray `#3C4043` on the
    // white chip of the day map, and the near-white `#E8EAED` on the dark chip of the
    // night map. The old `onSurface`/`SubtleDark` pair made an un-ticked group hard to
    // read against its own chip.
    val fg = if (selected) GoogleBlue else if (night) OnSurfaceDark else ChipGrayDark
    Text(
        label,
        fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        color = fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .remoteUiTarget(id, label, onClick)
            .background(bg, RoundedCornerShape(18.dp))
            .border(1.dp, if (night) SubtleDark else SubtleLight, RoundedCornerShape(18.dp))
            .remoteUiRing(id, 18.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/** Google Maps' square map button: white tile (dark pill at night), thin border, glyph
 *  centred. `selected` paints it in Google blue (the layers and POI switches), `accent`
 *  is the Google red of the stop. `desc` is the word the glyph stands for, read by
 *  TalkBack (`contentDescription`): the icon-only switches are named by their glyph, so
 *  the name lives in the accessibility tree, not on the screen. */
@Composable
private fun MapBtn(
    glyph: String,
    night: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit,
    accent: Color = Color.Unspecified,
    tile: Dp = 44.dp,
    desc: String? = null,
) {
    Box(
        modifier = Modifier
            .remoteUiTarget(glyph, desc ?: glyph, onClick)
            .size(tile)
            .background(if (night) PillDark else PillLight, RoundedCornerShape(12.dp))
            .border(1.dp, if (night) SubtleDark else SubtleLight, RoundedCornerShape(12.dp))
            .remoteUiRing(glyph, 12.dp)
            .clickable(onClick = onClick)
            .then(if (desc != null) Modifier.semantics { contentDescription = desc } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            glyph,
            fontSize = (tile.value * 0.42f).sp,
            fontWeight = FontWeight.Bold,
            // The letter is picked by the **map's** night flag, not by
            // `MaterialTheme.onSurface`: the tile background is `PillLight`/`PillDark`
            // (the app's own palette, driven by `night`), while the theme follows the
            // **system** night mode. Measured on the phone (system night mode on, app day
            // map): the tile was white `#FFFFFF` and the glyph came out `#E8EAED`, so the
            // six buttons read as disabled. On the other pair (system day, app night map)
            // it is the inverse: dark letter on a dark tile.
            color = when {
                accent != Color.Unspecified -> accent
                selected -> GoogleBlue
                night -> OnSurfaceDark
                else -> OnSurfaceLight
            },
        )
    }
}

/** The layers panel the `🗺` button opens: the map type, the traffic layer, night, the
 *  SDK voice guidance, the radar watch (with the state of the OSM census) and
 *  `Ver ruta`. They are chips, the same shape as the rest of the planning UI, so the
 *  night palette and the selection state read the same. */
@Composable
private fun LayersPanel(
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

/** Google red, the colour Google Maps uses for the stop and for over-limit. */
private val GoogleRed = Color(0xFFEA4335)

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
private fun VariantsSection(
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

@Composable
private fun ResultRow(
    p: Prediction,
    night: Boolean,
    card: PlaceCard?,
    /** A route is active: the row gets `＋` (stop in the km of the route) and `🏁` (the
     *  destination of the ride). With no route, pressing the row adds the stop, as today.
     */
    routeActive: Boolean,
    onPick: (Prediction) -> Unit,
    onShowDetail: () -> Unit,
    onAddStop: (Prediction) -> Unit,
    onSetDestination: (Prediction) -> Unit,
) {
    val distance = p.distanceLabel()
    val category = p.categoryLabel()
    // The row is a control of the ring: `▲▼` walk the autocomplete list (only the rows
    // that are composed, inside the scroll viewport, are in the list), and `●` runs the
    // press the row would get with a thumb: add the stop in planning, insert it at the km
    // of the route while guiding (the caller picks). The id is the place id, so the row
    // keeps its ring when the list is re-ordered by a new search.
    val rowId = RemoteUiKeys.resRow(p.placeId)
    Row(
        modifier = Modifier
            .remoteUiTarget(rowId, p.primary, { onPick(p) })
            .fillMaxWidth()
            .background(if (night) PillDark else PillLight, RoundedCornerShape(14.dp))
            .remoteUiRing(rowId, 14.dp)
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
        if (routeActive) {
            // `＋` = the stop **in the route**, at the km it projects to; `🏁` = the
            // destination. Both re-compute the guided route, so the SDK line, the voice and
            // the Kove HUD follow the change. Google red on `🏁` is the colour Google Maps
            // gives the destination, so the two presses are not read as one.
            Text(
                "＋",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = GoogleBlue,
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.resAddStop(p.placeId), "＋ ${p.primary}", { onAddStop(p) })
                    .remoteUiRing(RemoteUiKeys.resAddStop(p.placeId), 8.dp)
                    .clickable { onAddStop(p) }
                    .padding(horizontal = 6.dp),
            )
            Text(
                "🏁",
                fontSize = 14.sp,
                color = GoogleRed,
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.resFlag(p.placeId), "🏁 ${p.primary}", { onSetDestination(p) })
                    .remoteUiRing(RemoteUiKeys.resFlag(p.placeId), 8.dp)
                    .clickable { onSetDestination(p) }
                    .padding(horizontal = 6.dp),
            )
        }
        Text(
            "★",
            fontSize = 14.sp,
            color = GoogleBlue,
            modifier = Modifier
                .remoteUiTarget(RemoteUiKeys.resCard(p.placeId), "★ ${p.primary}", onShowDetail)
                .remoteUiRing(RemoteUiKeys.resCard(p.placeId), 8.dp)
                .clickable(onClick = onShowDetail)
                .padding(horizontal = 6.dp),
        )
    }
}

/** The route card: the waypoints in order (last = destination), Google Maps style, with
 *  the routing chips, the POIs found in the corridor of the route, and the radars of the
 *  corridor (the OSM census, read-only: a camera is an alert, not a stop). */
@Composable
private fun RouteCard(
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
    census: String,
    onUpdateCensus: () -> Unit,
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
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            LazyColumn(
                state = wayState,
                modifier = Modifier
                    .heightIn(max = 150.dp)
                    .remoteUiSection(
                        RemoteUiKeys.SECTION_WAYPOINTS,
                        "paradas de la ruta",
                        wayState,
                        rowsOf = { RemoteUiKeys.rowsOfWaypoints(route) },
                    ),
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
            LazyRow(
                state = catsState,
                modifier = Modifier.remoteUiSection(
                    RemoteUiKeys.SECTION_POI_CATS,
                    "categorias de paradas",
                    catsState,
                    vertical = false,
                    rowsOf = {
                        RemoteUiKeys.rowsOfCats(
                            RoadPois.CATS.map {
                                if (it.key == "radar") RemoteUiKeys.CHIP_RADAR_LIST else it.label
                            },
                        )
                    },
                ),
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
                LazyColumn(
                    state = poiState,
                    modifier = Modifier
                        .heightIn(max = 120.dp)
                        .remoteUiSection(
                            RemoteUiKeys.SECTION_POIS,
                            "POIs del camino",
                            poiState,
                            rowsOf = { RemoteUiKeys.rowsOfPois(roadPois) },
                        ),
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
                LazyColumn(
                    state = radarState,
                    modifier = Modifier
                        .heightIn(max = 110.dp)
                        .remoteUiSection(RemoteUiKeys.SECTION_RADARS, "radares del camino", radarState),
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
                            Text(r.radar.label, fontSize = 10.sp, maxLines = 1, color = if (night) SubtleDark else SubtleLight)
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

/**
 * Google Maps' speed-camera card, in the same slot (top-left): the limit in Google red,
 * the metres of route left to the camera, and the OSM label (the road and the km the
 * mapper wrote, e.g. `A-6 Km 171.09 DIR Coruña`).
 *
 * The card is what the rider sees **while guiding**: the 1 Hz radar watch projects the
 * road-snapped position on the route, so `metros` is metres **of route**, not as the
 * crow flies. Mirrored to the TFT with the rest of the phone screen, since the Kove HUD
 * JSON has no radar fields.
 */
@Composable
private fun RadarCard(ahead: RadarAhead, night: Boolean, guiding: Boolean) {
    val meters = if (ahead.meters < 950) "${ahead.meters} m" else "%.1f km".format(ahead.meters / 1000.0)
    Row(
        modifier = Modifier
            .width(230.dp)
            .background(if (night) PillDark else PillLight, RoundedCornerShape(16.dp))
            .border(1.5.dp, GoogleRed, RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // The limit circle, the same red circle Google Maps puts on its camera card.
        Box(
            modifier = Modifier
                .size(42.dp)
                .background(GoogleRed, RoundedCornerShape(21.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                ahead.limitKmh?.toString() ?: "📷",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFFFFFF),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Radar · $meters",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            if (ahead.label.isNotBlank()) {
                Text(ahead.label, fontSize = 11.sp, maxLines = 2, color = if (night) SubtleDark else SubtleLight)
            }
            // The warning is not a decorative tag: a camera that looks the other way is
            // not a risk on this ride, so the rider must see why it is not being announced.
            Text(
                if (guiding) "aviso activo" else "lista de la ruta",
                fontSize = 10.sp,
                color = GoogleRed,
            )
        }
    }
}

/**
 * The ride as a progress bar: the line is the whole route, painted blue up to the rider,
 * with one tick per mark at its kilometre — `●` waypoint, `🏁` destination, `⛽` gas
 * station, `📷` radar that faces the rider. The summary line above says how far the rider
 * is along it, the line below counts what is ahead, so a glance answers "how much is left
 * and what do I pass on the way" without opening a card.
 *
 * It lives in the same slot as the radar card (top-left), not in the SDK's footer, which
 * the app does not own: `setTripProgressBarEnabled(false)` hides the SDK bar, and
 * `StylingOptions` can only tint it, never mark it.
 */
@Composable
private fun GuidanceProgressStrip(marks: List<ProgressMark>, totalKm: Double, kmNow: Double?, night: Boolean) {
    val wp = marks.count { it.kind == RouteProgress.WP }
    val gas = marks.count { it.kind == RouteProgress.GAS }
    val radar = marks.count { it.kind == RouteProgress.RADAR }
    Column(
        modifier = Modifier
            .width(230.dp)
            .background(if (night) PillDark else PillLight, RoundedCornerShape(16.dp))
            .border(1.5.dp, GoogleBlue, RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            if (kmNow != null) "${"%.1f".format(kmNow)} km de ${"%.1f".format(totalKm)}"
            else "${"%.1f".format(totalKm)} km de ruta",
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(26.dp)) {
            val w = maxWidth
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .align(Alignment.Center)
                    .background(if (night) SubtleDark else SubtleLight, RoundedCornerShape(3.dp)),
            )
            if (kmNow != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((kmNow / totalKm).toFloat().coerceIn(0f, 1f))
                        .height(5.dp)
                        .align(Alignment.Center)
                        .background(GoogleBlue, RoundedCornerShape(3.dp)),
                )
            }
            marks.forEach { m ->
                val frac = (m.km / totalKm).toFloat().coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .align(Alignment.Center)
                        .offset(x = (w * frac) - 9.dp)
                        .background(if (night) PillDark else PillLight, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        when (m.kind) {
                            RouteProgress.DEST -> "🏁"
                            RouteProgress.GAS -> "⛽"
                            RouteProgress.RADAR -> "📷"
                            else -> "●"
                        },
                        fontSize = 10.sp,
                        color = if (m.kind == RouteProgress.DEST) GoogleRed else Color.Unspecified,
                    )
                }
            }
        }
        Text(
            "$wp paradas · $gas ⛽ · $radar 📷",
            fontSize = 11.sp,
            color = if (night) SubtleDark else SubtleLight,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
