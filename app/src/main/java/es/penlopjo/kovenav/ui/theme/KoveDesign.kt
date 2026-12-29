package es.penlopjo.kovenav.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.KoveState

/**
 * The design tokens of the app: **one table** the phone (Compose), the Kove panel (the plain
 * view tree of [es.penlopjo.kovenav.mirror.PanelSkin]) and the Material theme all read.
 *
 * Every value is a `Float` of **dp/sp**, not a `Dp`/`TextUnit`: the phone writes
 * `KoveShape.CARD.dp` and the panel writes `skin.dpf(KoveShape.CARD)`, so the two screens
 * cannot drift. The drift is exactly what the app had before this file: the phone cards were
 * 14, 16 and 18 dp, the panel cards 10 and 14 dp, the menu cards used Material's 4 dp, the
 * letters were 9, 10, 11, 12, 13, 14, 15, 16 and 22 sp spread by hand, and the menu followed the
 * **system** night mode while the map followed the app's `🌙` switch — the same rider, on the
 * same ride, read two palettes.
 *
 * The scale is **CartoDroid's** (`CRTDRD`): `rounded_background` is a 12 dp box, `rounded_top` a
 * 16 dp sheet, `handle_background` a 4 dp bar, the selection is a 12 dp box, the letters of a
 * label are 16 sp and the title strip is 18 sp **in caps**, and the panels are flat: the hairline
 * `SEPARATOR` is the edge, so the lift is zero (see [KoveElev]). The map buttons keep the 44 dp
 * square a gloved thumb needs, which is a rider size, not a CartoDroid size.
 */

// ------------------------------------------------------------------ the shape scale (dp)
object KoveShape {
    /** The search box: `rounded_top` is CartoDroid's 16 dp sheet, so the pill is a rounded
     *  rectangle, not a stadium. */
    const val PILL = 16f
    /** Every card: the result rows, the route card, the radar card, the progress strip, the
     *  layers panel, the menu sections, the menu tiles. `rounded_background`
     *  is CartoDroid's 12 dp box, and the box the selection gets is the same 12 dp box, so one
     *  radius is the whole app: the rider learns one shape, not four. */
    const val CARD = 12f
    /** The panel that floats over the map (Material `shapes.large` reads it too): `rounded_top`. */
    const val PANEL = 16f
    /** The square map tiles (the right column, the four switch tiles of the layers panel). */
    const val TILE = 12f
    /** The chip: CartoDroid ticks a row by painting a 12 dp box under it, so a chip is a rounded
     *  rectangle, not a stadium. */
    const val CHIP = 12f
    /** The row action tiles (`＋` `🏁`) inside a result card: `handle_background` is 4 dp. */
    const val ACTION = 4f
    /** The place photo square. */
    const val PHOTO = 4f
    /** The fields and the buttons of the menu (Material `shapes.small`): the 4 dp handle. */
    const val FIELD = 4f
    /** The progress bar line (CartoDroid's 5 dp handle). */
    const val BAR = 3f
}

// ------------------------------------------------------------------ the spacing scale (dp)
object KoveSpace {
    const val XS = 4f
    /** **El borde mínimo sobre el mapa** (decisión del rider 2026-12-10): todo elemento que se
     *  monta sobre el mapa cuelga de los bordes con este respiro para que el mapa visible sea el
     *  mayor posible. Lo lee `core/MapOverlayLayout.edgePx`, escalado por la densidad de cada
     *  superficie (teléfono y TFT pintada). */
    const val EDGE = 4f
    const val SM = 8f
    /** The rider's margin: every card, every panel and the pill hangs 12 dp inside the safe area. */
    const val MD = 12f
    const val LG = 16f
    /** The inner padding of a card, and the gap of its rows. */
    const val PAD = 12f
    const val GAP = 10f
    /** The vertical padding of a card row. */
    const val ROW_V = 10f
    /** The margin the **route line** hangs from the left edge of the screen. The line is a scale the
     *  rider reads with the map, so it hangs tight: `MD` (12 dp) left a strip of map between the rail
     *  and the edge that the rider read as a frame around the line. The camera padding pays the
     *  **measured** edge + the gap (`MapLeftBand`), so a tighter card moves the framed route left with
     *  it, and the road never lands behind the labels. */
    const val LINE_EDGE = 4f
    /** The inner padding of the route line card: the gap between the accent frame and the rail / the
     *  labels. The card is a scale, not a text block, so the letters sit close to the frame. The phone
     *  reads `KoveSpace.LINE_PAD.dp` and the Kove panel `skin.dp(KoveSpace.LINE_PAD)`, so the two
     *  surfaces cannot drift. */
    const val LINE_PAD = 4f
}

// ------------------------------------------------------------------ strokes and elevation (dp)
object KoveStroke {
    /** The hairline a card carries (the panel reads it as a `setStroke` of 1 dp). */
    const val HAIR = 1f
    /** The outline of a card that carries an accent (the radar card is the yellow of `warn`, the
     *  progress strip is the cyan of `accent`). */
    const val ACCENT = 1.5f
    /** The QXS-001 focus ring. */
    const val RING = 3f
    const val NONE = 0f
    /** The route line, as **CartoDroid** draws it: `NAVIGATIONLINE_STROKE_WIDTH_TOP` is 8 (the yellow
     *  line) over `NAVIGATIONLINE_STROKE_WIDTH_BOTTOM` 14 (the black casing), and the trail the rider
     *  left behind is one step thinner. The phone `GoogleMap` polyline and the painted frame of the bike
     *  screen pay the **same** numbers: a road that is 8 dp on the phone and 16 px on the bike is the
     *  same road read at two sizes, and a route that is thinner on one screen is the route the rider
     *  trusts less. */
    const val ROUTE = 8f
    const val ROUTE_CASING = 14f
    const val TRAIL = 6f
}

object KoveElev {
    /** CartoDroid is **flat**: every panel, dialog and card of it is a fill with a hairline, and no
     *  surface has a lift. The lift is what made KoveNav read as a Google Maps clone; here the edge is
     *  the `SEPARATOR` hairline, so the four elevations are zero and the cards are stacked by their
     *  outlines, the way CartoDroid stacks a list. */
    const val TILE = 0f
    const val CARD = 0f
    const val PANEL = 0f
    const val PILL = 0f
}

// ------------------------------------------------------------------ the control sizes (dp)
object KoveSize {
    /** The search pill: the tap zone a gloved thumb has. */
    const val PILL_H = 52f
    /** The square map tile. */
    const val TILE = 44f
    /** The row of chips. */
    const val CHIP_ROW = 44f
    /** The photo square in a wide result row, the mid row, and the row that has no room for it. */
    const val PHOTO_WIDE = 52f
    const val PHOTO_MID = 40f
    /** The roadbook tulip square on the TFT sheet (T4.2 lote 4): el pictograma de rally se lee
     *  de golpe, y en el lienzo de 600x1024 veintiún filas con su cuadrado caben enteras. */
    const val TULIP = 32f
    /** La rejilla de lectura de la hoja del roadbook (fotos del rider 2026-12-29): columna de
     *  kilometraje, celda del tulipán y alto de fila, en el lienzo de 600x1024 de la TFT. */
    const val ROADBOOK_KM = 100f
    const val ROADBOOK_TULIP = 180f
    const val ROADBOOK_ROW = 150f
    /** The action tiles, clamped so the ring stays aimable. */
    const val ACTION_MIN = 20f
    const val ACTION_MAX = 36f
    const val ACTION = 34f
    /** The glyph size inside a square is a fraction of the square, so a small tile keeps its sign. */
    const val GLYPH = 0.42f
    /** The words floor of a result row: the only thing that cannot be paid by shrinking a glyph. */
    const val WORDS_FLOOR = 150f
    /** The width of the right panel (the layers/routes sheet) on the bike screen, in dp. */
    const val PANEL_W = 300f
    /** The widest the phone panel may be; below this the words get a rail, above it two columns. */
    const val PANEL_MAX = 340f
    /** The width of the guidance cards (radar, progress), in dp. */
    const val GUIDE_CARD_W = 230f
    /** The width of the **left route line** card: the rail (the bar of `BAR_H` and the discs of
     *  `MARK_R`) plus the short label the rider reads at a distance (`⛽ 2,4 km`, `📷 950 m 50`). It is
     *  narrower than [GUIDE_CARD_W] on purpose: the line hangs on the left, and on a 360 dp phone the
     *  map must stay visible next to it (the camera pays the card + the gap through `MapLeftBand`), so
     *  the name of a place is not the thing the rail prints, and the long words are ellipsed.
     *
     *  The number is the rail column (`MARK_R * 3` = 27 dp), the card padding (`PAD` twice = 24 dp) and
     *  the **words floor of the label** (glyph + what is left, `📷 950 m` is the widest the rail prints, at
     *  `KoveSp.META`): 27 + 24 + 53 = **104 dp**. The name and the radar limit are not painted (the rail
     *  is a scale, not a list), so the card never gets wider, and the map keeps the room it needs. */
    const val LINE_W = 104f
    /** The speed circle inside the radar card, in dp. */
    const val LIMIT_CIRCLE = 42f
    /** The top room the SDK turn card occupies; the phone guidance card starts below it. */
    const val SDK_TOP = 64f
    /** The progress mark radius, in dp. The phone uses `MARK_R * 2` as its size. */
    const val MARK_R = 9f
    /** The row the progress bar rides in, in dp. */
    const val BAR_ROW = 26f
    /** The bar itself, in dp. */
    const val BAR_H = 5f
    /** The circle of a map control (the follow-me tile), in dp. */
    const val CONTROL_CIRCLE = 42f
    /** The maneuver icon of the guided strip, in dp (the SDK square the rider reads). */
    const val MANEUVER_ICON = 42f
    /** The height of the search pill, min and max (the row the rider types in). */
    const val PILL_MIN = 56f
    const val PILL_MAX = 64f
    /** The strip the HUD tiles reserve at the top of the map (where the panels start), in dp. */
    const val HUD_TOP = 96f
    /** The clear at the bottom of the map for the sheet/box that rides under the panels, in dp. */
    const val SHEET_CLEAR = 120f
    /** The inset of a panel from the screen edge, in dp (the panel reserves the control rail). */
    const val PANEL_INSET = 24f
    /** The rider's **arrow** on the left route line: the chevron of
     *  [es.penlopjo.kovenav.core.PositionArrow] painted at the head of the fill, in dp. It is the width
     *  of the rail column (`MARK_R` twice), so the arrow spans the rail and never reaches the labels,
     *  and the phone canvas and the Kove panel canvas scale the same square (rule 1, one design table).
     *  It replaces the rider disc of the line (the rider's request of 2026-11-29). */
    const val ARROW = MARK_R * 2f
}

// ------------------------------------------------------------------ the panel transparency (Ajustes)
/**
 * The transparency the rider sets for the panels in Ajustes, in percent. The ceiling is **80**, not
 * 100: a panel at 100 % is letters floating on the map with no card under them, and a card with no
 * card is not a panel (the ring, the hairline and the row the thumb presses need a body).
 */
object KovePanelAlpha {
    const val MAX = 80
    const val STEP = 10
    const val DEFAULT = 0
    /** Las dos posiciones de CartoDroid: el HUD de día `#7000` (47 % de cuerpo) está en **56** de
     *  transparencia, y el panel `#222222` de noche al 80 % está en **20**. Son posiciones del slider,
     *  no el default: `DEFAULT = 0` es la carta opaca que el rider pidió. */
    const val CRTDRD_DAY = 56
    const val CRTDRD_NIGHT = 20

    /** El paso de `●`: una pulsación sube **10 %**, y en el techo 80 la pulsación vuelve a **0** (el
     *  rider barre la carretera y quiere la carta opaca al terminar). La regla vive en la mesa, no en el
     *  layout del slider, así que el móvil, el anillo de la TFT y la prueba JVM leen la misma puerta. */
    fun stepUp(t: Int): Int = if (t >= MAX) 0 else (t + STEP).coerceAtMost(MAX)
}

/** The height a scroll section reserves: a section with a scroll is drawn at a fixed height, and
 *  the remote focus/clip math uses that height. `KoveScroll.PAGE` is the normal page, `PAGE_WIDE`
 *  the page with the big blocks, `MAX` the ceiling a section may ask for. */
object KoveScroll {
    /** The minimum a scroll reserves, where the rows fit. */
    const val MIN = 120f
    /** The page of a normal section (list of rows, cells). */
    const val PAGE = 200f
    /** The page of the big blocks (the chat, the voice, the layers sheet). */
    const val PAGE_WIDE = 260f
    /** The block of the waypoint rows. */
    const val WAYPOINTS = 150f
    /** The block of the stop-name rows. */
    const val STOP_NAMES = 150f
    /** The block of the route rows / the stop rows. */
    const val ROUTES = 120f
    /** The floor of the route line: **2 rows** of `KoveSize.BAR_ROW` (52 dp) — the rider dot and at
     *  least one mark. The line is not a scroll section, so it does not pay the `MIN` page floor
     *  (120 dp): measured on the phone (density 3, guiding, top band bottom 1224 px, route card top
     *  1500 px), the room the two bands leave is 228 px = **76 dp**, and a 120 dp floor painted **no**
     *  line at all (the field symptom the rider reported). Below 2 rows the rail is not painted. */
    const val LINE = 52f
}

// ------------------------------------------------------------------ the type scale (sp)
/** The letters of the app, as `Float` sp. Compose takes `KoveSp.CARD.sp`, the panel canvas takes
 *  `skin.sp(KoveSp.CARD)`, so a row reads the same on the phone and on the bike screen. */
object KoveSp {
    /** The distance in the TFT guidance header. */
    const val HEADER = 24f
    /** The title of a screen (the menu header). */
    const val TITLE = 20f
    /** The head of a card section, and the head of a panel: CartoDroid's title strip is 18 sp
     *  (`UserFormPagerTitleStrip`). */
    const val SECTION = 18f
    /** The title of a card, and the title of a result row (the place name): CartoDroid labels its
     *  rows at 16 sp (`toc_drawer_list_item`, `layername`). */
    const val CARD = 16f
    /** The words the rider reads at speed. */
    const val BODY = 14f
    /** The secondary line of a row (address, category, distance). */
    const val META = 12f
    /** A hint line, a caption, a page line. */
    const val CAPTION = 11f
    /** The smallest line the app prints (the page line, the census line). */
    const val MICRO = 10f
    /** The photo attribution the Places Terms oblige. */
    const val CREDIT = 9f
}

/** The Compose half of the type scale. Every `Text` of the app takes one of these styles, so the
 *  scale is not a `fontSize` written by hand on each row. */
object KoveType {
    val title = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = KoveSp.TITLE.sp,
        lineHeight = (KoveSp.TITLE + 6).sp,
        letterSpacing = 0.15.sp,
    )
    val section = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = KoveSp.SECTION.sp,
        lineHeight = (KoveSp.SECTION + 5).sp,
        letterSpacing = 1.2.sp,
    )
    /** CartoDroid writes every section title in caps (`UserFormPagerTitleStrip`, the
     *  `textAllCaps` of its layout XML): the head of a section is a strip, not a sentence.
     *  Compose `TextStyle` has no caps flag, so the head takes the uppercase of its word
     *  through this helper at the two section-head surfaces (see [KoveSectionCard]). */
    fun head(text: String) = text.uppercase()
    val cardTitle = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = KoveSp.CARD.sp,
        lineHeight = (KoveSp.CARD + 5).sp,
    )
    val body = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = KoveSp.BODY.sp,
        lineHeight = (KoveSp.BODY + 5).sp,
    )
    val bodyBold = body.copy(fontWeight = FontWeight.Bold)
    val meta = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = KoveSp.META.sp,
        lineHeight = (KoveSp.META + 4).sp,
    )
    val metaBold = meta.copy(fontWeight = FontWeight.Bold)
    val caption = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = KoveSp.CAPTION.sp,
        lineHeight = (KoveSp.CAPTION + 4).sp,
    )
    val micro = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = KoveSp.MICRO.sp,
        lineHeight = (KoveSp.MICRO + 4).sp,
    )
    val credit = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = KoveSp.CREDIT.sp,
        lineHeight = (KoveSp.CREDIT + 3).sp,
    )
    /** The log, the MAC, the census line: machine text, one step below the rider's words. */
    val mono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = KoveSp.CAPTION.sp,
        lineHeight = (KoveSp.CAPTION + 4).sp,
    )
    /** The label of a button, a chip, a tile action. */
    val label = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = KoveSp.BODY.sp,
        lineHeight = (KoveSp.BODY + 4).sp,
        letterSpacing = 0.2.sp,
    )
    /** The square glyph of a map tile: it follows the size of the tile, so the caller copies the
     *  fontSize in. */
    val glyph = TextStyle(fontWeight = FontWeight.Bold)
}

// ------------------------------------------------------------------ the palette
/**
 * One palette, read with the **app's** night flag (`KoveState.nightMode`, the `🌙` of the layers
 * panel), not the system's. The map is the app, and the rider switches the map to night with
 * `🌙`; the menu, the cards and the Kove panel follow the same flag, so one ride reads one palette.
 *
 * The names are **what the colour does**, not what it is: `accent` is the action (CartoDroid's
 * cyan), `warn` is the attention (CartoDroid's yellow flash), `ok` is the state that is ticked
 * (CartoDroid's brown primary), and `onAccent` / `onWarn` are the inks that sit on those fills.
 * The old names (`blue`, `red`, `green`) said what pigment the slot had; the slots moved to
 * cyan, yellow and brown, so a `pal.red` that paints yellow is not a table the rider can read.
 *
 * `danger` is the **route-stop** square: `＋` drops a stop in the route, and the rider presses it
 * with gloves at speed, so it is the colour of a stop, not the cyan of an action. CartoDroid has
 * no red slot, so this is the app's own: a red that keeps white ink on it in both modes (white on
 * the tile is 5,6:1, and a dark ink on a red tile is not readable at 60 km/h).
 *
 * The card fill is **the transparency the rider sets in Ajustes**: `KoveState.panelTransparency` es el
 * **cuerpo que se quita** (`panelFill`): 0 % es la carta opaca, y las dos cartas de CartoDroid
 * (`#7000` de día, `#222222` al 80 % de noche) son posiciones del slider (56 % y 20 %), no el estado 0.
 * The ink, the hairline and the accents do not move with it: a panel that fades its letters is a panel
 * the rider cannot read.
 */
data class KovePal(
    /** The card / pill / tile surface. */
    val fill: Color,
    /** The screen behind the cards. */
    val screen: Color,
    /** The primary ink. */
    val ink: Color,
    /** The secondary ink. */
    val soft: Color,
    /** The hairline outline. */
    val outline: Color,
    /** The ink of a chip that is not ticked. */
    val chipInk: Color,
    /** The action: the link, the selected chip, the filled tile, the progress bar. */
    val accent: Color,
    /** The wash a ticked chip gets. */
    val accentSoft: Color,
    /** The ink that sits on a filled accent tile. */
    val onAccent: Color,
    /** The attention: the focus ring, the radar card, the `🏁` destination, the `■` stop. */
    val warn: Color,
    /** The ink that sits on a filled warn surface. */
    val onWarn: Color,
    /** The state that is ticked (`✓`, `usar`). */
    val ok: Color,
    /** The route-stop square: `＋` (the stop dropped in the route at its km). It is a **fill**,
     *  so the ink that sits on it is `onDanger`. */
    val danger: Color,
    /** The ink that sits on a filled danger square. */
    val onDanger: Color,
    /** The focus ring of the handlebar: CartoDroid's flash yellow, the colour that reads on the
     *  dark card of both modes (see `RingDay` / `RingNight`). */
    val ring: Color,
    /** CartoDroid is flat, so there is no shadow: `KoveElev` is zero and this ink never lands.
     *  It stays in the table because `koveSurface` passes it to `Modifier.shadow`. */
    val shadow: Color = Color(0x00000000),
    /** **The paper of the roadbook tulip**: one value for both modes, the paper does not change
     *  with the sun (see `TulipPaper`). */
    val paper: Color = TulipPaper,
)

fun kovePal(night: Boolean) = KovePal(
    fill = panelFill(if (night) CardNight else CardLight),
    screen = if (night) ScreenNight else ScreenLight,
    ink = if (night) InkNight else InkDay,
    soft = if (night) SoftNight else SoftDay,
    outline = if (night) OutlineNight else OutlineDay,
    chipInk = if (night) InkNight else InkDay,
    accent = if (night) AccentNight else AccentDay,
    accentSoft = if (night) AccentWashNight else AccentWashDay,
    onAccent = if (night) OnAccentNight else OnAccentDay,
    warn = CartYellow,
    onWarn = if (night) WarnInkNight else WarnInkDay,
    ok = if (night) OkNight else OkDay,
    danger = DangerRed,
    onDanger = OnDangerRed,
    ring = if (night) RingNight else RingDay,
)

/**
 * The alpha the card fill gets in **Ajustes** (`Transparencia de las cartas`), measured on the phone.
 * The percent is the **body that is taken away**: 0 % is the **opaque** card, and CartoDroid's two
 * cards are positions of the slider, not the state 0 — the day HUD `#7000` (47 %) is **56 %**, the
 * night panel `#222222` al 80 % es **20 %**. El antiguo `base.alpha * (1 - t/100)` dejaba carta
 * translúcida con el slider a 0, que es lo que el rider leyó como «siempre hay transparencia».
 * El pigmento (el RGB de la carta de cada modo) no se mueve; solo el alfa, y el techo 80 deja
 * carta (el anillo, la hairline y la fila que el pulgar pulsa necesitan un cuerpo).
 */
fun panelFill(base: Color, transparency: Int = KoveState.panelTransparency.value): Color {
    val t = transparency.coerceIn(0, KovePanelAlpha.MAX)
    return base.copy(alpha = 1f - t / 100f)
}
/** The same palette for the Kove panel view tree (the ints the `Paint`/`GradientDrawable` take). */
data class KovePalInt(
    val fill: Int,
    val screen: Int,
    val ink: Int,
    val soft: Int,
    val outline: Int,
    val chipInk: Int,
    val accent: Int,
    val accentSoft: Int,
    val onAccent: Int,
    val warn: Int,
    val onWarn: Int,
    val ok: Int,
    val danger: Int,
    val onDanger: Int,
    val ring: Int,
    val paper: Int = TulipPaper.toArgb(),
)

fun kovePalInt(night: Boolean): KovePalInt {
    val p = kovePal(night)
    return KovePalInt(
        fill = p.fill.toArgb(),
        screen = p.screen.toArgb(),
        ink = p.ink.toArgb(),
        soft = p.soft.toArgb(),
        outline = p.outline.toArgb(),
        chipInk = p.chipInk.toArgb(),
        accent = p.accent.toArgb(),
        accentSoft = p.accentSoft.toArgb(),
        onAccent = p.onAccent.toArgb(),
        warn = p.warn.toArgb(),
        onWarn = p.onWarn.toArgb(),
        ok = p.ok.toArgb(),
        danger = p.danger.toArgb(),
        onDanger = p.onDanger.toArgb(),
        ring = p.ring.toArgb(),
    )
}

