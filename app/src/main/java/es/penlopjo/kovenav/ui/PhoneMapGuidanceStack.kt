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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import es.penlopjo.kovenav.kove.KoveProtocol
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.GuidanceArrow
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapSource
import es.penlopjo.kovenav.core.MapSourceStore
import es.penlopjo.kovenav.core.KoveLog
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
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.ui.kovePalNow
import es.penlopjo.kovenav.core.RadarAhead
import es.penlopjo.kovenav.core.TrackGuideStore
import es.penlopjo.kovenav.core.RangeWarning
import es.penlopjo.kovenav.core.WaypointBearing

/**
 * **El stack de guía de arriba a la izquierda, solo.** Sale de `PhoneMapScreen.kt` por la regla dura 9 de
 * AGENTS.md. La carta de giro de la app está **fuera** del teléfono: el panel de navegación del SDK
 * (cabecera de giros y carta de ETA) es el panel de guía del teléfono; la TFT tiene su propio panel
 * de guiado (`TftGuidance`), que no depende de este stack. Lo único que queda aquí es la carta de radar
 * y, desde Todo T1.3, el **banner del aviso de autonomía** (receta C: solo lectura, sin clave de
 * anillo): cuelga de la misma ranura medida `guidance`, debajo de la sala de la carta del SDK, y va
 * **el primero** — un aviso de repostaje es lo que el rider tiene que ver. Desde 2026-12-23,
con la carta OSM, la **carta de giro** ([TurnCard]) va antes que todo: el `NavigationView` del SDK
no está en la composición y su carta de giros no existe (queja del rider: «no se muestran los
paneles de guiado»). Desde Todo T2.1 cuelga
 * también el **lectura del rumbo a la siguiente parada** (`WaypointReadout`), la misma receta C.
 */
@Composable
internal fun GuidanceStack(
    navRunning: Boolean,
    radarWatch: Boolean,
    radarAhead: RadarAhead?,
    rangeStatus: RangeWarning.Status,
    waypoint: WaypointBearing.Next?,
    night: Boolean,
    modifier: Modifier = Modifier,
) {
// ------------------------------------------------ the top-left guidance stack (guiding)
// The radar card hangs in the top column and the same measured band slot. The SDK's own turn
// card owns the top room when it is drawn; the left route line lives in the **left band**, not in
// this top column, so the top stack does not paint a horizontal bar over the map. The guiding
// search is **not** drawn with a route loaded ([SearchRules]), so this column hangs at the room
// the app has always left the SDK card, under the measured SDK wall.
val ahead = radarAhead
val showRadar = radarWatch && ahead != null
val showRange = rangeStatus.state == RangeWarning.State.WARN
val showWaypoint = waypoint != null
// Con la carta OSM el `NavigationView` del SDK no entra en la composición, así que su carta
// de giros no existe y el panel de guía del móvil es el de aquí (queja del rider 2026-12-23:
// «no se muestran los paneles de guiado»). Con Google la carta del SDK manda y esta no sale:
// una sola puerta, sin duplicar (regla del rider).
val mapSource by MapSourceStore.source.collectAsState()
val tbt by KoveState.tbt.collectAsState()
val osmGuidance by KoveState.osmGuidance.collectAsState()
val osmRiding by KoveState.osmRiding.collectAsState()
// La guía desde track (Todo §3.2): mientras el rider sigue una track, su giro que viene cuelga
// de este stack con la misma receta C (solo lectura, sin clave de anillo).
val following by TrackGuideStore.activeId.collectAsState()
val trackStep by TrackGuideStore.step.collectAsState()
val showTrackGuide = following != null && trackStep != null
val hasStep = tbt.maneuver >= 0 || tbt.guidanceText.isNotBlank() || osmGuidance != null
val showTurn = mapSource == MapSource.Osm && hasStep
val turnIcon =
    if (osmRiding) osmGuidance?.icon ?: GuidanceArrow.iconOfText(tbt.guidanceText)
    else KoveProtocol.koveIcon(tbt.maneuver)
var turnSeen by remember { mutableStateOf(false) }
LaunchedEffect(showTurn) {
    if (turnSeen) KoveLog.add("guía", "la carta de giro del móvil ${if (showTurn) "se ve" else "se cierra"}")
    turnSeen = true
}
if (showRadar || showRange || showWaypoint || showTurn || showTrackGuide) {
    Column(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(
                start = KoveSpace.EDGE.dp,
                // The room the app has always left the SDK card: the guiding search is not drawn
                // with a loaded route ([SearchRules]), so there is no pill row above this column.
                top = KoveSize.SDK_TOP.dp,
            )
            .topBandSlot(MapTopBand.SLOT_GUIDANCE),
        verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
    ) {
        // El giro primero: es lo que el rider lee en cada paso; el aviso de autonomía
        // (Todo T1.3) y la carta de radar cuelgan debajo, como en la cabecera de la TFT.
        if (showTurn) TurnCard(tbt, turnIcon)
        trackStep?.let { s -> if (showTrackGuide) TrackGuideCard(s) }
        if (showRange) RangeBanner(rangeStatus)
        if (showRadar && ahead != null) RadarCard(ahead, night, navRunning)
        // El rumbo a la siguiente parada al final (Todo T2.1): los avisos (autonomía, radar) mandan.
        if (showWaypoint && waypoint != null) WaypointReadout(waypoint)
    }
}
}
