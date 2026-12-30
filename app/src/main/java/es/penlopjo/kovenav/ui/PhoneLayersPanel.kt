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
import es.penlopjo.kovenav.core.MapSource
import es.penlopjo.kovenav.core.MapViewKind
import androidx.compose.ui.platform.LocalContext
import es.penlopjo.kovenav.core.OsmViewStore
import es.penlopjo.kovenav.core.MapViews
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.NightPreference
import es.penlopjo.kovenav.core.nightPreferenceLabel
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
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.kovePalNow

/**

 * The layers panel of the phone: the switchboard of the map. The section is a
 *  `ColumnFlow` with `scrollTo`, so a screen that cannot show every chip keeps the
 *  rows reachable (`heightIn(min = KoveScroll.MIN.dp)` reserves a height where the rows fit, so
 *  the scroll does not fight the layout, and `heightIn(max = KoveScroll.PAGE_WIDE.dp)` bounds the
 *  variants so the overflow stays inside this Box). The chips are read from Flows,
 *  never painted from a state the panel holds. The panel de capas has no Ajustes form
 *  nor screen of its own, and it is not an owner: it is a Composable inside the phone
 *  map, whose owner is [es.penlopjo.kovenav.ui.PhoneMapScreen], so the keys keep the
 *  `map/` prefix (this panel is the map). The radar census and its refresh are **not
 *  in this panel**: a dataset is not a switchboard, and the Ajustes form of the menu
 *  (the owner `main`) is the door that shows the line and refreshes the dataset.
 *  That key is **phone-only** in the panel of the bike, which has no menu: its card
 *  of the layers paints no ring for a control it does not have.
 *
 *  The line of who drives the camera is **not** painted here either: the two mirror chips
 *  (`📷` / `📺`) say what travels to the TFT, which is the switch the rider needs, and the
 *  sentence is diagnosis, so it lives in the log (`CameraMirror.ownerLine()` is written by
 *  `MirrorService` with the mirror state). Measured: the line was the last row of the panel, and
 *  the panel measured 297 dp against the 279 dp of room the screen leaves above the button
 *  column, so it forced the scroll on a panel that had nothing to scroll.
 *
 *  The routes of the destination are **not** in this panel: `🛣` opens the routes block **inside the
 *  route card** (`Calcular` and the rows of the 4 route types), which hangs bottom-left. The layers
 *  panel and the POI UI share **one** top-right slot, so a section in each of them would be a list the
 *  rider reads in two places with two keys; the one-slot rule lives in [KoveState].
 */
@Composable
internal fun LayersPanel(
    night: Boolean,
    mode: NightPreference,
    mapType: Int,
    source: MapSource,
    traffic: Boolean,
    voiceGuidance: Boolean,
    showOverview: Boolean,
    radarWatch: Boolean,
    onMapType: (Int) -> Unit,
    onSource: (MapSource) -> Unit,
    onTraffic: (Boolean) -> Unit,
    onVoiceGuidance: (Boolean) -> Unit,
    onNight: (Boolean) -> Unit,
    onOverview: () -> Unit,
    onRadarWatch: (Boolean) -> Unit,
    mirrorCam: Boolean,
    onMirrorCam: (Boolean) -> Unit,
    tftUi: Boolean,
    onTftUi: (Boolean) -> Unit,
    /** The screen room the panel is allowed to take (see the layout note in
     *  [PhoneMapScreen]): the width keeps the pills from wrapping, the height is the
     *  room left above the button column, and the content scrolls inside it. */
    maxW: Dp,
    maxH: Dp,
) {
    // La vista del motor OSM llega como estado: leer el Flow dentro de la composición
    // es el error que marca el lint (`StateFlowValueCalledInComposition`).
    val osmView by OsmViewStore.view.collectAsState()

    val pal = kovePalNow(night)
    val ortCtx = LocalContext.current
    Box(
        modifier = Modifier
            // The panel keeps its 340 dp cap and takes as much of it as the screen
            // leaves, so the `LazyRow`s never clip a chip at the edge: the widest row is
            // the four 44 dp icon tiles (200 dp inside the 10 dp padding) after the words
            // were replaced by glyphs. The row that measured 221 dp (the census line +
            // `Actualizar censo`) left the panel for the Ajustes form, so nothing in it
            // needs the 340 dp cap to stay on one line.
            .widthIn(max = maxW.coerceAtMost(340.dp))
            .heightIn(max = maxH)
            // The panel is the **sheet** language of the app: the panel radius, the sheet
            // fill (`#F1F3F4` day, `#2F3132` night — a sheet is not a card, it does not
            // sit on white), one hairline, and the lift of a panel.
            .koveSurface(
                radius = KoveShape.PANEL,
                elev = KoveElev.PANEL,
                fill = kovePalNow().fill,
            )
            .padding(KoveSpace.PAD.dp),
    ) {
        val layersScroll = rememberScrollState()
        // `verticalScroll` **composes every child**, so the chips the panel clips are measured with
        // bounds outside the visible card: the section publishes its own rect as the clip
        // (see [LocalUiClip]), so a chip below the `heightIn` of the card is not in the ring, and
        // `●` presses only the chips the rider can see (P2 of the TODO list).
        RemoteUiScrollColumn(
            RemoteUiKeys.SECTION_LAYERS,
            "panel de capas",
            layersScroll,
            with(LocalDensity.current) { 44.dp.toPx().toInt() },
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp)) {
            // `LazyRow`, not `Row`: see the comment of the panel — the rows overflow the
            // 300 dp card, and a `Row` squeezes the last chip into wrapped lines, which
            // is what made the panel tall enough to overflow the button column.
            Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
                MapChip("Google", source == MapSource.Google, night, RemoteUiKeys.mapSource(MapSource.Google)) {
                    onSource(MapSource.Google)
                }
                MapChip("OSM", source == MapSource.Osm, night, RemoteUiKeys.mapSource(MapSource.Osm)) {
                    onSource(MapSource.Osm)
                }
            }
            // Motor de cartografía (rider 2026-12-30): la tarjeta de vistas es la puerta única
            // del motor (la fila de Ajustes sobra) y las vistas existen por motor: `MapViews.
            // viewsOf` es la regla pura que pintan a la vez el móvil y la TFT (norma dura 3).
            LazyRow(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
                MapViews.viewsOf(source).forEach { view ->
                    item {
                        when (view) {
                            MapViewKind.OSM -> MapChip(
                                "Carta OSM",
                                osmView == MapViewKind.OSM,
                                night,
                                RemoteUiKeys.osmView(MapViewKind.OSM),
                            ) { OsmViewStore.set(ortCtx, MapViewKind.OSM) }
                            MapViewKind.ORTO -> MapChip(
                                "Ortofoto",
                                osmView == MapViewKind.ORTO,
                                night,
                                RemoteUiKeys.osmView(MapViewKind.ORTO),
                            ) { OsmViewStore.set(ortCtx, MapViewKind.ORTO) }
                            else -> {
                                val type = when (view) {
                                    MapViewKind.NORMAL -> GoogleMap.MAP_TYPE_NORMAL
                                    MapViewKind.SATELLITE -> GoogleMap.MAP_TYPE_SATELLITE
                                    MapViewKind.HYBRID -> GoogleMap.MAP_TYPE_HYBRID
                                    else -> GoogleMap.MAP_TYPE_TERRAIN
                                }
                                val id = when (view) {
                                    MapViewKind.NORMAL -> RemoteUiKeys.CHIP_MAP
                                    MapViewKind.SATELLITE -> RemoteUiKeys.CHIP_SATELLITE
                                    MapViewKind.HYBRID -> RemoteUiKeys.CHIP_HYBRID
                                    else -> RemoteUiKeys.CHIP_TERRAIN
                                }
                                MapChip(id, mapType == type, night) { onMapType(type) }
                            }
                        }
                    }
                }
            }
            // The four switches are **icon tiles**, not words: at 25 km/h a rider reads a
            // glyph in a glance and cannot read a four-word chip, and the tile is the same
            // 44 dp square as the button column under it, so the two blocks line up. The
            // words are not lost: each tile carries its own name as `contentDescription`
            // (TalkBack reads `Tráfico`, `Voz`, `Noche`, `Radares avisos`), and the TFT
            // panel keeps the word chips — the screen of the bike has no touch and is read
            // at a distance, so there the labels stay (see `TftPanelOverlay.renderLayers`).
            // The state is painted in the **tile**, not in the glyph: these four are emoji
            // and Android paints an emoji from its color font, so a cyan letter would be
            // the same cyan letter in both states (see [MapBtn]). ON fills the square in
            // CartoDroid's cyan, OFF leaves it empty with its thin border, exactly as `🗺`/`🛣`
            // do in the column under it.
            LazyRow(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
                // The traffic layer of the map.
                item { MapBtn(RemoteUiKeys.LAYERS_TRAFFIC, night, traffic, { onTraffic(!traffic) }, desc = "Tráfico") }
                // The Google Maps voice guidance switch: voice + alerts + vibration, to
                // the Bluetooth the rider listens to. Off = silent cards + Kove HUD.
                item { MapBtn(RemoteUiKeys.LAYERS_VOICE, night, voiceGuidance, { onVoiceGuidance(!voiceGuidance) }, desc = "Voz") }
                // El `🌙` cicla el modo (Todo T1.5): `Día → Noche → Auto`, misma clave. La
                // etiqueta dice el modo; el relleno (`selected = night`) es el valor efectivo.
                item { MapBtn(RemoteUiKeys.LAYERS_NIGHT, night, night, { onNight(!night) }, desc = nightPreferenceLabel(mode)) }
                // The radar watch: the 1 Hz loop alerts 1000/500/200 m before each radar
                // of the corridor. Off = no radar card, no voice, no buzz.
                // `📷` is the camera glyph the progress bar and the radar pins of the overlay
                // already use for a speed camera, so the tile means the same thing here as
                // everywhere else in the app. This tile is the **only** door of the watch: the
                // route card carries **no** radar at all (the `Avisos` chip, its caption, the
                // census head and the radar rows are gone, and with them the second key
                // `card/avisos`). The POI
                // category tick `Radar (lista)` is a **different** switch (the census list),
                // and the two are read in the same session: the words keep them apart, and
                // only this tile is a glyph.
                item { MapBtn(RemoteUiKeys.LAYERS_RADAR_WATCH, night, radarWatch, { onRadarWatch(!radarWatch) }, desc = "Radares avisos") }
            }
            // The camera mirror: the phone map and the TFT panel share **one** camera, so
            // what the rider does on the phone shows on the screen of the bike. Off = two
            // independent maps, the escape hatch on the road when the mirror misbehaves.
            // The line says which screen drives the camera: the phone while its screen is
            // awake, the TFT when the phone sleeps (the handlebar keys act on it).
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item { MapChip(RemoteUiKeys.CHIP_MIRROR, mirrorCam, night) { onMirrorCam(!mirrorCam) } }
                // The UI mirror: the pill, the results, the route card, the radar card and
                // the layers panel are drawn on the panel window, so the rider reads on the
                // bike screen what they are doing on the phone. Off = only the map and the
                // SDK cards travel to the TFT.
                item { MapChip(RemoteUiKeys.CHIP_UI_IN_TFT, tftUi, night) { onTftUi(!tftUi) } }
            }
            // The line of who drives the camera is not drawn here (see the header): the two mirror
            // chips above are the switches the rider needs, and the sentence is diagnosis, so it
            // lives in the log. Removing it is also the row the panel does not have to buy: the
            // panel gets 279 dp of room above the button column on this phone, and with the line it
            // measured 297 dp, so it scrolled with nothing to scroll.
            if (showOverview) {
                MapChip(RemoteUiKeys.CHIP_OVERVIEW, false, night) { onOverview() }
            }
            }
        }
    }
}
