package es.penlopjo.kovenav.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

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
 * The scale is Google Maps' own: the cards are the white card with a hairline outline and a soft
 * shadow, the chips are stadium pills, the map buttons are 44 dp squares, the ink is Google's
 * dark gray, the secondary line is Google's mid gray, and one blue `#1A73E8` for every action.
 */

// ------------------------------------------------------------------ the shape scale (dp)
object KoveShape {
    /** The search pill (a 52 dp pill is a 26 dp radius = half its height). */
    const val PILL = 26f
    /** Every card: the result rows, the route card, the radar card, the progress strip, the
     *  layers panel, the routes panel, the menu sections, the menu tiles. One card radius for
     *  the whole app: the rider learns one shape, not four. */
    const val CARD = 16f
    /** The panel that floats over the map (Material `shapes.large` reads it too). */
    const val PANEL = 20f
    /** The square map tiles (the right column, the four switch tiles of the layers panel). */
    const val TILE = 12f
    /** Stadium chips: a radius bigger than half the height is the Google Maps chip. */
    const val CHIP = 999f
    /** The row action tiles (`＋` `🏁`) inside a result card. */
    const val ACTION = 10f
    /** The place photo square. */
    const val PHOTO = 10f
    /** The fields and the buttons of the menu (Material `shapes.small`). */
    const val FIELD = 12f
    /** The progress bar line. */
    const val BAR = 3f
}

// ------------------------------------------------------------------ the spacing scale (dp)
object KoveSpace {
    const val XS = 4f
    const val SM = 8f
    /** The rider's margin: every card, every panel and the pill hangs 12 dp inside the safe area. */
    const val MD = 12f
    const val LG = 16f
    /** The inner padding of a card, and the gap of its rows. */
    const val PAD = 12f
    const val GAP = 10f
    /** The vertical padding of a card row. */
    const val ROW_V = 10f
}

// ------------------------------------------------------------------ strokes and elevation (dp)
object KoveStroke {
    /** The hairline a Google card carries (the panel reads it as a `setStroke` of 1 dp). */
    const val HAIR = 1f
    /** The outline of a card that carries an accent (the radar card is red, the strip is blue). */
    const val ACCENT = 1.5f
    /** The QXS-001 focus ring. */
    const val RING = 3f
    const val NONE = 0f
    /** The route line, as Google Maps draws it: the blue over its casing, the gray trail the rider
     *  left behind. The phone `GoogleMap` polyline and the painted frame of the bike screen pay the
     *  **same** numbers: a road that is 11 dp on the phone and 22 px on the bike is the same road read
     *  at two sizes, and a route that is thinner on one screen is the route the rider trusts less. */
    const val ROUTE = 11f
    const val ROUTE_CASING = 22f
    const val TRAIL = 8f
}

object KoveElev {
    /** A tile: it sits on the map, so a small lift is enough. */
    const val TILE = 2f
    /** A card. */
    const val CARD = 3f
    /** A panel that floats over the map (Google's layers card). */
    const val PANEL = 6f
    /** The search pill. */
    const val PILL = 4f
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
    /** The speed circle inside the radar card, in dp. */
    const val LIMIT_CIRCLE = 42f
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
    /** The block of the remark card. */
    const val REMARK = 110f
}

// ------------------------------------------------------------------ the type scale (sp)
/** The letters of the app, as `Float` sp. Compose takes `KoveSp.CARD.sp`, the panel canvas takes
 *  `skin.sp(KoveSp.CARD)`, so a row reads the same on the phone and on the bike screen. */
object KoveSp {
    /** The title of a screen (the menu header). */
    const val TITLE = 20f
    /** The head of a card section, and the head of a panel. */
    const val SECTION = 15f
    /** The title of a card, and the title of a result row (the place name). */
    const val CARD = 15f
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
        letterSpacing = 0.1.sp,
    )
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
    val blue: Color,
    val blueSoft: Color,
    val red: Color,
    val green: Color,
    /** The ink that sits on a filled blue tile. */
    val onBlue: Color,
    /** The shadow of a card (the same black on both modes, so the lift reads the same). */
    val shadow: Color = Color(0x33000000),
)

fun kovePal(night: Boolean) = KovePal(
    fill = if (night) PillDark else PillLight,
    screen = if (night) SurfaceDark else SurfaceLight,
    ink = if (night) OnSurfaceDark else OnSurfaceLight,
    soft = if (night) SubtleDark else SubtleLight,
    outline = if (night) OutlineDark else OutlineLight,
    chipInk = if (night) OnSurfaceDark else ChipGrayDark,
    blue = GoogleBlue,
    blueSoft = GoogleBlueSoft,
    red = GoogleRed,
    green = GoogleGreen,
    onBlue = Color(0xFFFFFFFF),
)

/** The same palette for the Kove panel view tree (the ints the `Paint`/`GradientDrawable` take). */
data class KovePalInt(
    val fill: Int,
    val screen: Int,
    val ink: Int,
    val soft: Int,
    val outline: Int,
    val chipInk: Int,
    val blue: Int,
    val blueSoft: Int,
    val red: Int,
    val green: Int,
    val onBlue: Int,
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
        blue = p.blue.toArgb(),
        blueSoft = p.blueSoft.toArgb(),
        red = p.red.toArgb(),
        green = p.green.toArgb(),
        onBlue = p.onBlue.toArgb(),
    )
}


