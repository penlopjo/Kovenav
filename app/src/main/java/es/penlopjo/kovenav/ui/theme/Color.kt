package es.penlopjo.kovenav.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The **CartoDroid** palette. Every value here is a colour of `CRTDRD`'s
 * `app/src/main/res/values/color.xml` (`colorPrimary`, `colorPrimaryDark`, `colorAccent`,
 * `DARK_GRAY`, `DARKCYAN_SELECTED`, `SEPARATOR`, `disabled_text`, `link_color`) or of its route
 * line (`NAVIGATIONLINE_STROKE_COLOR_TOP` / `_BOTTOM` in `RendererImplAndroid`).
 *
 * The identity, in CartoDroid's own words:
 *
 * - **brown** `#977D66` is the body of the app (the bars, the FAB, the progress tints), and dark
 *   brown `#503321` is its dark half (`colorPrimaryDark`, `ITA_DARKBROWN`);
 * - **cyan** is the action: `#00BEF3` is the link and the accent, `#0099CC` is the fill a
 *   selected row gets (`DARKCYAN_SELECTED`, the background of the pager title strip);
 * - **dark gray** `#222222` is every panel, dialog, settings page and status bar, with **white**
 *   letters and the `#AAFFFFFF` hairline (`SEPARATOR`, `handle_background`);
 * - **yellow** `#FFFF00` is what CartoDroid flashes (`FLASH_COLOR #88FFFF00`) and what it draws
 *   its navigation line with, so in KoveNav it is the attention colour: the focus ring, the radar
 *   card, the `🏁` destination, the `■` stop tile.
 *
 * The corners are CartoDroid's: `rounded_background` is a 12 dp box, `rounded_top` a 16 dp sheet,
 * `handle_background` a 4 dp bar (see [KoveShape]). The cards have **no lift**: CartoDroid is flat,
 * the hairline is the edge, and a shadow is not a separator (see [KoveElev]).
 *
 * The card that floats over the map is **translucent**: CartoDroid hangs its map HUD (coordinates,
 * scale, loading) as `#7000` — 44 % black — over the map, and a card that is fully opaque hides the
 * road it is talking about.
 */

// ------------------------------------------------------- the CartoDroid identity (shared by both modes)
/** `colorPrimary` / `ITA_LIGHTBROWN`: the body of the app. */
val CartBrown = Color(0xFF977D66)
/** `colorPrimaryDark` / `ITA_DARKBROWN`: the dark half of the bar, the ink on a yellow fill. */
val CartBrownDark = Color(0xFF503321)
/** `colorAccent` / `link_color`: the action and the link, on the night card. */
val CartCyan = Color(0xFF00BEF3)
/** `DARKCYAN_SELECTED`: the fill of a selected row, the action on the day card. */
val CartCyanSelected = Color(0xFF0099CC)
/** `DARK_GRAY` (`GRAY_SELECTED`): every panel, dialog and status bar of CartoDroid. */
val CartDarkGray = Color(0xFF222222)
/** `WHITE`: the day window, the night ink, the ink of a filled cyan tile. */
val CartWhite = Color(0xFFFFFFFF)
/** `SEPARATOR` `#AAFFFFFF`: the hairline of a dark card. */
val CartSeparator = Color(0xAAFFFFFF.toInt())
/** `disabled_text` `#6E6E6E`: the secondary ink of the day card, the night trail. */
val CartDisabled = Color(0xFF6E6E6E)
/** `FLASH_COLOR` (`#88FFFF00`, the yellow a selected feature flashes with) and
 *  `NAVIGATIONLINE_STROKE_COLOR_TOP` (`#FFFFFF00`, the road): CartoDroid's attention colour,
 *  taken here in its solid form. */
val CartYellow = Color(0xFFFFFF00.toInt())

/** The **route-stop** red. CartoDroid has no red in its `color.xml` (its attention is the yellow of
 *  `FLASH_COLOR`, its action is cyan, its body is brown), so this slot is the app's own, and it is
 *  one red for the two modes: `＋` drops a stop in the ride, and the square has to read as a stop in
 *  day and in night with one pigment, because a stop that changes colour mid-ride is not the same
 *  control. The ink on it is **white** (`OnDangerRed`): a dark ink on `#C0362C` is 2,5:1, and gloves
 *  + sun + 60 km/h do not forgive a 2,5:1 glyph.
 *  The `RouteCasing` black also makes the guidance arrow legible on yellow. */
val DangerRed = Color(0xFFC0362C)
val OnDangerRed = CartWhite

/** The letters the app prints on a yellow fill: CartoDroid's dark brown, not white (white on yellow
 *  is a 1.7:1 contrast, unreadable at 60 km/h). */
val WarnInkDay = CartBrownDark
val WarnInkNight = Color(0xFF1A130F)

/** The focus ring of the handlebar: the colour the ring is drawn with on the phone and on the panel.
 *  CartoDroid flashes a selected feature with `FLASH_COLOR` `#88FFFF00` over the dark map, and
 *  KoveNav's cards are dark in both modes (see the day card), so the ring is one colour: yellow
 *  `#FFFF00`, 19.6:1 on the card. Day / night is a table slot, not two colours. */
val RingDay = CartYellow
val RingNight = CartYellow

// --------------------------------------------------------------- the day card (CartoDroid HUD)
/** CRTDRD paints its whole map HUD with `#7000` (= 47 % black) and `#EEE` letters
 *  (`activity_gmaps.xml`), and its layers dialog is `DARK_GRAY`: **the card is dark in both
 *  modes**, the day card is the translucent black over the map, the night card the opaque panel
 *  gray. A white card with dark letters is Google, not this app. */
/** The card, the pill, the tile: `#7000`, 47 % black, the map reads through it. */
val CardLight = Color(0x77000000.toInt())
/** The screen behind the cards (the menu, the pages): CRTDRD paints the root of its map screen
 *  `DARK_GRAY` (`activity_gmaps.xml`), so the page is the panel gray in both modes. With `#EEE`
 *  letters, the white hairline, cyan actions and yellow attention, the app is one dark surface by
 *  day and by night; the only thing `🌙` moves is how translucent the card over the map is. */
val ScreenLight = CartDarkGray
/** The primary ink: `#EEE`, the letters CRTDRD writes on its HUD. */
val InkDay = Color(0xFFEEEEEE)
/** The secondary ink: `#6E6E6E` is CartoDroid's `disabled_text`, and on a 47 % black card it is
 *  2.6:1, so the secondary line is the brown of the app, lightened. */
val SoftDay = Color(0xFFB7A99A)
/** The hairline: `SEPARATOR` `#AAFFFFFF`, as CartoDroid outlines a dark panel. */
val OutlineDay = CartSeparator
/** The action ink and the fill of a selected chip: `colorAccent` `#00BEF3` (6.3:1 on the dark card;
 *  `#0099CC` is 4.6:1, and the darker cyan is CRTDRD's *fill of a selected row*, not its link). */
val AccentDay = CartCyan
/** The wash a ticked chip gets: the cyan, at 20 %. */
val AccentWashDay = Color(0x3300BEF3.toInt())
/** The ink of a filled cyan tile: white on `#00BEF3` is 1.75:1, so the tile takes near-black ink. */
val OnAccentDay = Color(0xFF0B1B24)
/** The "ok / activo" ink: the brown, lightened (CartoDroid's `#977D66` is 3.3:1 on the dark card). */
val OkDay = Color(0xFFC2A98C)

/** **El papel del tulipán del roadbook** (T4.2, lote 4): los tulipanes de rally son trazo negro
 *  sobre papel blanco (el export TerraPirata / Rally Navigator 2 los lleva como PNG), y en la hoja
 *  oscura de la noche se perderían: la hoja los cuelga de este papel. El papel no cambia con el
 *  sol: un solo valor para los dos modos. */
val TulipPaper = Color(0xFFF2F2F2)

// -------------------------------------------------------------- the night card (CartoDroid dark)
/** The card: `DARK_GRAY` at 80 %, the panel colour CartoDroid paints its dialogs, settings and
 *  About pages with, made translucent so the map stays under it. */
val CardNight = Color(0xCC222222.toInt())
/** The screen behind the cards: the black of CartoDroid's drawer (`#000`), lifted one step. */
val ScreenNight = Color(0xFF101010)
/** The ink: `WHITE` (CartoDroid's white letters on every dark panel). */
val InkNight = CartWhite
/** The secondary ink: brown at 70 % — `#6E6E6E` is CartoDroid's disabled gray, and on `#222222` it
 *  is 2.9:1, so a secondary line is written in the brown of the app, lightened. */
val SoftNight = Color(0xFFB7A99A)
/** The hairline: `SEPARATOR` `#AAFFFFFF`, exactly as CartoDroid outlines a dark panel. */
val OutlineNight = CartSeparator
/** The action ink: `#00BEF3` (6.3:1 on `#222222`, the `link_color` of CartoDroid). */
val AccentNight = CartCyan
/** The wash a ticked chip gets: the cyan, at 20 %. */
val AccentWashNight = Color(0x3300BEF3.toInt())
/** The ink of a filled cyan tile: white on `#00BEF3` is 1.75:1, so the tile takes near-black ink. */
val OnAccentNight = Color(0xFF0B1B24)
/** The "ok / activo" ink: the brown, lightened for a dark card. */
val OkNight = Color(0xFFC2A98C)

// ------------------------------------------------------------------ the route line (CartoDroid)
/** `NAVIGATIONLINE_STROKE_COLOR_TOP` `#FFFFFF00`, 8 dp: the road CartoDroid draws. It is yellow,
 *  not Google blue, and the casing is the black of `NAVIGATIONLINE_STROKE_COLOR_BOTTOM` (14 dp),
 *  so the line reads on a white road map and on a night map with one pair of numbers.
 *  The same black is used for guidance arrows on yellow. */
val RouteYellow = CartYellow
val RouteCasing = Color(0xFF000000)
val GuidanceArrowInk = RouteCasing
/** The road the rider has already driven: `disabled_text` `#6E6E6E`, the gray CartoDroid
 *  writes a disabled row with. It is one gray in both modes: the trail is the road that is
 *  behind the rider, and a trail that changes colour mid-ride is not a trail.
 *  `TrailBrown` is `colorPrimary`, the brown of the app, kept for a trail drawn on the panel. */
val TrailBrown = CartBrown
val TrailGray = CartDisabled

/** The gray of a radar camera the rider is **not** driving towards: CartoDroid's `disabled_text`
 *  (`#6E6E6E`) lightened, because a disabled gray on a night map is 2.9:1 against the panel and a
 *  pin the rider has to spare a glance for has to be seen. The pin that faces the rider keeps the
 *  yellow of the road, so the two grays say "on my way" / "not on my way". */
val RadarPale = Color(0xFFB4B4B4)
/** The outline a pin is drawn with over the map: the casing black of `NAVIGATIONLINE_STROKE_COLOR_BOTTOM`
 *  at 25 %, so the pin edge does not compete with the road it sits on. */
val PinShadow = Color(0x40000000)

/** The POI letters of the route line: the rider asked for a blue that reads on the night map and
 *  the 47 % black card in both modes. CartoDroid has no blue token (its action is cyan), so the
 *  blue is the app's own, one value in both modes: the label is a POI of the corridor, and a POI
 *  that changes colour mid-ride is not a POI. */
val PoiBlue = Color(0xFF5BB8FF)

/** The rider's blue dot on the painted frame: the same Google Maps blue the live map draws (the awake
 *  TFT shows the SDK's own dot, so the asleep panel has to draw the same colour to look like the same
 *  screen). CartoDroid has no blue token (its action is cyan), so this is the app's one blue, one value
 *  in both modes. */
val GoogleBlue = Color(0xFF4285F4)

/** El halo de precisión del punto del rider: el mismo `GoogleBlue` con el alpha del halo que pinta
 *  `TftRoutePaint` (38/255), una sola vez en la tabla (norma dura 1): la TFT y la carta OSM del
 *  móvil pintan al rider con los mismos colores, así que el halo nace aquí y no en cada capa. */
val RiderHalo = Color(0x264285F4)
