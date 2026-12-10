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
            .padding(horizontal = KoveSpace.EDGE.dp, vertical = KoveSpace.SM.dp),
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

/** A card action as a **tile** the caller measured (`KoveSize.TILE.dp`): the card has a fixed
 *  width, so an action needs a shape of its own to stop reading as a floating sign and to give the
 *  thumb a real tap square (gloves press the row itself, and `●` on the ring runs the same action).
 *  It is `MapBtn` without the size/selection parameters and **with the id passed in**: the glyph
 *  cannot be the id when several cards of the same kind draw the same sign, so the **caller** hands
 *  the key (the `■` of the guidance card is no longer painted on the phone — the SDK panel owns guidance —
 *  and the `resCard` of a result walk lives on the title link, not on a tile). The empty tile look matches the map buttons: light fill,
 *  thin border. The radius and the glyph follow the size, so a 20 dp tile still reads as a square
 *  with a sign inside it.
 *
 *  `fill` paints a **filled** square (the `■` of the right column is `pal.danger`, the red of a stop,
 *  with `pal.onDanger` white on it), and the hairline goes with a fill: a red square with a hairline is
 *  a sign, not a square. A tile that has no fill stays the card square the map buttons use.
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
