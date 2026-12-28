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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.escapePanels
import es.penlopjo.kovenav.core.searchTakesPanelSlot
import es.penlopjo.kovenav.core.toggleLayers
import es.penlopjo.kovenav.core.togglePois
import es.penlopjo.kovenav.core.toggleRoutes
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.PoiWatcher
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
import es.penlopjo.kovenav.core.RoutingFlags
import es.penlopjo.kovenav.core.RoadPois
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.ui.kovePalNow
import androidx.compose.runtime.MutableState

/**
 * **La búsqueda de planificación, sola.** Sale de `PhoneMapScreen.kt` por la regla dura 9 de AGENTS.md, y por
 * la norma dura 3: el **gate** es `SearchRules` (la regla del rider del 2026-11-23: *con la ruta cargada la
 * búsqueda no debe aparecer*), y la norma dura 4: el contenedor publica su **bottom** medido por
 * `MapTopBand.SLOT_SEARCH_PLANNING`, y ocultarlo **limpia** la banda.
 *
 * **La medida que se conserva:** el raíl de la columna de tejas se paga **una vez por elemento**, dentro del
 * padding de cada elemento, nunca en el contenedor.
 */
@Composable
internal fun PlanningSearch(
    navRunning: Boolean,
    routeEmpty: Boolean,
    results: List<Prediction>,
    details: MutableState<Map<String, PlaceCard>>,
    searching: Boolean,
    poisOpen: Boolean,
    chipQuery: String,
    query: String,
    night: Boolean,
    rail: Dp,
    pillRail: Dp,
    cardH: Dp,
    onVoice: () -> Unit,
    onPick: (Prediction) -> Unit,
    onDetail: (Prediction, (PlaceCard) -> Unit) -> Unit,
    onOpenChips: () -> Unit,
    onCloseChips: () -> Unit,
    modifier: Modifier = Modifier,
) {
// ------------------------------------------------ planning UI (hidden guiding)
// Insets first, then the 12 dp margins: the pill hangs below the status bar
// (the notifications shade) and the results list never eats the system buttons.
//
// The **search gate** ([SearchRules], the rider's rule of 2026-11-23): the pill, the chips row and
// the results are drawn **only when the card is empty**. With a route loaded the map is the ride,
// and a column of POI types over it covers the road the rider reads; `Vaciar` empties the card and
// gives the search back. The rule lives in the shared state (rule 3), so the painted Kove panel
// puts the same three containers `GONE` at the same press, and the ring refuses the pill key with
// nothing behind it. `TogglePois` refuses the press with a loaded card and says so in the log.
//
// The container publishes its bottom through [MapTopBand] (`SLOT_SEARCH_PLANNING`), so hiding it
// **clears** the slot: the camera padding gets the whole screen back and the route frames in the
// area the rider sees, not under a list that is not drawn.
if (!navRunning && routeEmpty) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        // The right column of map buttons owns the right edge of this band, so every full-width
        // element of the search (the pill, the chips row, the result cards) has to **stop before it**:
        // without that inset the right end of the pill (its `🎤`), the last quick chips and the right end
        // of every card lived under a tile, and the tap went to the tile painted there. The card has no
        // route action tiles now (`＋`/`🏁` went out with the search surface, [SearchRules]), so the rail
        // protects the photo square and the title link.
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
            // The photo square the result rows get, read from the width this container has
            // **before** the rail: `rowSearchPhoto` subtracts the rail and the paddings.
            val photoTile = rowSearchPhoto(maxWidth - rail)
            // The heights the column gets: the row of chips only when the bar has it open, and
            // the list is
            // what the column has **left** once the 12 dp of margin under the status bar, the pill
            // row (76 dp: 52 dp of pill + 12 dp of padding each side), the chips and the **35% the
            // route card had always been given** are paid. Clamped to 120..260 dp.
            val chipsH = if (poisOpen) 44.dp else 0.dp
            val listH =
                (maxHeight - 12.dp - 76.dp - chipsH -
                    if (!routeEmpty) cardH else 64.dp).coerceIn(120.dp, 260.dp)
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
                    onOpenChips = { onOpenChips() },
                    night = night,
                    rail = pillRail,
                )
                if (poisOpen) {
                    Box(modifier = Modifier.padding(end = KoveSpace.EDGE.dp + rail).height(chipsH)) {
                        ChipsRow(night, chipQuery) { onCloseChips() }
                    }
                }
                // Todo Fase D, D3 — la lista offline toma este hueco cuando el mapa OSM respondió
                // (una superficie, un hueco: las dos listas nunca comparten la columna, norma dura 3).
                val poiState by PoiWatcher.state.collectAsState()
                if (poiState.visible) {
                    OfflinePoiList(poiState, night, listH, rail)
                } else if (results.isNotEmpty() && (searching || poisOpen)) {
                    ResultsList(
                        results,
                        details.value,
                        night,
                        listH,
                        photoTile,
                        rail,
                        // With an empty card, pressing a row adds the place to the route.
                        onPick,
                        { p -> onDetail(p) { card -> details.value = details.value + (p.placeId to card) } },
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

}
