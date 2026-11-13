package es.penlopjo.kovenav.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

/**
 * The Google Maps palette, not the Material3 dynamic purple. Google Maps is blue and
 * gray: actions blue `#1A73E8`, route blue `#4285F4`, chips `#E8EAED`, white pills,
 * night surfaces `#202124`. Using the same colours as the map itself is what makes
 * the phone UI read as "Google Maps" next to the map.
 *
 * Dynamic colour is off on purpose: a phone with a red wallpaper theme would make the
 * search pill and the route chips red, which no rider expects from a maps app.
 */
private val ColorWhite = androidx.compose.ui.graphics.Color(0xFFFFFFFF)

private val LightMaps = lightColorScheme(
    primary = GoogleBlue,
    onPrimary = ColorWhite,
    secondary = GoogleBlueLight,
    tertiary = GoogleGreen,
    error = GoogleRed,
    background = SurfaceTintLight,
    surface = SurfaceLight,
    surfaceVariant = ChipGrayLight,
    onSurface = OnSurfaceLight,
    onSurfaceVariant = SubtleLight,
    outline = SubtleLight,
)

private val DarkMaps = darkColorScheme(
    primary = GoogleBlueLight,
    onPrimary = ColorWhite,
    secondary = GoogleBlueLight,
    tertiary = GoogleGreen,
    error = GoogleRed,
    background = SurfaceDark,
    surface = SurfaceDarkAlt,
    surfaceVariant = ChipGrayDark,
    onSurface = OnSurfaceDark,
    onSurfaceVariant = SubtleDark,
    outline = SubtleDark,
)

@Composable
fun KoveNavTheme(
    darkTheme: Boolean = androidx.compose.foundation.isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkMaps else LightMaps,
        typography = Typography,
        content = content,
    )
}
