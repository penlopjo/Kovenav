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
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoutingFlags
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.ui.theme.KoveElev
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.KoveType
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap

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
 * column (260 dp, as today) **and** in the guiding search block (200 dp, so the SDK's own
 * cards and footer stay free at the bottom of the screen), and the rows carry the two
 * route actions when a route is active:
 *
 * - `＋` drops the place **in the route**, at the km it projects to on the corridor (the
 *   same `＋` the POI rows of the route card use), not at the end;
 * - `🏁` is `Llegar aquí`: the place is the destination of the ride, painted in CartoDroid's
 *   yellow (the `FLASH_COLOR` CRTDRD flashes a selected feature with).
 *
 * Both re-compute the guided route (`startGuidance`), so the SDK line, the voice and the
 * Kove HUD follow the new stops. The place card is fetched on an explicit press (the
 * title link),
 * because `FetchPlace` is billable and must never run on the whole autocomplete list.
 */
@Composable
internal fun ResultsList(
    results: List<Prediction>,
    details: Map<String, PlaceCard>,
    night: Boolean,
    routeActive: Boolean,
    guiding: Boolean,
    listH: Dp,
    /** Sizes the **caller** measured, so the row can adapt to the width it is drawn in: the
     *  place photo square and the action tiles. They cannot be fixed, see the note at `photoTile`
     *  in `PhoneMapScreen`: with a 52 dp photo and 34 dp tiles in portrait the words only got
     *  ~113 dp and a name or an address folded into a vertical strip of letters.
     */
    photoTile: Dp = KoveSize.PHOTO_WIDE.dp,
    actionTile: Dp = KoveSize.ACTION.dp,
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
    onAddStop: (Prediction) -> Unit,
    onSetDestination: (Prediction) -> Unit,
) {
    val resultsState = rememberLazyListState()
    RemoteUiLazyColumn(
        RemoteUiKeys.SECTION_RESULTS,
        "resultados",
        resultsState,
        rowsOf = { RemoteUiKeys.rowsOfResults(results, routeActive, starRung = true) },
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
                routeActive,
                photoTile,
                actionTile,
                onPick,
                // The place card is fetched on an explicit press: FetchPlace is billable, so
                // it never runs on the whole autocomplete list.
                { onShowDetail(p) },
                onAddStop,
                onSetDestination,
            )
        }
    }
    // No `RemoteUiScrollHint` here either: see the note at `ChipsRow` above — in this screen
    // ▲▼◀▶ belong to the map, so a hint telling the rider to walk the rows with them was an
    // instruction that answered with a zoom. The 5 results visible are the ones the finger and
    // the ring (modo UI) can reach; the rest of the list enters the viewport with the scroll
    // door of `RemoteUiFocus` in modo UI.
    // The `＋ lo pone en el km de la ruta · 🏁 lo pone como destino · la guía se recalcula` line
    // is **not printed**: the row itself draws `＋` in cyan and `🏁` in yellow, and the line ate
    // a line of the results block every time a route was active, which is the common case.
    // The meanings live in this note (and in the docs of `ResultsList`): `＋` inserts the place
    // at the km it projects on the corridor, `🏁` is `Llegar aquí` (the destination
    // of the ride), and both re-compute the guided route.
    if (guiding && !routeActive) {
        Text(
            "sin ruta activa: la fila añade el stop al final",
            style = KoveType.caption,
            color = kovePalNow().soft,
            modifier = Modifier.padding(horizontal = KoveSpace.MD.dp),
        )
    }
}

@Composable
internal fun MapChip(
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
    val pal = kovePalNow()
    // The chip is the stadium (a radius bigger than half its height), and the tick is the
    // **pair** fill+outline in CartoDroid's cyan: an un-ticked group has to be read before it is
    // pressed, so its letter is the darkest ink the palette has (the `#222222` of `DARK_GRAY` on
    // the day chip, `WHITE` on the night chip), and the ticked chip is the cyan wash of
    // `DARKCYAN_SELECTED` a selected row gets.
    val shape = RoundedCornerShape(KoveShape.CHIP.dp)
    Text(
        label,
        style = KoveType.body,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        color = if (selected) pal.accent else pal.chipInk,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .remoteUiTarget(id, label, onClick)
            .background(if (selected) pal.accentSoft else pal.fill, shape)
            .border(KoveStroke.HAIR.dp, if (selected) pal.accent else pal.outline, shape)
            .remoteUiRing(id, KoveShape.CHIP.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = KoveSpace.MD.dp, vertical = KoveSpace.SM.dp),
    )
}

/** The square map button: white tile (dark pill at night), thin border, glyph
 *  centred. **`selected` fills the tile** in CartoDroid's cyan (the layers and routes switches),
 *  because the state cannot travel in the glyph: these glyphs are **emoji** (`🚗` `🔊`
 *  `🌙` `📷` `🗺` `🛣`), and Android paints an emoji from its **color** font, so `color =`
 *  and `fontWeight =` reach neither of them. Painting the state in the letter made the
 *  four tiles of the layers panel draw the same square with the switch on and with it
 *  off, and the rider had no way to know whether Tráfico, Voz, Noche or the radar watch
 *  were pulsated. The state therefore lives in the **tile**: ON is the filled cyan square,
 *  OFF is the empty square with its thin border — the same filled/empty pair `MapChip`
 *  paints with a word, where the letter *can* take the color. `accent` is the yellow of the
 *  stop (CartoDroid's attention colour). `desc` is the word the glyph stands for, read by TalkBack (`contentDescription`
 *  **plus its state**): an emoji says nothing about ON/OFF on its own, so an unlabelled
 *  accessibility tree would leave a screen reader with the same dead end the eye has. */
@Composable
internal fun MapBtn(
    glyph: String,
    night: Boolean,
    selected: Boolean = false,
    onClick: () -> Unit,
    accent: Color = Color.Unspecified,
    tile: Dp = KoveSize.TILE.dp,
    desc: String? = null,
) {
    val pal = kovePalNow()
    // The tile is the square language of the app: the hairline and the lift of a card, the radius
    // of [KoveShape.TILE], and the state in the **fill**, not in the glyph.
    val fill = if (selected) pal.accent else pal.fill
    Box(
        modifier = Modifier
            .remoteUiTarget(glyph, desc ?: glyph, onClick)
            .size(tile)
            .koveSurface(
                radius = KoveShape.TILE,
                elev = KoveElev.TILE,
                stroke = if (selected) KoveStroke.NONE else KoveStroke.HAIR,
                fill = fill,
            )
            // The border belongs to the **empty** tile: a border over a filled square
            // would cut the fill apart, and the filled square is the sign itself.
            .remoteUiRing(glyph, KoveShape.TILE.dp)
            .clickable(onClick = onClick)
            .then(
                if (desc != null) Modifier.semantics {
                    // The state only goes to the reader for the **switches**: an accent
                    // tile (`■` the stop) is an action, not a switch, so it has no off.
                    contentDescription =
                        if (accent != Color.Unspecified) desc
                        else "$desc ${if (selected) "on" else "off"}"
                } else Modifier,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            glyph,
            fontSize = (tile.value * KoveSize.GLYPH).sp,
            fontWeight = FontWeight.Bold,
            // The letter is picked by the **map's** night flag, not by
            // `MaterialTheme.onSurface`: the tile background is the night-driven palette
            // (driven by `night`), while the system theme follows the **system** night mode.
            // Measured on the phone (system night mode on, app day map): the tile was white and
            // the glyph came out near-white, so the six buttons read as disabled.
            color = when {
                accent != Color.Unspecified -> accent
                // ON: the tile is CartoDroid cyan, so a letter that is **not** an emoji (the
                // `N`, the `◎`, the `＋−`, the `■` family) goes white on it or it would
                // vanish into the fill. The emoji ignore this and keep their own colors,
                // which is exactly why the fill, not the glyph, is the state sign.
                selected -> pal.onAccent
                else -> pal.ink
            },
        )
    }
}

@Composable
internal fun ResultRow(
    p: Prediction,
    night: Boolean,
    card: PlaceCard?,
    /** A route is active: the row gets `＋` (stop in the km of the route) and `🏁` (the
     *  destination of the ride). With no route, pressing the row adds the stop, as today.
     */
    routeActive: Boolean,
    photoTile: Dp = KoveSize.PHOTO_WIDE.dp,
    actionTile: Dp = KoveSize.ACTION.dp,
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
    val pal = kovePalNow()
    val rowId = RemoteUiKeys.resRow(p.placeId)
    Row(
        modifier = Modifier
            .remoteUiTarget(rowId, p.primary, { onPick(p) })
            // **Fixed width**: every card of the list fills the list column up to the rail, so
            // the stack reads as equal cards and the action tiles (`＋ 🏁`) land in the
            // same column at the right of every row. Without the fill each card measured its
            // own words, the stack went ragged and the taps were not in a place the thumb
            // could learn.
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
        // The actions live in **one cluster row of tiles** at the right of the card: the card
        // has a fixed width, and a bare glyph over a fixed width reads as a sign adrift in the
        // white (that is what the old three outer-row items were: ~101 dp of icons spread by
        // the row's 10 dp gaps, with no shape around them). Each action gets its own 34 dp
        // tile — a real tap square a gloved fingertip can find, and it does **not** grow the
        // row, because the photo square is already 52 dp tall. Two tiles of 34 dp + 1 gap of
        // 6 dp = 74 dp of the ~410 dp the card has inside the rail, and the tile keeps the
        // action id (`resAddStop` / `resFlag`), which is what the ring walk and `●` use. The
        // place card is **not** a tile here: it is the title link above (same `resCard` id),
        // so the row carries `＋ 🏁` when the route is live and the title when not.
        // The Row takes **no weight**: the text column above is the one that absorbs
        // the free width, so the tiles stay their natural 34 dp and sit against the right edge
        // in the same column on every row. Do **not** reuse `MapBtn` here: `MapBtn` uses the
        // glyph as the id, and two rows of the same list would register `＋` twice, so the ring
        // could not tell the rows apart.
        Row(
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (routeActive) {
                // `＋` = the stop **in the route**, at the km it projects to; `🏁` = the
                // destination. Both re-compute the guided route, so the SDK line, the voice and
                // the Kove HUD follow the change. `＋` is the **stop square in red** (`pal.danger`
                // with `pal.onDanger` white): the rider drops a stop with gloves at speed, and the
                // square has to read as a stop, not as the cyan of an action. `🏁` keeps CartoDroid
                // yellow on the card square: the destination is the attention of the ride
                // (`FLASH_COLOR`), and the two presses are not read as one.
                RowActionChip(RemoteUiKeys.resAddStop(p.placeId), "＋", p.primary, night, pal.onDanger, actionTile, { onAddStop(p) }, fill = pal.danger)
                RowActionChip(RemoteUiKeys.resFlag(p.placeId), "🏁", p.primary, night, pal.warn, actionTile, { onSetDestination(p) })
            }
        }
    }
}

/** Result-row action as a **tile** the caller measured (`actionTile`, ~28 dp in portrait, 36 dp
 *  in landscape): the card has a fixed width, so an action needs a shape of its own to stop
 *  reading as a floating sign and to give the thumb a real tap square (gloves press the row
 *  itself, and `●` on the ring runs the same action). It is `MapBtn` without the size/selection
 *  parameters and **with the id passed in**: the glyph cannot be the id here, because `＋` is
 *  drawn in every result row and the ring keys must tell the rows apart (`resAddStop` /
 *  `resFlag`; the `resCard` of the walk lives on the title link, not on a tile). The empty
 *  tile look matches the map buttons: light fill, thin border. The radius and the glyph follow
 *  the size, so a 20 dp tile still reads as a square with a sign inside it.
 *
 *  `fill` paints a **filled** square (the `＋` of a route stop is `pal.danger`, the red of a stop, with
 *  `pal.onDanger` white on it), and the hairline goes with a fill: a red square with a hairline is a
 *  sign, not a square. A tile that has no fill stays the card square the map buttons use, so the
 *  `🏁` destination keeps the yellow glyph on the card it has.
 */
@Composable
internal fun RowActionChip(
    id: String,
    glyph: String,
    label: String,
    night: Boolean,
    color: Color,
    size: Dp,
    onClick: () -> Unit,
    fill: Color = Color.Unspecified,
) {
    val pal = kovePalNow()
    val painted = fill != Color.Unspecified
    Box(
        modifier = Modifier
            .remoteUiTarget(id, "$glyph $label", onClick)
            .size(size)
            .koveSurface(
                radius = KoveShape.ACTION,
                elev = KoveElev.TILE,
                stroke = if (painted) KoveStroke.NONE else KoveStroke.HAIR,
                fill = fill,
            )
            .remoteUiRing(id, KoveShape.ACTION.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, fontSize = (size.value * 0.46f).sp, fontWeight = FontWeight.Bold, color = color)
    }
}
