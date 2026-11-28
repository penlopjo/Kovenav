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
import es.penlopjo.kovenav.core.LineMark
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RoadPoi
import androidx.compose.ui.unit.Density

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
// stays the `📷` tile of the layers panel. It is drawn **after** the guidance column, and the
// guiding search is not drawn with a route loaded ([SearchRules]), so the line keeps the whole
// room the two walls leave.
//
// The density, the top band and the band px are read **above** (the camera padding pays the same
// measured walls), so the line pays the same numbers the panels drew.
@Composable
internal fun MapRail(
    route: List<Prediction>,
    coords: Map<String, Pair<Double, Double>>,
    roadPois: List<RoadPoi>,
    radars: List<RadarOnRoute>,
    poiCats: Set<String>,
    roadPts: List<Pair<Double, Double>>,
    lineKm: Double?,
    lineTotal: Double,
    topBandPx: Int,
    maxHPx: Int,
    density: Density,
    night: Boolean,
    modifier: Modifier = Modifier,
) {
    val bottomTopPx = MapBottomBand.topPx.collectAsState().value
val lineMarks = RouteLine.marks(route, coords, roadPois, radars, poiCats, lineKm, lineTotal, roadPts)
val railRoomHdp = with(density) {
    MapCentre.railHeightPx(
        topBandPx,
        bottomTopPx,
        (KoveSpace.SM * density.density).toInt(),
        maxHPx,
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
// El tamaño del corredor entra en el sig: una re-busca que no cambia el número de marcas sí cambia
// **la medida de la cota**, y esa medida es la que el campo lee para ajustar la banda (A32).
val lineSig = "${lineMarks.size}:${roadPois.size}:${topBandPx}:${bottomTopPx}:${railHdp.value.toInt()}"
LaunchedEffect(lineSig) {
    if (lineSig != lineLog) {
        lineLog = lineSig
        KoveLog.add(
            "map",
            "línea de ruta: ${lineMarks.size} marca(s), banda arriba " +
                "${topBandPx}px, carta arriba ${bottomTopPx}px, sala ${railRoomHdp.value.toInt()}dp, " +
                "raíl ${railHdp.value.toInt()}dp -> " +
                // el paréntesis es parte de la puerta: `if (c) "pintada" else "no pintada" + " · cota"` se
                // parsea como `if (c) "pintada" else ("no pintada" + " · cota")`, así que la **medida de la cota
                // sólo salía cuando la línea NO se pintaba** (medido en el teléfono el 2026-11-28: la línea
                // `línea de ruta: 7 marca(s) -> pintada` no llevaba la cota). La medida de A32 es la lectura que
                // se fija en carretera, y se perdía justo en el caso que el rider usa.
                (if (lineMarks.isNotEmpty() && lineTotal > 0.0 && railHdp >= KoveScroll.LINE.dp)
                    "pintada" else "no pintada") + " · ${RouteLine.cutWords(roadPois, roadPts, poiCats)}",
        )
    }
}
if (lineMarks.isNotEmpty() && lineTotal > 0.0 && railHdp >= KoveScroll.LINE.dp) {
    Box(
        modifier = modifier
            // The line hangs **tight** to the left edge and to the bottom of the top band
            // (`KoveSpace.LINE_EDGE` / `KoveSpace.XS`): the rider asked for the rail to touch
            // the frame, not to float in a strip of map. The camera padding pays the
            // **measured** edge, so the framed route moves left with the card and never lands
            // behind the labels.
            .padding(
                start = KoveSpace.LINE_EDGE.dp,
                top = with(density) { topBandPx.toDp() } + KoveSpace.XS.dp,
            ),
    ) {
        PhoneRouteLine(lineMarks, lineTotal, lineKm, railHdp.value.toInt(), night)
    }
}

}
