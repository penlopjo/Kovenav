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
import es.penlopjo.kovenav.core.GuidanceCard
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.ui.kovePalNow
import es.penlopjo.kovenav.core.toggleLayers
import es.penlopjo.kovenav.core.toggleRoutes

/**
 * **La columna de tejas del mapa del teléfono, sola.** Sale de `PhoneMapScreen.kt` por la regla dura 9 de
 * AGENTS.md, y por la norma dura 2: `N ◎ + − 🗺 🛣` (y `■` con la guía) son **una** columna con **una** tecla
 * cada puerta, y `📍` no está en la columna porque la fila de grupos tiene una sola puerta, la barra de
 * búsqueda.
 *
 * **Las medidas que se conservan (regla dura 4):** la columna se dibuja **última** (pinta sobre la panel de
 * capas y sobre la carta de ruta), el padding de abajo despeja el footer del SDK, y las tejas se encogen a
 * 36 dp cuando la pantalla no es suficientemente alta.
 */
@Composable
internal fun RightTileColumn(
    night: Boolean,
    tile: Dp,
    layersOpen: Boolean,
    routesOpen: Boolean,
    navRunning: Boolean,
    onNorth: () -> Unit,
    onCenter: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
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
    modifier = modifier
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
