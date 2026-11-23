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
import androidx.compose.foundation.layout.asPaddingValues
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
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
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.MapBottomBand
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.MapLeftBand
import es.penlopjo.kovenav.core.MapTopBand
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RouteRoad
import es.penlopjo.kovenav.core.RouteCardRules
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoutingFlags
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.GuidanceCard
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.kovePalNow

/**
 * The phone map screen, in the Google Maps shape:
 *
 * - the map fills the whole screen: the `map` slot is the SDK `NavigationView`, which
 *   paints the route over the roads, the gray trail already driven, the blue dot, and
 *   its own cards (turn header, ETA card, trip progress, speedometer, speed limit,
 *   recenter button, traffic cards, report-incident button, stop chip in the footer);
 * - a white rounded **search pill** with a mic, the **quick chips** row of bike stops
 *   (the row opens when the rider taps the bar, and `●` on the ringed pill presses the same
 *   door), and the autocomplete results as white cards with photo square, distance, category
 *   and the place card line (rating · address · open/closed);
 * - the **right column of map buttons**, stacked like Google Maps' controls: `N` (the
 *   camera back to north-up), `+` and `−` (one zoom step each), `🗺` (the layers panel:
 *   `Mapa`/`Relieve`/`Foto`, the icon tiles `🚗` (traffic), `🔊` (voice), `🌙` (night),
 *   `📷` (radar alerts), `Ver ruta`), `🛣` (the routes block inside the card) and `■` (stop,
 *   shown while guiding). The `📍` tile is **gone**: the POI chips row has one door, the search
 *   bar the rider is looking at, and a tile that opened a row of the pill was a second door for
 *   the same state. Six tiles while planning, seven while guiding.
 *   They
 *   stay on the **right** while guiding, because the SDK's cards and footer sit
 *   bottom-center, so the thumb reaches them without covering the turn card. `🗺` opens
 *   the panel as an **overlay pinned to the top-right**, never inside the column: as a
 *   column child the tiles slid down and off the bottom of the screen when the panel
 *   opened (see the layout note in the code);
 * - the route card on the **left** when planning: the waypoints in order, `Seguir`,
 *   `Vaciar`, `Calcular` and — with `🛣` open — the rows of the 4 route types. Radar is **not**
 *   in the card: the card is the route surface, and a speed camera is not a route action. The
 *   radar lives in its own surfaces: the **`📷` switch** of the layers panel (`Radares avisos`),
 *   the **radar card** at top-left, the `Radar` **category** of the chips row (the census rows,
 *   read-only: a speed camera is not a stop the rider can add), the `📷` ticks of the route line and the
 *   radar pins of the map overlay. The census comes from the OSM dataset in the APK
 *   ([RadarStore]); the corridor of the POI rows is sampled in **circles of 3 km along the
 *   polyline, starting on the rider** (see [RoadPois]).
 * - the **radar card** at top-left, shown **while guiding**: the radar ahead, its limit
 *   and the metres left, in CartoDroid yellow. It is the **1000 m band** of the 1 Hz radar watch
 *   ([RadarWatch]), whose **one** door is the `📷` switch of the layers panel (`Radares avisos`):
 *   **500 m** adds the voice
 *   (`Radar 50, 500 metros`, only when `Voz` is on) and **200 m** the voice + the buzz.
 *   Each band is announced once per radar per ride, radars that look the other way are
 *   skipped, and the watch runs on the projected route metres, not as the crow flies. The
 *   card is mirrored to the TFT as everything on this screen is.
 * - the **route line** at the left: the whole route as a vertical rail painted cyan (CartoDroid
 *   `colorAccent`) from the start to the rider, with one tick per mark ahead and the label of the road
 *   **ahead** of the rider (`⛽ 2,4 km`, `📷 950 m`, `🏁 35,6 km`). The horizontal strip is removed:
 *   a bar in the top-left stack plus a rail on the left is the same progress painted twice, and the
 *   strip took map under the radar card. The marks, the projection and the `kmAhead` come from the
 *   same pure [RouteLine] math the painted panel uses.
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
 * Everything here is **planning UI**: the chips, results and route card go out while guiding,
 * because during navigation Google Maps shows the map and the SDK's own cards, and the stop chip
 * lives inside the SDK's footer. Two turn cards stacked, or a search box over the ETA card, read
 * as a bug on a bike screen. The **pill is the exception**: it is drawn guiding too, because it is
 * the only door of the chips row, and a mid-ride stop has to be reachable with the phone in the
 * pocket (the pill hangs under the measured SDK card, see the guiding block below).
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
    /** `Calcular` in the card's routes block (the only door, behind `🛣`): the SDK is asked for the
     *  routes of the same destination with the other route types (see NavCoordinator.sweepVariants). */
    onCalcVariants: () -> Unit,
    /** Press of one route row (`card/alt::<n>`): la fila seleccionada del motor. En ONROAD la fila
     *  pone la ruta de ese tipo y dibuja; en OFFROAD la fila es el camino del router y la presión lo
     *  marca. Ninguna fila arranca la guía: `Seguir` es la puerta. */
    onPickRow: (Int) -> Unit,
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
    val night by KoveState.nightMode.collectAsState()
    // The routes the SDK computed for the same destination and the state of the probe sweep. The
    // `✓` of the list is the route type the Ajustes block is on, so the key is the key of that
    // type (see [RouteType]): the routing knobs are no longer chips, so the key is not built from
    // chips.
    val routeVariants by KoveState.routeVariants.collectAsState()
    val variantsBusy by KoveState.variantsBusy.collectAsState()
    // La familia de rutas (`Rutas solo por caminos legales`) decide qué motor ha contestado, el
    // camino del router y la fila que el rider ha tocado: la carta pinta las filas de ese motor, y
    // el modelo de filas es uno (`RouteFamily.rowsOf`), así que la carta pintada de la Kove pinta las
    // mismas filas con las mismas claves.
    val legalPathsOnly by KoveState.legalPathsOnly.collectAsState()
    val osmPlan by KoveState.osmPlan.collectAsState()
    val selectedRow by KoveState.selectedRow.collectAsState()
    // The camera mirror switch (see [CameraMirror]): the two mirror chips of the panel are the
    // switches, and which screen owns the camera is diagnosis, so it lives in the log, not in a
    // line of the panel.
    val mirrorCam by KoveState.mirrorOn.collectAsState()
    // The UI mirror switch (see [TftMirrorScreen]).
    val tftUi by KoveState.tftUiMirror.collectAsState()
    val roadPois by KoveRuntime.roadPois.collectAsState()
    val poiCats by KoveRuntime.roadPoiCats.collectAsState()
    // The radar watch switch, the radar ahead, and the radars of the corridor (the marks of
    // the strip and the pins of the overlay): all Flows, no polling. The census dataset state
    // is read in the Ajustes form (the refresh door), not on this screen.
    val radars by KoveRuntime.radars.collectAsState()
    val radarWatch by KoveState.radarWatchOn.collectAsState()
    val radarAhead by KoveState.radarAhead.collectAsState()
    // The bar needs the two things the radar watch already uses: the road-snapped position
    // (`KoveState.position`, written once by the SDK's road-snapped listener) and the
    // waypoint coordinates Places resolved ([RouteStore.coords]).
    val pos by KoveState.position.collectAsState()
    val coords by RouteStore.coords.collectAsState()
    val linePts = route.mapNotNull { p -> coords[p.placeId] }
    val tbt by KoveState.tbt.collectAsState()
    // la carretera es la del SDK (`routeEnvelope`, la poligonal que publican las sondas de `Calcular` y la
    // ruta guiada): con **una sola parada** no hay poligonal de paradas, y el corredor, el radar y las
    // marcas se proyectan en la carretera que el SDK dibujó
    val env by KoveState.routeEnvelope.collectAsState()
    val roadPts = RouteRoad.of(linePts, env)
    // la línea lee el par `(kmNow, totalKm)`: el road km del SDK **sólo con la guía puesta** (el Tbt de la
    // última guía es viejo: un `remainingMeters` 0 con un `totalMeters` de 35 km pone el disco del rider
    // en la meta en el km 0 de la ruta nueva), y en planificación la carretera
    val linePair = RouteLine.progress(roadPts, navRunning, tbt.totalMeters, tbt.remainingMeters,
        pos?.latitude, pos?.longitude)
    val lineTotal = linePair.second
    val lineKm = linePair.first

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
     * map and the route, not with two rows of chips. **Tapping the search bar** (and `●` on the
     * ringed pill) opens the groups row and the individual POI lists, so the row of types lives
     * under the bar the rider is reading, and the bar is its **one** door (the `📍` tile went out of
     * the button column).
     */
    val poisOpen by KoveState.poisOpen.collectAsState()
    /** `🛣`: the door of the **routes block inside the route card** (`Calcular` + the rows of the 4
     *  route types). The card hangs bottom-left in **both** modes, so `🛣` is not a tenant of the
     *  top-right slot: `🗺` is its only door (the chips row is opened by the pill, see
     *  [KoveState.toggleLayers]), and opening `🛣` takes the card's room, not the slot. */
    val routesOpen by KoveState.routesOpen.collectAsState()
    /** The route card itself. `Seguir` closes it after guidance starts; `🛣` opens the card
     *  and its routes block. The card is visible only while this flag is open and the route is not
     *  empty. */
    val routeCardOpen by KoveState.routeCardOpen.collectAsState()
    /**
     * The `✕` of the chips row and `● doble` (the escape ladder) are the same door: they close the
     * **whole** POI UI. Closing only `poisOpen` left the list of the active group on screen with its
     * row of groups gone, so the rider read a list of POIs with no group to explain it (the chip row
     * is what says which category the list is). The pill text stays: closing the POI UI is not clearing
     * a search the rider typed. The ticked categories of the card are **not** unticked here: a tick is
     * a billable `SearchNearby`, and closing a panel must not spend one.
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

    /**
     * Tapping the search bar with a finger, `●` on the ringed pill on the phone, and `●` on the pill of
     * the painted Kove panel are **one** door: the chips row of POI types opens, the layers panel and
     * the routes block go with it (the one-slot rule lives in [KoveState.togglePois], not in this
     * layout), and the log names the surface the rider pressed.
     *
     * The door **opens**: pressing it when the row is already open does nothing. A door that toggled
     * closed the row on the press that focused the keyboard, which is the press the rider makes to fix
     * a dictated word. Closing is the `✕` of the chips row ([closePois]) and `● doble`
     * ([KoveState.escapePanels]).
     */
    fun openChips(from: String) {
        if (poisOpen) return
        KoveState.togglePois(from)
    }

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

    // The shared surfaces (`kovePalNow()`, `koveCard()`, the tile shells) read the palette from
    // this provider, so the pill, the cards, the panels and the ring change with `🌙` at the same
    // second the map does. The Material theme is driven by the same flag (see `KoveNavTheme`), so
    // the screen has **one** night state, not two (the system dark mode and the map's night).
    CompositionLocalProvider(LocalKoveNight provides night) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        map()

        // The typed results are **not** part of the chips-row switch: `poisOpen` defaults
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

        // The size of the right button column, hoisted **above** the search UI so the search
        // can reserve the same rail the column actually measures (the tiles shrink in
        // landscape, so the rail is not a constant). See the note at the column below.
        //
        // **Six tiles planning, seven guiding**: `N ◎ + − 🗺 🛣` and `■` guiding. The `📍` tile is out
        // (the search bar is the one door of the chips row), so the budget counts the tiles the column
        // really has in each mode, as the note at the panel and the note at the column both do.
        val tiles = if (navRunning) 7 else 6
        val tile = ((maxHeight - 120.dp - 96.dp - 8.dp * (tiles - 1)) / tiles).coerceIn(20.dp, 44.dp)
        // The rail the column eats from the right edge of the safe area: the tiles end 12 dp
        // inside the safe edge (their own end padding) and start `12 + tile` inside. The panels
        // pay their own 12 dp of margin inside their padding, so the rail is **only the tile +
        // the 8 dp of gap** that keeps a row action (`＋ 🏁`) from landing under the first
        // tile. Counting the 12 dp in the rail as well double-paid the margin and left a 20 dp
        // air band between the cards and the toolbar the phone does not have.
        val rail = tile + 8.dp
        // The density and the **measured walls**, hoisted above the two search blocks: the guiding pill
        // hangs under the SDK turn card, which the app cannot move (`docs/nav-sdk.md`), so its top is the
        // px the SDK card measured, never a dp budget. The route line pays the same band.
        val density = LocalDensity.current
        val topSlots = MapTopBand.slotMeasures.collectAsState().value
        val topBandPx = MapTopBand.bandPx.collectAsState().value
        val insetsTop = WindowInsets.safeDrawing.asPaddingValues(density).calculateTopPadding()
        val sdkBandDp = with(density) { (topSlots[MapTopBand.SLOT_SDK] ?: 0).toDp() }
        // The pill row hangs **under** the SDK card: `windowInsetsPadding(safeDrawing)` consumes the
        // status bar, so the padding is the wall minus the bar; with no SDK card (planning, or guiding
        // before the first turn) the pill keeps its 12 dp margin under the shade.
        val guidingPillTop = (sdkBandDp + KoveSpace.SM.dp - insetsTop).coerceAtLeast(KoveSpace.MD.dp)
        // The guiding pill is drawn **always** while guiding (it is the only door of the chips row), so
        // the guidance stack hangs under the pill row: pill height + its two 12 dp margins + one gap.
        // The floor is the room the app has always left the SDK card (`KoveSize.SDK_TOP`).
        val guidanceTop = (guidingPillTop + KoveSize.PILL_H.dp + KoveSpace.MD.dp * 2 + KoveSpace.SM.dp)
            .coerceAtLeast(KoveSize.SDK_TOP.dp)
        // The pill only pays the rail when the tiles of the right column **reach its row**: in a
        // portrait screen the column ends **above** it (measured: the pill row at y 124..176, the
        // first tile of the column at y ~214), so the box keeps its full width and its `🎤` does
        // not compete with a tile; in landscape the column is taller than the band, so the pill
        // stops at the rail too.
        val pillRail = if (maxWidth < maxHeight) 12.dp else rail
        // The **route card** (the only route surface, drawn in planning **and** guiding, anchored
        // bottom-left) has a **share** of the screen, not the space the results leave: as a weighted
        // child of the planning column it ate what the list left, and while guiding the column it
        // lived in was not composed, so the rider who had started the trip had no route surface at
        // all. 35 % is the share the planning card always had, with a floor of 150 dp so the stops,
        // `Seguir`, `Vaciar` and (with `🛣` open) `Calcular` + the rows fit.
        val cardH = (maxHeight * 0.35f).coerceAtLeast(150.dp)
        // The widths the row sizes come from are read **inside** each search Column (a
        // `ColumnWithConstraints`), where `maxWidth` is already the safe width minus the rail.

        // One slot at the top of the phone screen: the layers panel (opaque, pinned `TopEnd`) and
        // the chips row + the results cards answer to the SAME ring keys (`⬆⬇👆👆` reads the results)
        // and to `🗺`/`🛣` + the pill, and the panel paints exactly over the chips row and the results
        // (see the layout note at the panel below). Both open at once is a list the rider cannot read
        // nor press. `🗺` opening closes the chips inside `KoveState.toggleLayers`; this effect is the
        // other half, and because it watches the Flows it catches every door that opens a search: the
        // pill, a typed query, a quick chip, the dictation.
        LaunchedEffect(layersOpen, routesOpen, poisOpen, searching) {
            if ((layersOpen || routesOpen) && (poisOpen || searching)) {
                KoveState.searchTakesPanelSlot("la map screen")
            }
        }

        // ------------------------------------------------ planning UI (hidden guiding)
        // Insets first, then the 12 dp margins: the pill hangs below the status bar
        // (the notifications shade) and the results list never eats the system buttons.
        if (!navRunning) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing),
            ) {
                // The right column of map buttons owns the right edge of this band, so every full-width
                // element of the search (the pill, the chips row, the result cards) has to **stop before it**:
                // without that inset the right end of the pill (its `🎤`), the last quick chips and the right end
                // of every card (its `＋ 🏁`) lived under a tile, and the tap went to the tile painted there.
                // The rail is paid **once per element**, inside its own padding (`SearchPill` takes `rail =
                // pillRail`, the chips `Box` takes `padding(end = rail)`, `ResultsList` has a `rail` param) — and
                // **not** on this container: paid by the container and again by the element, the cards lost two
                // rails and the text column of a card fell to ~49 dp, which is what folded the words into a
// vertical strip of letters.
                // The pill hangs **below** the status bar (the notifications shade) with a **12 dp**
                // margin: `windowInsetsPadding(safeDrawing)` already consumes the bar, so the old
                // 60 dp were pure air on top of the bar (bar + air was double-counted) and the pill
                // sat at ~108 dp, far from Google Maps' position hugging the shade.
                Spacer(modifier = Modifier.height(12.dp))
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        // The pill, the chips and the results hang from the top: their bottom is the
                        // band the camera padding has to keep clear, so the route is framed in the
                        // **lower** part of the map, not under the list the rider is reading
                        // (see [MapTopBand]).
                        .topBandSlot(MapTopBand.SLOT_SEARCH_PLANNING),
                ) {
                    // The two sizes the result rows get, read from the width this container has **before**
                    // the rail: `rowSearchTiles` subtracts the rail, the paddings and the words floor.
                    val (photoTile, actionTile) = rowSearchTiles(maxWidth - rail)
                    // The heights the column gets: the row of chips only when the bar has it open, and
                    // the list is
                    // what the column has **left** once the 12 dp of margin under the status bar, the pill
                    // row (76 dp: 52 dp of pill + 12 dp of padding each side), the chips and the **35% the
                    // route card had always been given** are paid. Clamped to 120..260 dp.
                    val chipsH = if (poisOpen) 44.dp else 0.dp
                    val listH =
                        (maxHeight - 12.dp - 76.dp - chipsH -
                            if (route.isNotEmpty()) cardH else 64.dp).coerceIn(120.dp, 260.dp)
                    // The pill, the chips and the results are children of a **Column**, not of a Box: a
                    // Box paints them one over the other (which is what dropped the groups of POIs on top
                    // of the search box). The Column is the only child of the `BoxWithConstraints`, so it
                    // gets the full width, and each element pays the rail inside its own padding.
                    Column {
                        // The pill pays `pillRail` inside its own 12 dp of padding (see `SearchPill`), so
                        // a portrait pill keeps its full width and its `🎤` does not lose a tap to a tile.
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
                            // `●` on the pill and the finger tap on the bar are the same door: the chips
                            // row of POI types opens from the pill row itself (the `📍` tile is gone, so
                            // the bar is its only door), and the door opens, never closes.
                            onOpenChips = { openChips("la pill del móvil") },
                            night = night,
                            rail = pillRail,
                        )
                        if (poisOpen) {
                            Box(modifier = Modifier.padding(end = KoveSpace.MD.dp + rail).height(chipsH)) {
                                ChipsRow(night, chipQuery) { closePois() }
                            }
                        }
                        if (results.isNotEmpty() && (searching || poisOpen)) {
                            ResultsList(
                                results,
                                details,
                                night,
                                route.isNotEmpty(),
                                guiding = false,
                                listH,
                                photoTile,
                                actionTile,
                                rail,
                                // In planning, pressing a row adds the place to the route, as today.
                                onPick,
                                { p -> onDetail(p) { card -> details = details + (p.placeId to card) } },
                                onAddStop,
                                onSetDestination,
                            )
                        }
                    }
                }

                // The route card is **not** in this column any more: it is the single route
                // surface, anchored bottom-left in planning **and** guiding (see the section
                // below), so the results list gets the room the column has and the card gets its
                // share of the screen.
            }
        }

        // ------------------------------------------------ the top-left guidance stack (guiding)
        // The turn card and the radar card are **one** top-left column, not two absolute boxes: a stack
        // keeps `●` on a stop square inside the turn card, the radar below it, and one measured band slot.
        // The SDK's own turn card owns the top room when it is drawn; the left route line lives in the
        // **left band**, not in this top column, so the top stack does not paint a horizontal bar over
        // the map. The guiding pill is drawn too (it is the door of the chips row), so this column hangs
        // **under** the pill row (`guidanceTop`): the search and the turn card never paint over each
        // other, and both stay under the measured SDK wall.
        val ahead = radarAhead
        val tbt = KoveState.tbt.collectAsState().value
        val showGuidanceCard = GuidanceCard.visible(
            navRunning = navRunning,
            guidanceText = tbt.guidanceText,
            maneuver = tbt.maneuver,
            distanceToStepMeters = tbt.distanceToStepMeters,
        )
        if (showGuidanceCard || (radarWatch && ahead != null)) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(
                        start = KoveSpace.MD.dp,
                        // Under the guiding pill row while guiding, at the room the app has always left
                        // the SDK card while planning (the pill is not drawn in planning).
                        top = guidanceTop,
                    )
                    .topBandSlot(MapTopBand.SLOT_GUIDANCE),
                verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
            ) {
                if (showGuidanceCard) {
                    GuidanceTurnCard(tbt, night, onStop)
                }
                if (radarWatch && ahead != null) {
                    RadarCard(ahead, night, navRunning)
                }
            }
        }

        // ------------------------------------------------ the route line (the left rail)
        // The rail is the line the rider asked for: it **fills** with the ride, and every mark that
        // lies beside the road ahead is labelled with the km **por delante del rider**. It is a **left**
        // band slot ([MapLeftBand]): its measured right edge is what the camera padding pays, so a
        // framed route lands to the **right** of the labels, never behind them.
        //
        // Its height is the **whole room** the two measured walls leave: under the top band (SDK card,
        // app turn card, radar, layers/search) and above the route card. It is not capped at 7 rows: the
        // rider asked for the line to be as tall as the screen allows, and `RouteLine.lay` reparte las
        // marcas por el raíl entero.
        //
        // Its floor is the line's own token `KoveScroll.LINE` (2 rows: the rider and one mark), **not**
        // the scroll page floor `KoveScroll.MIN`: measured on the phone (density 3, guiding, top band
        // bottom 1224 px, route card top 1500 px), the room is 228 px = **76 dp**, so a 120 dp floor
        // painted **no** line at all — the field symptom the rider reported. Below 2 rows the rail is not
        // painted: a line of labels the rider cannot read at 60 km/h is noise over the map.
        //
        // **Read-only**: it registers no ring key and no door. What is painted is the ticked POI kinds
        // (`roadPoiCats`, the rows of Ajustes) plus the waypoints and the destination; the radar door
        // stays the `📷` tile of the layers panel. It is drawn **after** the guidance column, so the
        // guiding search block (drawn later) covers it, as it covers the column.
        //
        // The density, the top band and the band px are read **above** (the guiding pill pays the same
        // measured SDK wall), so the line pays the same numbers the pill drew.
        val bottomTopPx = MapBottomBand.topPx.collectAsState().value
        val lineMarks = RouteLine.marks(route, coords, roadPois, radars, poiCats, lineKm, lineTotal, roadPts)
        val railRoomHdp = with(density) {
            MapCentre.railHeightPx(
                topBandPx,
                bottomTopPx,
                (KoveSpace.SM * density.density).toInt(),
                constraints.maxHeight,
            ).toDp()
        }
        // The rail takes the **whole room**: tall as possible. The marks are spread by `lay`, not glued
        // to a short row stack.
        val railHdp = railRoomHdp
        // Diagnosis of the paint door, once per change: the rider cannot tell "no line" from "no room",
        // and the log is what says it. The two walls, the room, the rail the line takes and the marks it
        // has are the four numbers the door reads.
        //
        // el `LaunchedEffect` va **sin条件**, con la guardia del sig dentro del cuerpo: el `if (lineSig !=
        // lineLog)` alrededor del efecto escribía estado en composición, y la recomposición siguiente veía
        // el `if` falso y **quitaba** el nodo del efecto, así que el cuerpo nunca corría — el raíl se
        // colgaba de la banda del SDK medida (el dump lo muestra) y el log no decía la medida. La puerta
        // sin log es la puerta que no se puede comprobar en el campo.
        var lineLog by remember { mutableStateOf("") }
        val lineSig = "${lineMarks.size}:${topBandPx}:${bottomTopPx}:${railHdp.value.toInt()}"
        LaunchedEffect(lineSig) {
            if (lineSig != lineLog) {
                lineLog = lineSig
                KoveLog.add(
                    "map",
                    "línea de ruta: ${lineMarks.size} marca(s), banda arriba " +
                        "${topBandPx}px, carta arriba ${bottomTopPx}px, sala ${railRoomHdp.value.toInt()}dp, " +
                        "raíl ${railHdp.value.toInt()}dp -> " +
                        if (lineMarks.isNotEmpty() && lineTotal > 0.0 && railHdp >= KoveScroll.LINE.dp) "pintada" else "no pintada",
                )
            }
        }
        if (lineMarks.isNotEmpty() && lineTotal > 0.0 && railHdp >= KoveScroll.LINE.dp) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(
                        start = KoveSpace.MD.dp,
                        top = with(density) { topBandPx.toDp() } + KoveSpace.SM.dp,
                    ),
            ) {
                PhoneRouteLine(lineMarks, lineTotal, lineKm, railHdp.value.toInt(), night)
            }
        }

        // ------------------------------------------------ the search **while guiding**
        // The rider adds a stop mid-ride: **tapping the pill bar** (and `●` on the ringed pill, in the
        // phone and on the painted panel) opens the chips row, the same pill, the same quick chips and
        // the same results the planning UI has. The **pill is drawn while guiding always**: a door that
        // only exists when the row is already open is a door the rider cannot press, and the `📍` tile
        // that opened this block is gone, so the bar is the only door of the POI types in both modes.
        //
        // The pill row hangs **under** the SDK turn card (`guidingPillTop`, the px the SDK card measured,
        // see [MapTopBand.SLOT_SDK]), so opening the search never paints over the instruction the rider
        // is reading; the chips and the list come under the pill, and the guidance stack hangs under
        // them (`guidanceTop`). The radar alerts keep
        // running (the 1 Hz watch, the voice, the buzz and the Kove HUD are not UI), the SDK
        // keeps guiding in the background, and closing the search (`✕` in the chips row, `● doble` of
        // the escape ladder, on the phone and on the TFT mirror) gives the guidance column back. The
        // list is capped at 200 dp so the pill, the chips and the list never reach the SDK's
        // footer (the ETA card) at the bottom.
        //
        // With a route active, each row carries `＋` (the stop **in the km of the route**,
        // the same `＋` the corridor POIs use) and `🏁` (the destination of the ride), and
        // both re-compute the guided route. The SDK re-announces the turn card, the voice
        // and the Kove HUD (NAVI JSON) on the new route, so pressing `＋` on the bike is a
        // **physical-device test**, not a preview.
        if (navRunning) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = guidingPillTop)
                    .topBandSlot(MapTopBand.SLOT_SEARCH_GUIDING)
                    // The rail is **not** applied to this container: each full-width element pays it
                    // once inside its own padding (`SearchPill` with `rail = pillRail`, the chips `Box`
                    // with `padding(end = rail)`, `ResultsList` through its `rail` param). `maxWidth`
                    // here is the width **before** the rail, which is why the row sizes read
                    // `rowSearchTiles(maxWidth - rail)`.
                ) {
                // Same two sizes as the planning block, read from the width this block has **before**
                // the rail (`rowSearchTiles` subtracts the rail, the paddings and the words floor).
                val (photoTile, actionTile) = rowSearchTiles(maxWidth - rail)
                // The heights the guiding block gets: the row of chips comes when the bar has it open,
                // and the list is what remains after the chips, the 8 dp of gap and the ~96 dp the SDK
                // keeps at the bottom (the ETA card and the progress bar) — capped at 200 dp, the cap the
                // note above documents. `maxHeight` is measured **after** `guidingPillTop`, so the pill
                // row is not paid twice.
                val chipsH = if (poisOpen) KoveSize.CHIP_ROW.dp else 0.dp
                val listH = (maxHeight - chipsH - 8.dp - 96.dp).coerceIn(120.dp, 200.dp)
                // The pill, the chips and the results are children of a **Column**, not of a Box: a
                // Box paints them one over the other (which is what dropped the groups of POIs on top
                // of the search box). The Column is the only child of the `BoxWithConstraints`, so it
                // gets the full width, and each element pays the rail inside its own padding.
                Column {
                    SearchPill(
                        query = query,
                        onQuery = { KoveState.searchQuery.value = it; KoveState.searchChipQuery.value = "" },
                        onVoice = onVoice,
                        onClear = {
                            KoveState.searchQuery.value = ""
                            KoveState.searchChipQuery.value = ""
                            KoveRuntime.searchResults.value = emptyList()
                        },
                        // The same door as in planning: the bar opens the chips row. Closing is the
                        // `✕` of the row, so the tap that focuses the keyboard never takes the row away.
                        onOpenChips = { openChips("la pill del móvil, guiando") },
                        night = night,
                        rail = pillRail,
                    )
                    if (poisOpen) {
                        Box(modifier = Modifier.padding(end = KoveSpace.MD.dp + rail).height(chipsH)) {
                            ChipsRow(night, chipQuery) { closePois() }
                        }
                    }
                    if (results.isNotEmpty() && (searching || poisOpen)) {
                        ResultsList(
                            results,
                            details,
                            night,
                            route.isNotEmpty(),
                            guiding = true,
                            listH,
                            photoTile,
                            actionTile,
                            rail,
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
            // The layers panel and the button column are **siblings** of the guiding search
            // block, not its children: `🗺`/`🛣`/`N◎+−` are drawn in **both** modes (planning
            // and guiding), and living inside the search gate meant the whole toolbar never composed
            // while planning — the map answered with no tiles at all.
        }

            // ------------------------------------------------ the top-right panel slot (🗺 / 🛣)
            // `🗺` (layers) and `🛣` (routes) are **one slot**: the panel of the panel that is open
            // is drawn in the same `Box` pinned `TopEnd`, so the two panels cannot be on screen at
            // the same time (the rule lives in [KoveState]). The chips row (the pill opens it) answers
            // to the same slot, and `🗺`/`🛣` opening closes it (see `searchTakesPanelSlot`).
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
            // `BoxWithConstraints`), and so is the pill row: with the 12 dp margin the pill row
            // ends at 88 dp under the safe top (12 + 76), and the panel starts **under** it at
            // 96 dp (88 + 8 of gap).
            if (layersOpen) {
                // `maxWidth`/`maxHeight` are read **outside** the `Box` content lambda: they
                // belong to the `BoxWithConstraintsScope` receiver, and the lambda brings
                // `BoxScope` in as the implicit receiver, so Kotlin refuses the implicit
                // access inside it (the compile error is exactly this).
                // The bars are budgeted at their real size on the bike phone (48 dp of status
                // bar + 48 dp of navigation bar), and the 8 dp of the gap: with the 48 dp the
                // panel bottom landed **on top** of the `N` tile.
                // The budget counts **the tiles the column has in this mode** (7 planning, 8
                // guiding), not a fixed seven: `🛣` added a tile, and a fixed seven left the panel
                // bottom on top of `■` while guiding.
                val btnBlock = KoveSize.TILE.dp * tiles + KoveSpace.SM.dp * (tiles - 1) + KoveSize.SHEET_CLEAR.dp + KoveSize.HUD_TOP.dp
                val panelW = (maxWidth - 24.dp).coerceAtLeast(180.dp)
                val panelH = (maxHeight - btnBlock - 96.dp - 8.dp).coerceAtLeast(96.dp)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(top = 96.dp, start = 12.dp, end = 12.dp)
                        // The `🛣`/`🗺` panel is the top band that matters for framing the route: its
                        // measured bottom (`heightIn` + the rows that fit) is what the camera padding
                        // has to clear, because the panel is **not** transparent to the route.
                        .topBandSlot(MapTopBand.SLOT_PANEL),
                ) {
                    // The panel is the sheet language, the same as the layers panel: one radius,
                    // one hairline, one fill. `layersOpen` is the only tenant of this slot: the
                    // routes block lives **inside** the route card (`🛣` opens it), so the slot is
                    // no longer shared by a routes panel (see the card below).
                    LayersPanel(
                        night,
                        mapType,
                        traffic,
                        voiceGuidance,
                        route.size > 1,
                        radarWatch,
                        onMapType,
                        onTraffic,
                        onVoiceGuidance,
                        onNight,
                        onOverview,
                        onRadarWatch,
                        mirrorCam,
                        onMirrorCam,
                        tftUi,
                        onTftUi,
                        maxW = panelW,
                        maxH = panelH,
                    )
                }
            }

            // ------------------------------------------------ the route card (bottom-left, the **only** route surface)
            // One surface for the routes, anchored bottom-left, painted in planning **and** guiding:
            // the stops, `Seguir`, `Vaciar`, `Calcular`, and — with `🛣` open — the rows of the 4
            // types. Radar is **not** in the card: the `📷` tile of the layers panel is the watch door, the
            // radar card at top-left is the radar the rider reads guiding, the `Radar` category of the
            // chips row is
            // the census list, and the strip marks and the map pins carry the cameras. The `🛣` routes
            // **panel** is gone (one card, one prefix
            // `card`: one `Calcular` key, one set of row keys, one painted card on the Kove), because
            // a card and a panel showing the same list were two rings, two `Calcular` and two painted
            // surfaces answering the same rider in two words.
            //
            // `routeCardOpen`: the card is the only route surface, and `Seguir` closes it when
            // guidance starts (the route lives on the map, not under a card). `🛣` toggles the routes
            // block visibility; the card rule is [RouteCardRules], so the tile does not change the
            // behavior of `Calcular`, `Seguir` or `Vaciar`.
            // `heightIn(max = cardH)`: the card does not scroll, so its height is bounded by the
            // screen share, and the framed route lands **below** it: the card publishes its own
            // **top** through `bottomBandSlot`, the band is the room under it, and the camera padding
            // pays that room (see [MapBottomBand], and the log `la carta de ruta ocupa Npx de abajo`).
            //
            // Drawn **before** the right button column, so `N ◎ + − 🗺 🛣 ■` paint over it, as the
            // panel does, and the card never hides a tile.
            if (RouteCardRules.visible(route.size, routeCardOpen, routesOpen)) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .fillMaxWidth(0.78f)
                        .heightIn(max = cardH)
                        .padding(start = KoveSpace.MD.dp, end = KoveSpace.SM.dp, bottom = KoveSpace.MD.dp)
                        .bottomBandSlot(MapBottomBand.SLOT_ROUTE_CARD),
                ) {
                    RouteCard(
                        route,
                        night,
                        // `🛣` is the door of the routes block **inside** the card: the rows of the
                        // 4 types. `Calcular` is in the card head, so the tile opens the list without
                        // moving the action row, and the chips row stays outside the card. The radar is
                        // **not** in the card: the `📷` tile of this layers panel is its door, the radar
                        // card at top-left is the list the rider reads guiding, and the `Radar` category
                        // of the chips row answers the census rows.
                        routesOpen,

                        onStartNav,
                        onClearRoute,
                        onRemove,
                        onMove,
                        onOverview,
                        routeVariants,
                        variantsBusy,
                        onCalcVariants,
                        legalPathsOnly,
                        osmPlan,
                        selectedRow,
                        onPickRow,
                    )
                }
            }

            // ------------------------------------------------ the right button column
            // Google Maps' map controls stacked on the **right**: north, zoom, layers, routes and
            // stop. **Drawn last**, so they paint over the layers panel and the
            // route card. The bottom padding clears the SDK's **footer** (the ETA card), which
            // the NavigationView lays out at the bottom: left uncovered, the SDK's card sits on
            // top of the last button of the column and eats its taps. The SDK's own recenter
            // button is **off** (`setRecenterButtonEnabled(false)` in [MapPreviewActivity]), so
            // `◎` in this column is the only recentre on the phone screen.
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
            // **Six** tiles while planning, **seven** while guiding: `■` (stop) joins the column while
            // guiding, so the budget counts the tiles the column has in each mode. `📍` is **out** of the
            // column: the chips row of POI types has **one** door, the search bar (the finger tap, `●` on
            // the ringed pill), and a tile that opened a row hanging from the pill was a **second** key
            // for one state — rule 2 says one surface, one key. The `✥` tile went **out** of
            // the column the same way: the map door with gloves is the mode cycle `● long` (in modo
            // mapa(paneo) ▲▼◀▶ walk the camera and `●` adds that centre as a stop —
            // `RemoteControlManager.Mode` and `MapCentre`).
            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(start = 12.dp, end = 12.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
                horizontalAlignment = Alignment.End,
            ) {
                MapBtn(RemoteUiKeys.TILE_NORTH, night, onClick = onNorth, tile = tile)
                // Google Maps' recenter: the camera goes back to the rider. The SDK recenter
                // button is **off** in [MapPreviewActivity], so this tile is the only door, and the
                // handlebar ENTER runs the same centring through `CameraMirror.phoneCenter`.
                // In planning the point is the raw GPS fix (see [MapPreviewCamera.recenter]): with
                // no guidance running, the SDK has no road-snapped feed and the tile used to return
                // without moving the camera (`centrar sin posición` in the field log).
                MapBtn(RemoteUiKeys.TILE_CENTER, night, onClick = onCenter, tile = tile)
                MapBtn(RemoteUiKeys.TILE_ZOOM_IN, night, onClick = onZoomIn, tile = tile)
                MapBtn(RemoteUiKeys.TILE_ZOOM_OUT, night, onClick = onZoomOut, tile = tile)
                MapBtn(
                    RemoteUiKeys.TILE_LAYERS,
                    night,
                    layersOpen,
                    { KoveState.toggleLayers("la map screen") },
                    tile = tile,
                )
                // No `📍` tile: the chips row has one door, the search bar. The tap on the bar (and `●`
                // on the ringed pill) opens it in planning **and** guiding, and `✕` in the row closes it.
                // `🛣` is the door of the routes block **inside the route card**: `Calcular` and the
                // rows of the 4 route types. It is drawn in **both** modes, because swapping a route
                // mid-ride is the point of the door, and the card is painted in both, so the block has
                // the same home in both (before this tile, a rider who had started the trip had no
                // door to the routes at all).
                MapBtn(
                    RemoteUiKeys.TILE_ROUTES,
                    night,
                    routesOpen,
                    { KoveState.toggleRoutes("la map screen") },
                    tile = tile,
                    desc = "Panel de rutas",
                )
                if (navRunning) {
                    // The stop lives here, not in the SDK footer: the rider reaches it in the
                    // same column as the zoom, and the SDK's footer stays free for its own
                    // ETA card. It is **red** (the route-stop `danger`), not the cyan action:
                    // a red square is the stop, and the phone/Kove tile must say the same thing.
                    MapBtn(RemoteUiKeys.TILE_STOP, night, false, onStop, kovePalNow(night).danger, tile = tile, desc = "Parar la guía")
                }
            }
    }
    }
}

/** The sizes a **result row** can use in the width it is drawn in: `(photo square, action tile)`.
 *  The row pays, before the words get anything: 12 dp of list padding on each side, 12 dp of card
 *  padding on each side, the photo square plus one 10 dp gap, and the three action tiles plus their
 *  two gaps of 6 dp. Whatever remains is the words, and the words have a **floor** of 150 dp (≈ 18
 *  characters at 15 sp) because they are the only thing in the row that cannot be paid by shrinking
 *  a glyph: with a fixed 52 dp photo and fixed 34 dp tiles on a 360 dp phone they only got ~113 dp,
 *  and a name or an address folded into a vertical strip of letters (what the photos showed). So the
 *  floor is what is fixed and the sizes are what is computed — the photo square is the first casualty
 *  (0 dp below 300 dp inside the paddings, where a thumb is not worth a quarter of the row; Google
 *  Maps drops it in its compact rows too), it comes back at 40 dp in a mid-size row and at 52 dp in
 *  a wide one, and the tiles get a third of the rest, clamped to 20..36 dp so the tap — and the ring
 *  of `resAddStop` / `resFlag` — stays aimable, and the title link carries `resCard`. A long
 *  name or address does not fold either: the lines that must not wrap take `maxLines = 1` +
 *  `Ellipsis`, and the title link opens the full card with the address. `inside` is the width
 *  the container carrying the rail reports (`maxWidth`).
 */
private fun rowSearchTiles(inside: Dp): Pair<Dp, Dp> {
    // The row paddings are paid twice (the row is measured inside the card, and the card
    // carries the row paddings), so the words get `inside` minus the paddings of both.
    val rowIn = inside - (KoveSpace.PAD.dp * 2) - (KoveSpace.PAD.dp * 2)
    val photo =
        when {
            rowIn >= 400.dp -> KoveSize.PHOTO_WIDE.dp
            rowIn >= 300.dp -> KoveSize.PHOTO_MID.dp
            else -> 0.dp
        }
    val gapPhoto = if (photo > 0.dp) KoveSpace.GAP.dp else 0.dp
    val tile = ((rowIn - photo - gapPhoto - KoveSpace.GAP.dp - KoveSpace.MD.dp - KoveSize.WORDS_FLOOR.dp) / 3)
        .coerceIn(KoveSize.ACTION_MIN.dp, KoveSize.ACTION_MAX.dp)
    return photo to tile
}

/**
 * Publishes the bottom edge of this container (px, root coordinates) as one slot of the top band
 * ([MapTopBand]), and clears the slot when the container leaves the composition. Each top container
 * is one slot, so the band is the **max** of what is really on screen: closing the layers panel gives
 * the whole screen back, and a results list that grows with the rows that arrive takes part of it.
 *
 * The routes block is **not** a top slot: `🛣` opens it inside the route card, which hangs at the
 * bottom, so the routes never push a top band over the map (see [bottomBandSlot]).
 *
 * Measured, never budgeted: the panel is laid out with `heightIn` (it measures less than its
 * budget when the rows are few), and the dp formulas in this file are budgets for the **layout**, not
 * the drawing the screen ended with. The camera padding reads the px the screen measured.
 */
@Composable
private fun Modifier.topBandSlot(slot: String): Modifier {
    DisposableEffect(slot) {
        onDispose { MapTopBand.clearSlot(slot) }
    }
    return this.onGloballyPositioned { coords ->
        MapTopBand.setSlot(slot, coords.boundsInRoot().bottom.toInt())
    }
}

/**
 * Publishes the **top** edge of this container (px, root coordinates) as one slot of the bottom band
 * ([MapBottomBand]), and clears the slot when the container leaves the composition. Today the slot is
 * the **route card**, anchored bottom-left in planning **and** guiding, and the `🛣` routes block that
 * opens inside it. The card hangs at the bottom, so the bottom edge measures the gap under it: the
 * room the camera padding has to pay is from the container's **top** down to the bottom of the
 * screen, and the band is the **min** of the slots (the topmost edge is the tallest room).
 *
 * Measured, never budgeted: the card is `heightIn(max = cardH)`, its POI section opens inside it, the
 * routes block opens inside it, and the rows come and go with the route. The camera padding reads the
 * px the screen measured, not the dp the layout budgeted.
 */
@Composable
private fun Modifier.bottomBandSlot(slot: String): Modifier {
    DisposableEffect(slot) {
        onDispose { MapBottomBand.clearSlot(slot) }
    }
    return this.onGloballyPositioned { coords ->
        MapBottomBand.setSlot(slot, coords.boundsInRoot().top.toInt())
    }
}
