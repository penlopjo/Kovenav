package es.penlopjo.kovenav.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The Google Maps palette the rider recognises: Google blue for actions, the route
 * line in Google blue with a light casing, the chip gray of the layer buttons, the
 * white pill of the search box, and the dark surfaces of Google Maps' night mode.
 *
 * These replace the Material3 dynamic colours (the purple that made the app look
 * generic): the map UI is blue/gray, so every control uses the same palette the map
 * itself draws with, on both the phone and the TFT panel.
 */
val GoogleBlue = Color(0xFF1A73E8)
val GoogleBlueLight = Color(0xFF4285F4)
val GoogleBlueSoft = Color(0xFFE9F2FF)
val GoogleGreen = Color(0xFF34A853)
val GoogleRed = Color(0xFFEA4335)
val GoogleYellow = Color(0xFFFBBC04)

/** Route line on the map: Google blue over a light casing (the Google Maps look). */
val RouteBlue = Color(0xFF4285F4)
val RouteCasingLight = Color(0xFFFFFFFF)
val RouteCasingDark = Color(0xFF5F6368)

/** Layer chips, the search pill and the cards: Google's chip gray and white. */
val ChipGrayLight = Color(0xFFE8EAED)
val ChipGrayDark = Color(0xFF3C4043)
val PillLight = Color(0xFFFFFFFF)
val PillDark = Color(0xFF303134)
val SurfaceLight = Color(0xFFFFFFFF)
val SurfaceTintLight = Color(0xFFF1F3F4)
val SurfaceDark = Color(0xFF202124)
val SurfaceDarkAlt = Color(0xFF303134)
val OnSurfaceLight = Color(0xFF202124)
val OnSurfaceDark = Color(0xFFE8EAED)
val SubtleLight = Color(0xFF5F6368)
val SubtleDark = Color(0xFFBDC1C6)

/** The hairline a Google card carries: Google's `#DADCE0` in the day card, the mid gray of the
 *  night card. It is **not** the secondary ink: a 1 dp line drawn in `#5F6368` on a white card is
 *  a gray band, not an outline, and the cards read as heavy boxes. */
val OutlineLight = Color(0xFFDADCE0)
val OutlineDark = Color(0xFF5F6368)
/** The blue line that marks the selected chip (Google's `#1A73E8` outline). */
val ChipSelectedOutline = GoogleBlue

/** The gray Google Maps leaves for the road already driven (light map / night map). */
val TrailGrayLight = Color(0xFFBDC1C6)
val TrailGrayDark = Color(0xFF5F6368)

/** Kept for the legacy dynamic-colour fallback on pre-Android 12 phones. */
val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)

val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)
