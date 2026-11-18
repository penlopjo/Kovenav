package es.penlopjo.kovenav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.ui.theme.KoveElev
import es.penlopjo.kovenav.ui.theme.KovePal
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.ui.theme.kovePal

/**
 * The shared shape language of the app, on top of the token table
 * ([es.penlopjo.kovenav.ui.theme.KoveDesign]).
 *
 * The point is **one card, one chip, one tile** for every screen. The map screen had its own card
 * (14 dp), the panels theirs (18 dp), the radar card another (16 dp), the menu used Material's 4 dp
 * `Card`, and the letters were hand-written `fontSize`s in each file: five surfaces and a dozen
 * sizes for one app. Here the surface is one modifier that reads the night flag from a
 * `CompositionLocal`, so a primitive that has no `night` parameter (the menu cards, the tiles, the
 * permission rows) paints the **same** card as the result row of the map.
 *
 * The night flag lives in `LocalKoveNight`, provided once per screen by [PhoneMapScreen] and
 * [PhoneUi], and it is `KoveState.nightMode` (the `🌙` of the layers panel), not the system's dark
 * mode: the rider puts the map in night mode, and the menu, the cards, the tiles and the Kove panel
 * go with it.
 */

/** The night flag the surfaces read. Provided once per screen (the map, the menu). */
val LocalKoveNight = compositionLocalOf { false }

/** The palette of the screen the control is composed on. */
@Composable
fun kovePalNow(): KovePal = kovePal(LocalKoveNight.current)

/** The palette of a given night mode, for the composables that take `night` as a parameter (the map
 *  tiles, the remote rows) rather than reading the local. */
fun kovePalNow(night: Boolean): KovePal = kovePal(night)

/** The surface every card, panel, pill and tile of the app uses: the fill, the hairline outline,
 *  and no lift. `accent` is the outline of a card that carries a colour of its own (the radar
 *  card is the yellow of CartoDroid's flash, the progress strip its cyan), and `fill` overrides
 *  the card fill (the filled cyan tile of a switch that is ON).
 *
 *  The shadow comes first, then the fill, then the outline. `KoveElev` is 0 in every slot: a
 *  CartoDroid panel has no lift, its edge is the `SEPARATOR` hairline, and a shadow is not a
 *  separator. The call keeps the order so a future lift cannot land by accident. */
@Composable
fun Modifier.koveSurface(
    radius: Float = KoveShape.CARD,
    elev: Float = KoveElev.CARD,
    accent: Color = Color.Unspecified,
    stroke: Float = KoveStroke.HAIR,
    fill: Color = Color.Unspecified,
): Modifier {
    val pal = kovePalNow()
    val shape = RoundedCornerShape(radius.dp)
    val bg = if (fill != Color.Unspecified) fill else pal.fill
    val line = if (accent != Color.Unspecified) accent else pal.outline
    return this.then(
        Modifier
            .shadow(elev.dp, shape, ambientColor = pal.shadow, spotColor = pal.shadow)
            .background(bg, shape)
            .then(if (stroke > 0f) Modifier.border(stroke.dp, line, shape) else Modifier)
    )
}

/** The card surface with its inner padding: what every card of the app is. */
@Composable
fun Modifier.koveCard(
    radius: Float = KoveShape.CARD,
    elev: Float = KoveElev.CARD,
    accent: Color = Color.Unspecified,
): Modifier = koveSurface(radius, elev, accent, KoveStroke.HAIR)

/** One card section: the head and the rows inside, the same shape in every screen of the app (the
 *  Ajustes form, the track lists, the WiFi rows, the permissions, the panels). */
@Composable
fun KoveSectionCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val pal = kovePalNow()
    Column(
        modifier = modifier
            .koveCard()
            .padding(KoveSpace.PAD.dp),
        verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
    ) {
        Text(KoveType.head(title), style = KoveType.section, color = pal.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        content()
    }
}

/** A tile of the map-button family: a square of [KoveSize.TILE] with the glyph inside. The state of
 *  a switch lives in the **tile** (the fill), because an emoji is painted from its own color font
 *  and a letter cannot carry the state (see [MapBtn]). */
@Composable
fun KoveTileShell(
    selected: Boolean,
    accent: Color = Color.Unspecified,
    tile: Float = KoveSize.TILE,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val pal = kovePalNow()
    val fill = when {
        accent != Color.Unspecified && selected -> accent
        selected -> pal.accent
        else -> pal.fill
    }
    Box(
        modifier = modifier
            .size(tile.dp)
            .koveSurface(
                radius = KoveShape.TILE,
                elev = KoveElev.TILE,
                stroke = if (selected) KoveStroke.NONE else KoveStroke.HAIR,
                fill = fill,
            ),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The stadium chip: the quick POI chips, the map-type chips, the category chips. A chip that is
 *  **not** ticked is a card surface with a hairline and the darkest ink the palette has; a ticked
 *  chip is the cyan wash CartoDroid gives a selected row (`DARKCYAN_SELECTED`), with the cyan
 *  outline, so the tick is the pair fill+outline and not a letter. */
@Composable
fun KoveChipShell(
    selected: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val pal = kovePalNow()
    val shape = RoundedCornerShape(KoveShape.CHIP.dp)
    Box(
        modifier = modifier
            .background(if (selected) pal.accentSoft else pal.fill, shape)
            .border(
                KoveStroke.HAIR.dp,
                if (selected) pal.accent else pal.outline,
                shape,
            ),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** The status chip of the link card (`BLE ✓`, `Vídeo —`): the colour is the state, so `✓` is the
 *  cyan of the action and `—` is the yellow of the flash, and the chip carries its own outline. */
@Composable
fun KoveStatusChip(label: String, on: Boolean) {
    val pal = kovePalNow()
    val shape = RoundedCornerShape(KoveShape.CHIP.dp)
    val line = if (on) pal.accent else pal.warn
    Text(
        "$label ${if (on) "✓" else "—"}",
        style = KoveType.meta,
        color = line,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .background(if (on) pal.accentSoft else Color.Transparent, shape)
            .border(KoveStroke.HAIR.dp, line.copy(alpha = 0.45f), shape)
            .padding(horizontal = KoveSpace.SM.dp, vertical = KoveSpace.XS.dp),
    )
}

/** The square icon button of the menu (the back arrow, the voice): the same square the map column
 *  uses, so the menu and the map read as one family of controls. */
@Composable
fun KoveIconButton(
    id: String,
    glyph: String,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    /** The ring key is the id the screen's `RemoteUiKeys` carries; the glyph is only the sign. */
    ringRadius: Float = KoveShape.TILE,
    enabled: Boolean = true,
) {
    val pal = kovePalNow()
    Box(
        modifier = modifier
            .size(KoveSize.TILE.dp)
            .koveSurface(radius = KoveShape.TILE, elev = KoveElev.TILE)
            .remoteUiTarget(id, label, onClick)
            .remoteUiRing(id, ringRadius.dp)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(glyph, style = KoveType.glyph, fontSize = (KoveSize.TILE * KoveSize.GLYPH).sp, color = pal.ink)
    }
}

/** The search pill of the menu screen: the same pill the map screen has (the same height, radius,
 *  outline and lift), so typing a destination in the menu reads as the same control the rider uses
 *  on the map. It is the **keyboard door**: `●` focuses the field. */
@Composable
fun KovePillField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    focus: FocusRequester = remember { FocusRequester() },
    trailing: @Composable () -> Unit = {},
) {
    val pal = kovePalNow()
    Row(
        modifier = modifier
            .height(KoveSize.PILL_H.dp)
            .koveSurface(radius = KoveShape.PILL, elev = KoveElev.PILL)
            .padding(horizontal = KoveSpace.MD.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
    ) {
        Text("🔍", style = KoveType.body)
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = KoveType.body.copy(color = pal.ink),
            cursorBrush = SolidColor(pal.accent),
            modifier = Modifier
                .weight(1f)
                .focusRequester(focus),
            decorationBox = { inner ->
                if (value.isEmpty()) {
                    Text(placeholder, style = KoveType.meta, color = pal.soft)
                }
                inner()
            },
        )
        trailing()
    }
}
