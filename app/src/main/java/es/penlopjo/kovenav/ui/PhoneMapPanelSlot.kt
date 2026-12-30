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
import androidx.compose.ui.platform.LocalContext
import es.penlopjo.kovenav.core.MapSourceStore
import es.penlopjo.kovenav.core.MapSource
import es.penlopjo.kovenav.core.NightPreference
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

/**
 * **El slot de arriba a la derecha (la panel de capas), solo.** Sale de `PhoneMapScreen.kt` por la
 * regla dura 9 de AGENTS.md, y por la norma dura 3: la panel `🗺` es **un** slot con **un** inquilino, y la
 * norma dura 4: el bottom medido de la panel entra en `MapTopBand` y la cámara lo despeja.
 *
 * **La medida que se conserva:** la panel es **hermana** de la columna de tejas (pinned TopEnd), no hijo de
 * la columna: como hijo, abrir la panel hacía crecer la columna y las tejas de después salían por el borde
 * de abajo. El `heightIn` + `verticalScroll` dan la altura que la pantalla deja.
 */
@Composable
internal fun TopPanelSlot(
    layersOpen: Boolean,
    night: Boolean,
    mode: NightPreference,
    mapType: Int,
    traffic: Boolean,
    voiceGuidance: Boolean,
    routeSize: Int,
    radarWatch: Boolean,
    mirrorCam: Boolean,
    tftUi: Boolean,
    tiles: Int,
    maxW: Dp,
    maxH: Dp,
    onMapType: (Int) -> Unit,
    onTraffic: (Boolean) -> Unit,
    onVoiceGuidance: (Boolean) -> Unit,
    onNight: (Boolean) -> Unit,
    onOverview: () -> Unit,
    onRadarWatch: (Boolean) -> Unit,
    onMirrorCam: (Boolean) -> Unit,
    onTftUi: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sourceCtx = LocalContext.current
    val mapSource by MapSourceStore.source.collectAsState()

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
    // `maxW`/`maxH` are read **outside** the `Box` content lambda: they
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
    val panelW = (maxW - 24.dp).coerceAtLeast(180.dp)
    val panelH = (maxH - btnBlock - 96.dp - 8.dp).coerceAtLeast(96.dp)
    Box(
        modifier = modifier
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
            mode,
            mapType,
            mapSource,
            traffic,
            voiceGuidance,
            routeSize > 1,
            radarWatch,
            onMapType,
            onSource = { MapSourceStore.set(sourceCtx, it) },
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

}
