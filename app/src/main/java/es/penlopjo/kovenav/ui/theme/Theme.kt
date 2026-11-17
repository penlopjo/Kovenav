package es.penlopjo.kovenav.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import es.penlopjo.kovenav.core.KoveState

/**
 * The Google Maps palette, not the Material3 dynamic purple, and the **app's** night flag, not the
 * system's.
 *
 * Two decisions, both of them homogeneity:
 *
 * - `darkTheme` follows `KoveState.nightMode` (the `🌙` switch of the layers panel), because the map
 *   is the app: the rider puts the map in night mode on the bike, and the menu, the cards and the
 *   Kove panel have to go with it. With the system flag, a phone in system dark mode made the menu
 *   dark while the map overlay was white (`PillLight`), so one rider on one ride read two palettes;
 * - `shapes` and `typography` come from the same token table the hand-built cards use
 *   ([KoveDesign]), so a Material `Button`/`Card`/`TextField` of the menu and a card of the map
 *   screen carry the same radius and the same letters.
 *
 * Dynamic colour is off on purpose: a phone with a red wallpaper theme would make the search pill
 * and the route chips red, which no rider expects from a maps app.
 */
private val ColorWhite = Color(0xFFFFFFFF)

private val LightMaps = lightColorScheme(
    primary = GoogleBlue,
    onPrimary = ColorWhite,
    primaryContainer = GoogleBlueSoft,
    onPrimaryContainer = GoogleBlue,
    secondary = GoogleBlueLight,
    onSecondary = ColorWhite,
    tertiary = GoogleGreen,
    onTertiary = ColorWhite,
    error = GoogleRed,
    onError = ColorWhite,
    background = SurfaceLight,
    onBackground = OnSurfaceLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = ChipGrayLight,
    onSurfaceVariant = SubtleLight,
    outline = OutlineLight,
    outlineVariant = OutlineLight,
    surfaceTint = GoogleBlue,
    inverseSurface = SurfaceDarkAlt,
    inverseOnSurface = OnSurfaceDark,
)

private val DarkMaps = darkColorScheme(
    primary = GoogleBlueLight,
    onPrimary = ColorWhite,
    primaryContainer = SurfaceDarkAlt,
    onPrimaryContainer = GoogleBlueLight,
    secondary = GoogleBlueLight,
    onSecondary = ColorWhite,
    tertiary = GoogleGreen,
    onTertiary = ColorWhite,
    error = GoogleRed,
    onError = ColorWhite,
    background = SurfaceDark,
    onBackground = OnSurfaceDark,
    surface = SurfaceDarkAlt,
    onSurface = OnSurfaceDark,
    surfaceVariant = ChipGrayDark,
    onSurfaceVariant = SubtleDark,
    outline = OutlineDark,
    outlineVariant = OutlineDark,
    surfaceTint = GoogleBlueLight,
    inverseSurface = SurfaceLight,
    inverseOnSurface = OnSurfaceLight,
)

/** The Material shapes, from the same table the cards and the tiles use. */
private val KoveShapes = Shapes(
    extraSmall = RoundedCornerShape(KoveShape.ACTION.dp),
    small = RoundedCornerShape(KoveShape.FIELD.dp),
    medium = RoundedCornerShape(KoveShape.CARD.dp),
    large = RoundedCornerShape(KoveShape.PANEL.dp),
    extraLarge = RoundedCornerShape(KoveShape.PILL.dp),
)

/** `KoveShape.PANEL` is the panel radius; it lives here because Material needs a `Shape`. */

@Composable
fun KoveNavTheme(
    /** The app's night flag drives the theme. The system flag is only the fallback for a screen
     *  that does not exist in this app (there is none), so the default reads `KoveState`.
     *  A caller that passes `darkTheme` explicitly is respected. */
    darkTheme: Boolean = KoveState.nightMode.collectAsState().value,
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkMaps else LightMaps,
        typography = Typography,
        shapes = KoveShapes,
        content = content,
    )
}
