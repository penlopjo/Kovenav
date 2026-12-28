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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalConfiguration
import es.penlopjo.kovenav.core.MapOverlayLayout
import kotlin.math.roundToInt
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
import es.penlopjo.kovenav.core.RouteVariant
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
import es.penlopjo.kovenav.core.RouteStore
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
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.RouteCardRules

/**
 * **Las dos cartas de abajo, juntas.** Sale de `PhoneMapScreen.kt` por la regla dura 9 de AGENTS.md, y por la
 * norma dura 3: `RouteCardRules` decide si la **carta de ruta** (la única superficie de rutas) se pinta, y
 * la carta de telemetría cuelga a la derecha; cada carta publica **su** top medido en `MapBottomBand`, y la
 * banda es el mínimo de las dos.
 *
 * **La regla que se conserva:** la carta se dibuja **antes** de la columna de tejas, y una carta y un panel
 * con la misma lista eran dos anillos, dos `Calcular` y dos superficies pintadas.
 */
@Composable
internal fun BottomCards(
    route: List<Prediction>,
    night: Boolean,
    routesOpen: Boolean,
    routeCardOpen: Boolean,
    routeVariants: List<RouteVariant>,
    variantsBusy: Boolean,
    legalPathsOnly: Boolean,
    osmOffer: Boolean,
    onAcceptOsm: () -> Unit,
    onDismissOsm: () -> Unit,
    osmPlan: OsmPlan?,
    selectedRow: Int,
    telemetryRows: List<String>,
    telemetryValues: Map<String, String>,
    telemetryTire: String?,
    cardH: Dp,
    onStartNav: () -> Unit,
    onClearRoute: () -> Unit,
    onRemove: (Prediction) -> Unit,
    onMove: (Prediction, Int) -> Unit,
    onOverview: () -> Unit,
    onCalcVariants: () -> Unit,
    onPickRow: (Int) -> Unit,
    modifierCard: Modifier,
    modifierTele: Modifier,
) {
    // **La regla del mapa como protagonista** (rider 2026-12-10): la franja inferior reparte el
    // ancho entre la carta de ruta y la telemetría sin solape, con el borde mínimo `EDGE` pegado a
    // los bordes. El ancho de la telemetría entra **medido** (norma dura 4): la carta toma lo que
    // queda tras los dos bordes, el hueco y la telemetría. El padding viejo se aplicaba dos veces
    // (llamada + caja) y dejaba 24 dp por lado: aquí vive una sola vez.
    val density = LocalDensity.current.density
    val surfacePx = (LocalConfiguration.current.screenWidthDp * density).roundToInt()
    val edgePx = MapOverlayLayout.edgePx(density, KoveSpace.EDGE)
    val edgeDp = with(LocalDensity.current) { edgePx.toDp() }
    val gapPx = (KoveSpace.GAP * density).roundToInt()
    var teleWpx by remember { mutableIntStateOf(0) }
    val routeWpx = MapOverlayLayout.routeWidthPx(surfacePx, teleWpx, edgePx, gapPx)
    val routeDp = with(LocalDensity.current) { routeWpx.toDp() }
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
if (
    RouteCardRules.visible(route.size, routeCardOpen, routesOpen) ||
    telemetryRows.isNotEmpty() || telemetryTire != null
) {
    // **La carta de telemetría cuelga del borde de abajo a la derecha** (A35, y la corrección del
    // rider del 2026-11-27: **más pequeña** y **a la derecha**), y la **carta de ruta** sigue abajo a
    // la izquierda. Cada carta publica **su** top medido en `MapBottomBand`, y la banda es el **min**
    // de los dos: la cámara paga la franja entera (norma dura 4, bandas medidas, nunca presupuestadas).
    if (RouteCardRules.visible(route.size, routeCardOpen, routesOpen)) {
        Box(
            modifier = modifierCard
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .heightIn(max = cardH)
                .padding(start = edgeDp)
                .width(routeDp)
                .bottomBandSlot(MapBottomBand.SLOT_ROUTE_CARD),
        ) {
            RouteCard(
                route,
                night,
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
                osmOffer,
                onAcceptOsm,
                onDismissOsm,
                osmPlan,
                selectedRow,
                onPickRow,
            )
        }
    }
    if (telemetryRows.isNotEmpty() || telemetryTire != null) {
        Box(
            modifier = modifierTele
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(end = edgeDp, bottom = edgeDp)
                .onGloballyPositioned { teleWpx = it.size.width }
                .bottomBandSlot(MapBottomBand.SLOT_TELEMETRY),
        ) {
            TelemetryCard(telemetryRows, telemetryValues, tire = telemetryTire)
        }
    }
}

}
