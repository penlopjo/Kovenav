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
import es.penlopjo.kovenav.core.RadarAhead

/**
 * **El stack de guía de arriba a la izquierda, solo.** Sale de `PhoneMapScreen.kt` por la regla dura 9 de
 * AGENTS.md, y por la norma dura 3: la carta de giro y la carta de radar son **una** columna (un solo slot
 * medido), no dos cajas absolutas.
 */
@Composable
internal fun GuidanceStack(
    navRunning: Boolean,
    radarWatch: Boolean,
    radarAhead: RadarAhead?,
    night: Boolean,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
// ------------------------------------------------ the top-left guidance stack (guiding)
// The turn card and the radar card are **one** top-left column, not two absolute boxes: a stack
// keeps `●` on a stop square inside the turn card, the radar below it, and one measured band slot.
// The SDK's own turn card owns the top room when it is drawn; the left route line lives in the
// The SDK's own turn card owns the top room when it is drawn; the left route line lives in the
// **left band**, not in this top column, so the top stack does not paint a horizontal bar over
// the map. The guiding search is **not** drawn with a route loaded ([SearchRules]), so this
// column hangs at the room the app has always left the SDK card, under the measured SDK wall.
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
        modifier = modifier
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(
                start = KoveSpace.MD.dp,
                // The room the app has always left the SDK card: the guiding search is not drawn
                // with a loaded route ([SearchRules]), so there is no pill row above this column.
                top = KoveSize.SDK_TOP.dp,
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
}
