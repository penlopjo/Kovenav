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
import androidx.compose.ui.text.style.TextDecoration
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.MapSource
import es.penlopjo.kovenav.core.MapSourceStore
import es.penlopjo.kovenav.core.PoiSearch
import es.penlopjo.kovenav.core.PoiWatcher
import es.penlopjo.kovenav.core.RadarAhead
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoutingFlags
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.ui.theme.KoveElev
import es.penlopjo.kovenav.ui.theme.KovePal
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.KoveType
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap

/**
 * **Las superficies de búsqueda del teléfono, solas.** Sale de `PhoneMapControls.kt` por la regla dura 9 de
 * AGENTS.md, y por la norma dura 2: la píldora, la fila de grupos y la lista de resultados son **una**
 * superficie con **una** puerta, y comparten el slot de la panel de capas. Los tipos de teja y las acciones
 * de fila viven en `PhoneMapControls.kt`.
 */
@Composable
internal fun SearchPill(
    query: String,
    onQuery: (String) -> Unit,
    onVoice: () -> Unit,
    onClear: () -> Unit,
    /**
     * The pill is the **one door** of the quick POI chips row. The `📍` tile is gone from the button
     * column, so the bar the rider is looking at is the door: `●` on the ring presses it, a finger tap
     * on the pill bar presses it, and tapping the **text field** presses it with the focus event (the
     * keyboard comes and the chips come, so the rider taps the bar and reads the types, then types to
     * filter them).
     *
     * The door **opens**: it is idempotent, and the close door is the `✕` at the end of the chips row.
     * A door that toggled closed the row when the tap focused the keyboard, which is the press the
     * rider makes to correct a dictated word.
     *
     * **The caller only composes this bar with an empty card** ([SearchRules], the rider's rule of
     * 2026-11-23): with a route loaded the pill, the chips row and the results are not in the phone
     * screen, the panel of the Kove puts the same three containers `GONE`, and the pill key goes out of
     * the ring. The rider's path back to the search is `Vaciar` the card.
     */
    onOpenChips: () -> Unit,
    night: Boolean,
    /** The width the **right column of map buttons** owns on this screen: every full-width element
     *  (the pill, the chips row, the results cards) has to stop before it, or the tile painted there
     *  takes the tap. It is paid **once** per element — the pill pays it inside its own 12 dp of
     *  padding, the chips row in the `Box` that wraps it, the results list in its `contentPadding`
     *  — never twice (the container and the element each paying it is what cut the cards in half).
     *  `0.dp` keeps the element full width, which is what the pill does in a portrait screen: the
     *  first tile of the column sits **below** the pill row there, so nothing competes with its
     *  `🎤` (measured: pill at y 124..176, first tile at y ~214).
     */
    rail: Dp = 0.dp,
) {
    val pal = kovePalNow()
    Box(
        modifier = Modifier
            .remoteUiTarget(RemoteUiKeys.PILL, "Buscar lugar", onOpenChips)
            .padding(start = KoveSpace.MD.dp, end = KoveSpace.MD.dp + rail)
            .fillMaxWidth()
            .height(KoveSize.PILL_H.dp)
            // The pill is the card language of the app: the same surface as every card, with its own
            // lift (the pill floats over the map, so it needs more shadow than a row).
            .koveSurface(radius = KoveShape.PILL, elev = KoveElev.PILL)
            .remoteUiRing(RemoteUiKeys.PILL, KoveShape.PILL.dp)
            // `●` on the ring and **the finger on the bar** are the same press: the pill is the door
            // of the chips row, and a tap on the bar's own frame (the `🔍`, the margins, the gap
            // between the field and the `🎤`) presses the door. The field takes its own taps, so the
            // field's door is the focus event below.
            .clickable(onClick = onOpenChips),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = KoveSpace.MD.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
        ) {
            Text("🔍", style = KoveType.body)
            // El campo de la pill es la **puerta de teclado** del móvil: `●` lo enfoca y el
            // teclado aparece, la misma familia que `pill-voice` (la pill se pinta en la TFT, y
            // el teclado de la pantalla de la moto no existe, así que la puerta la abre sólo el
            // teléfono y el panel la dibuja sin anillo). Sin foco, `●` en la pill abre los chips
            // y la palabra dictada no se puede corregir.
            val pillFocus = remember { FocusRequester() }
            BasicTextField(
                value = query,
                onValueChange = onQuery,
                singleLine = true,
                // The ink follows the **map's** night flag, because the pill is the night-driven
                // surface, not the system theme.
                textStyle = KoveType.body.copy(color = pal.ink),
                cursorBrush = SolidColor(pal.accent),
                modifier = Modifier
                    .weight(1f)
                    .remoteUiTarget(RemoteUiKeys.PILL_FIELD, "Campo de la pill", { pillFocus.requestFocus() })
                    .focusRequester(pillFocus)
                    .remoteUiRing(RemoteUiKeys.PILL_FIELD, KoveShape.CHIP.dp)
                    // Tapping the **text bar** is the door of the chips row: the tap lands on the
                    // field (which consumes it, so the frame `clickable` above never sees it), and
                    // the focus event opens the row. Typing then filters the chips, which is what
                    // the rider asked for: tap the bar, read the types, write to narrow them.
                    .onFocusEvent { state -> if (state.isFocused) onOpenChips() },
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text("Buscar lugar…", style = KoveType.meta, color = pal.soft)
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
                    style = KoveType.cardTitle,
                    color = pal.accent,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.PILL_CLEAR, "Borrar búsqueda", onClear)
                        .remoteUiRing(RemoteUiKeys.PILL_CLEAR, KoveShape.CHIP.dp)
                        .clickable(onClick = onClear)
                        .padding(horizontal = KoveSpace.XS.dp),
                )
            }
            Text(
                "🎤",
                style = KoveType.body,
                color = pal.accent,
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.PILL_VOICE, "Voz para buscar", onVoice)
                    .remoteUiRing(RemoteUiKeys.PILL_VOICE, KoveShape.CHIP.dp)
                    .clickable(onClick = onVoice),
            )
        }
    }
}

/**
 * The row of quick POI chips, the same in the two modes: the planning column and the
 * guiding search block draw it from the same shared Flows, so a chip pressed on the phone
 * (or on the TFT mirror) writes the query once. The row opens when the rider taps the search
 * bar (the pill), and `●` on the pill presses the same door with gloves. A group chip is a
 * **switch**: tapping the active one deactivates it and hides its list, tapping an off chip sets
 * the query and the list comes with the search. `✕` at the end is the door that closes the POI UI
 * as a whole (the same door as `● doble` of the escape ladder).
 */
@Composable
internal fun ChipsRow(night: Boolean, chipQuery: String, onClose: () -> Unit) {
    // The row is a **lazy** row: the quick chips are 11 controls and the phone composes ~5, so
    // `Farmacia`, `Parking` and the `✕` que cierra la UI de paradas no entran en el anillo
    // mientras la fila no se desplazara (see `RemoteUiLazyRow`, the scroll door of
    // `RemoteUiFocus`, and `TODO-mando-ui.md` P1).
    val chipsState = rememberLazyListState()
    RemoteUiLazyRow(
        RemoteUiKeys.SECTION_CHIPS,
        "chips de paradas",
        chipsState,
        // The rows of the section, in the order the LazyRow draws them, with the `✕` at the
        // end: the row that arrives under the ring is the chip the rider wants to read.
        rowsOf = { RemoteUiKeys.rowsOfChips(PlacesSearch.QUICK_CHIPS.map { it.first }) },
        contentPadding = PaddingValues(horizontal = KoveSpace.MD.dp),
        horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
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
    // No `RemoteUiScrollHint` here: on the **map screen** ▲▼◀▶ are the map's own controls
    // (zoom in modo mapa(zoom), camera pan in modo mapa(paneo)), so the line "▲▼◀▶ traen las
    // filas de chips" taught a gesture that does not exist in this screen: the press moved the
    // map and the row stayed put. The rows outside the viewport enter the ring in **modo UI**
    // (there ▲▼ walk the rows, `RemoteUiFocus` scroll door); the escape door `● doble` closes
    // the UI instead (`KoveState.escapePanels`). The hint keeps living on the menu and on the
    // route card, where ▲▼ really do move the rows.
}

/**
 * The autocomplete results as cards: the `CardLight` surface of the table (white over the
 * map), with the hairline and the flat edge CartoDroid uses. The list is drawn in the planning
 * column (260 dp), **only with an empty card** ([SearchRules], the rider's rule of 2026-11-23):
 * with a route loaded the search surface is not composed in the phone and the panel of the Kove
 * puts the same containers `GONE`.
 *
 * The **row actions of a live route (`＋` / `🏁`) are out of the row with the gate**: a row that
 * inserts a stop in the ride, or makes the place the destination, is a row of a surface that does
 * not exist while the card has stops, and a key of a surface that is not drawn is the dead key the
 * ring must refuse (`PanelRing.visibleInOverlay`). The rider's path is `Vaciar` the card, then press
 * the row (with an empty card, `●` on the row adds the stop, as today).
 *
 * The place card is fetched on an explicit press (the title link),
 * because `FetchPlace` is billable and must never run on the whole autocomplete list.
 */
@Composable
internal fun ResultsList(
    results: List<Prediction>,
    details: Map<String, PlaceCard>,
    night: Boolean,
    listH: Dp,
    /** Sizes the **caller** measured, so the row can adapt to the width it is drawn in: the
     *  place photo square. It cannot be fixed, see the note at `photoTile`
     *  in `PhoneMapScreen`: with a 52 dp photo in portrait the words only got
     *  ~113 dp and a name or an address folded into a vertical strip of letters.
     */
    photoTile: Dp = KoveSize.PHOTO_WIDE.dp,
    /** See the note at `SearchPill`: the width the **right column of map buttons** owns, paid once
     *  here through `contentPadding`. `0.dp` (the phone panel, the TFT) keeps the cards full width.
     */
    rail: Dp = 0.dp,
    onPick: (Prediction) -> Unit,
    /** The title link of a row: the place card is fetched on the explicit press. The **caller** owns
     *  the `details` map (the phone screen keeps it as state), so the callback lands the
     *  card there; a `val` parameter of this composable cannot be reassigned.
     */
    onShowDetail: (Prediction) -> Unit,
) {
    val resultsState = rememberLazyListState()
    RemoteUiLazyColumn(
        RemoteUiKeys.SECTION_RESULTS,
        "resultados",
        resultsState,
        rowsOf = { RemoteUiKeys.rowsOfResults(results, starRung = true) },
        modifier = Modifier
            .fillMaxWidth()
            .height(listH),
        contentPadding = PaddingValues(start = KoveSpace.MD.dp, end = KoveSpace.MD.dp + rail, top = KoveSpace.SM.dp, bottom = KoveSpace.SM.dp),
        verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
    ) {
        items(results) { p ->
            ResultRow(
                p,
                night,
                details[p.placeId],
                photoTile,
                onPick,
                // The place card is fetched on an explicit press: FetchPlace is billable, so
                // it never runs on the whole autocomplete list.
                { onShowDetail(p) },
            )
        }
    }
    // No `RemoteUiScrollHint` here either: see the note at `ChipsRow` above — in this screen
    // ▲▼◀▶ belong to the map, so a hint telling the rider to walk the rows with them was an
    // instruction that answered with a zoom. The 5 results visible are the ones the finger and
    // the ring (modo UI) can reach; the rest of the list enters the viewport with the scroll
    // door of `RemoteUiFocus` in modo UI.
}


@Composable
internal fun ResultRow(
    p: Prediction,
    night: Boolean,
    card: PlaceCard?,
    /** Sizes the **caller** measured (see `ResultsList`): the photo square of the row. */
    photoTile: Dp = KoveSize.PHOTO_WIDE.dp,
    onPick: (Prediction) -> Unit,
    onShowDetail: () -> Unit,
) {
    val distance = p.distanceLabel()
    val category = p.categoryLabel()
    // The row is a control of the ring: `▲▼` walk the autocomplete list (only the rows
    // that are composed, inside the scroll viewport, are in the list), and `●` runs the
    // press the row would get with a thumb: add the stop in planning, insert it at the km
    // of the route while guiding (the caller picks). The id is the place id, so the row
    // keeps its ring when the list is re-ordered by a new search.
    val pal = kovePalNow()
    val rowId = RemoteUiKeys.resRow(p.placeId)
    Row(
        modifier = Modifier
            .remoteUiTarget(rowId, p.primary, { onPick(p) })
            // **Fixed width**: every card of the list fills the list column up to the rail, so
            // the stack reads as equal cards and the photo square and the title land in the
            // same column at the left of every row. Without the fill each card measured its
            // own words, the stack went ragged and the taps were not in a place the thumb
            // could learn. The row has no action tiles: the route actions of a live route went
            // out with the search surface ([SearchRules]), so the row is the door that adds the
            // place to an empty card.
            .fillMaxWidth()
            .koveCard()
            .remoteUiRing(rowId, KoveShape.CARD.dp)
            .clickable { onPick(p) }
            .padding(horizontal = KoveSpace.MD.dp, vertical = KoveSpace.ROW_V.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
    ) {
        // The place's own photo (FetchPhoto), in the photo square at the left of each
        // result row.
        // The photo square only when there is room for it: on a narrow phone it eats a sixth
        // of the card and the words are what matters, so `photoTile` arrives 0 dp there and the
        // row starts with the words (see the width rule at the search container in
        // `PhoneMapScreen`). The placeholder glyph follows the square, so a 40 dp box does not
        // get a 20 sp 📍 touching its edges.
        if (photoTile > 0.dp) {
            Box(
                modifier = Modifier
                    .size(photoTile)
                    .background(pal.accentSoft, RoundedCornerShape(KoveShape.PHOTO.dp)),
                contentAlignment = Alignment.Center,
            ) {
                val photo = card?.photo
                if (photo != null) {
                    Image(
                        bitmap = photo.asImageBitmap(),
                        contentDescription = "Foto de ${p.primary}",
                        modifier = Modifier
                            .size(photoTile)
                            .clip(RoundedCornerShape(KoveShape.PHOTO.dp)),
                    )
                } else {
                    Text("📍", fontSize = (photoTile.value * KoveSize.GLYPH).sp, color = pal.ink)
                }
            }
        }
        // The text column carries `weight(1f)`: the card has a **fixed width** (the fill above),
        // so the column takes everything up to the action tiles and the words sit at the left
        // with the tile column aligned at the right of every row. What used to waste the width
        // is the **wrapping**: a long `secondary` (address stretch) or `category` folded into
        // three or four lines inside the column and pushed the row tall. The lines that must
        // not wrap say so (`maxLines = 1` + `Ellipsis`), which keeps one piece of information
        // per line and the row two lines tall (name + distance, secondary + category) instead
        // of growing on a long address; a name cut by the ellipsis is still readable, and the
        // **title link** opens the full card with the address.
        Column(modifier = Modifier.weight(1f)) {
            // `weight(1f, fill = false)` on the long texts: the card has a fixed width, and
            // a text **without weight** measures at its own words, so a long name/address ate
            // the whole row and the **fixed neighbours (distance, category) fell to 0 dp and
            // vanished** (the dump of a long "restaurante" list showed rows without `5,7 km`
            // and without the category chip). `fill = false` gives the text the **lesser** of
            // its content and the free space: the words get what they need up to the row, and
            // the distance/category chips always keep their slice.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp)) {
                // The title is a **link** (CartoDroid cyan, underline): it is the door that
                // expands the place card in the row. A link on a ~200 dp text gives the
                // gloved thumb a zone bigger than any 34 dp tile, and the `★` tile went
                // out of the row: the row press (`onPick`) is the add, the title press
                // is the card. The title carries the **same** ring id the tile had
                // (`resCard`), so the ring walk and `●` press the card exactly where the
                // `★` used to be; `▲▼` arrive on the title, `●` opens it.
                Text(
                    p.primary,
                    style = KoveType.cardTitle,
                    color = pal.accent,
                    textDecoration = TextDecoration.Underline,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .remoteUiTarget(RemoteUiKeys.resCard(p.placeId), p.primary, onShowDetail)
                        .remoteUiRing(RemoteUiKeys.resCard(p.placeId), KoveShape.PHOTO.dp)
                        .clickable(onClick = onShowDetail),
                )
                if (distance.isNotEmpty()) {
                    Text(distance, style = KoveType.metaBold, color = pal.accent, maxLines = 1)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    p.secondary,
                    style = KoveType.meta,
                    color = pal.soft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (category.isNotEmpty()) {
                    Text(category, style = KoveType.meta, color = pal.accent, maxLines = 1)
                }
            }
            if (card != null) {
                Text(
                    "${card.rating} · ${card.address} · ${card.status}",
                    style = KoveType.caption,
                    color = pal.accent,
                    maxLines = 2,
                )
                // The Places Terms oblige showing the photo attribution, so the credit
                // line travels with the photo (the HTML links are stripped, no clicks).
                if (card.photo != null) {
                    Text(
                        "Foto: ${card.photoCredit}",
                        style = KoveType.credit,
                        color = pal.soft,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}



/**
 * Todo Fase D, D3 — el autocompletado con debounce (350 ms): el texto escrito va a Places; un chip
 * en el mapa OSM busca en el `.map` offline (la fuente sigue la cartografía que el rider eligió;
 * el texto libre se queda en Places aun con OSM: la píldora es texto libre y el texto libre necesita
 * un geocoder que el mapa offline no lleva). Una puerta, y la ramificación vive en el efecto
 * compartido (norma dura 3): [OfflinePoiList] para la offline, [ResultsList] para Places.
 */
@Composable
internal fun DebouncedSearch(
    query: String,
    chipQuery: String,
    onSearch: (String, Boolean, (List<Prediction>) -> Unit) -> Unit,
) {
    LaunchedEffect(query, chipQuery) {
        val text = if (chipQuery.isNotEmpty()) chipQuery else query
        if (text.isBlank()) {
            KoveRuntime.searchResults.value = emptyList()
            return@LaunchedEffect
        }
        delay(350)
        if (chipQuery.isNotEmpty() && MapSourceStore.source.value == MapSource.Osm) {
            PoiWatcher.search(chipQuery)
        } else {
            onSearch(text, chipQuery.isNotEmpty()) { preds -> KoveRuntime.searchResults.value = preds }
        }
    }
}

/**
 * Todo Fase D, D3 — la lista de POI offline que pinta la carta OSM donde irían los resultados de
 * Places: la misma superficie, la misma columna, la misma altura (`listH`). Elegir una fila (el
 * `+` del final) la añade como última parada por [RouteOps.addPoiStop] (norma dura 6; pedido del
 * rider el 2026-12-28). Sólo de toque: la TFT nunca pinta esta búsqueda, así que no nace clave de
 * anillo (norma dura 2) y la puerta escribe su línea de log (norma dura 5). No es sección del
 * anillo: caminarla con `▲▼` es trabajo futuro, y una superficie que no se pinta no registra clave.
 */
@Composable
internal fun OfflinePoiList(
    state: PoiWatcher.State,
    night: Boolean,
    listH: Dp,
    rail: Dp = 0.dp,
) {
    val pal = kovePalNow()
    val context = LocalContext.current
    val catWord = state.cat?.label?.lowercase() ?: "POI"
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(listH)
            .padding(end = rail),
        contentAlignment = Alignment.TopStart,
    ) {
        when {
            state.busy -> PoiStatus(pal, "⏳ buscando $catWord en el mapa offline…")
            state.error != null -> PoiStatus(pal, "⚠ ${state.error}", warn = true)
            state.results.isEmpty() -> PoiStatus(pal, "sin $catWord en ${PoiSearch.RADIUS_M / 1000} km a la redonda")
            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = KoveSpace.MD.dp,
                    end = KoveSpace.MD.dp + rail,
                    top = KoveSpace.SM.dp,
                    bottom = KoveSpace.SM.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
            ) {
                items(state.results) { f ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .koveCard()
                            .clickable { RouteOps.addPoiStop(context, f) }
                            .padding(horizontal = KoveSpace.MD.dp, vertical = KoveSpace.ROW_V.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
                    ) {
                        Text(
                            "${f.cat.glyph} ${f.name}",
                            style = KoveType.cardTitle,
                            color = pal.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            RoadPois.distLabel(f.meters.toInt()),
                            style = KoveType.meta,
                            color = pal.soft,
                            maxLines = 1,
                        )
                        // El `+` es la puerta visible: la fila entera toca y añade el POI como parada final (RouteOps.addPoiStop).
                        Text(
                            "+",
                            style = KoveType.cardTitle,
                            fontWeight = FontWeight.Bold,
                            color = pal.accent,
                        )
                    }
                }
            }
        }
    }
}

/** La línea de estado de la lista offline: buscando, sin zona, sin resultados; el error lleva la tinta de warn (receta D: degrada con palabras, no con un fallo). */
@Composable
private fun PoiStatus(pal: KovePal, text: String, warn: Boolean = false) {
    Text(
        text,
        style = KoveType.body,
        color = if (warn) pal.warn else pal.soft,
        modifier = Modifier.padding(horizontal = KoveSpace.MD.dp, vertical = KoveSpace.ROW_V.dp),
    )
}
