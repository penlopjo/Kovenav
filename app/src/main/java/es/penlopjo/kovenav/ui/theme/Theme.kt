package es.penlopjo.kovenav.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.ui.LocalKoveNight

/**
 * The Material theme of the app, built from **the same table** the hand-built cards use
 * ([KoveDesign]): the palette, the shapes and the letters of `MaterialTheme` are the tokens
 * `koveCard()`, `KoveSectionCard` and the Kove panel read, so the Compose half and the Material
 * half cannot drift.
 *
 * - `darkTheme` follows `KoveState.nightMode` (the `🌙` switch of the layers panel), because the map
 *   is the app: the rider puts the map in night mode on the bike, and the menu, the cards and the
 *   Kove panel have to go with it. With the system flag, a phone in system dark mode made the menu
 *   dark while the map overlay was white, so one rider on one ride read two palettes;
 * - `shapes` and `typography` come from the same token table the hand-built cards use
 *   ([KoveDesign]), so a Material `Button`/`Card`/`TextField` of the menu and a card of the map
 *   screen carry the same radius and the same letters.
 *
 * Dynamic colour is off on purpose: a phone with a red wallpaper theme would make the search pill
 * and the route chips red, which no rider expects from a maps app, and CartoDroid has always been
 * the same brown, cyan and yellow on every phone.
 *
 * The scheme is the palette of the night flag (`kovePal`), so the status bar, a Material `Button`
 * and the painted phone card read one table. `surfaceColorAtElevation` returns the surface:
 * CartoDroid is flat, and a tonal lift on a card is a Google habit this app does not have.
 */
private fun koveScheme(night: Boolean) = kovePal(night).let { pal ->
    (if (night) Material3NightBase else Material3DayBase).copy(
        primary = pal.accent,
        onPrimary = pal.onAccent,
        primaryContainer = pal.accentSoft,
        onPrimaryContainer = pal.accent,
        secondary = pal.accent,
        onSecondary = pal.onAccent,
        secondaryContainer = pal.accentSoft,
        onSecondaryContainer = pal.accent,
        tertiary = pal.ok,
        onTertiary = pal.onAccent,
        tertiaryContainer = pal.accentSoft,
        onTertiaryContainer = pal.accent,
        error = pal.warn,
        onError = pal.onWarn,
        errorContainer = pal.accentSoft,
        onErrorContainer = pal.ink,
        background = pal.screen,
        onBackground = pal.ink,
        surface = pal.fill,
        onSurface = pal.ink,
        surfaceVariant = pal.fill,
        onSurfaceVariant = pal.soft,
        outline = pal.outline,
        outlineVariant = pal.outline,
        surfaceTint = pal.accent,
        // The Material 1.2 container set is not named by the app, and the base of the day mode is
        // the light scheme, so a `Switch`/`TextField` of Ajustes would land as a light gray chip
        // inside the dark card. The containers are the card and the page: CartoDroid is flat, so
        // there is no tonal ladder, and the containers do not drift from the painted cards.
        surfaceContainer = pal.fill,
        surfaceContainerLow = pal.screen,
        surfaceContainerLowest = pal.screen,
        surfaceContainerHigh = pal.fill,
        surfaceContainerHighest = pal.fill,
        surfaceDim = pal.screen,
        surfaceBright = pal.fill,
        inverseSurface = pal.screen,
        inverseOnSurface = pal.ink,
        inversePrimary = pal.accent,
    )
}

/** The two Material bases the scheme is copied from: the tokens the app does not name
 *  (the container set of a `SegmentedButton`, the scrim) come from here. */
private val Material3DayBase = lightColorScheme()
private val Material3NightBase = darkColorScheme()

/** The Material shapes, from the same table the cards and the tiles use. */
private val KoveShapes = Shapes(
    extraSmall = RoundedCornerShape(KoveShape.PHOTO.dp),
    small = RoundedCornerShape(KoveShape.ACTION.dp),
    medium = RoundedCornerShape(KoveShape.CARD.dp),
    large = RoundedCornerShape(KoveShape.PANEL.dp),
    extraLarge = RoundedCornerShape(KoveShape.PILL.dp),
)

/** The Material letters are [Typography] (the `Type.kt` of the app), built from the same
 *  [KoveType] the hand-built cards use, so a Material `Card` title and a card of the map
 *  screen carry the same letters. CartoDroid is flat: a Material `Card` keeps its 1 dp tonal
 *  lift, which the app's own cards pay with `KoveElev` = 0 (see [KoveElev]). */

@Composable
fun KoveNavTheme(
    /** The app's night flag drives the theme. The system flag is only the fallback for a screen
     *  that does not exist in this app (there is none), so the default reads `KoveState`.
     *  A caller that passes `darkTheme` explicitly is respected. */
    darkTheme: Boolean = KoveState.nightMode.collectAsState().value,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            // CartoDroid paints its status bar in the dark gray of `panelBack`, with white
            // letters: the bar is the same surface as the panel behind it, and it never flips
            // to the white-with-black-letters look the light theme gives by default.
            window.statusBarColor = CartDarkGray.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
        }
    }
    CompositionLocalProvider(
        LocalKoveNight provides darkTheme,
        // Material's default content colour **is black**, and `MaterialTheme` does not provide it
        // (`Scaffold`/`Surface` do, and this app has neither: its cards are the hand-built
        // `koveCard`, painted with `pal.fill`). So every `Text` of the Ajustes / Conexión / Tracks
        // forms that writes no colour landed in black, and by night the card it sits on is
        // `#CC222222` and the page is `#121212` — black letters on a black panel, which is the
        // symptom the rider reads. One local at the root of the screen gives the palette ink to
        // every widget that has no colour of its own, and the scheme's `onSurface`/`onBackground`
        // (`Theme.kt` copies them from the same palette) stay what the Material widgets ask for.
        LocalContentColor provides kovePal(darkTheme).ink,
    ) {
        MaterialTheme(
            colorScheme = koveScheme(darkTheme),
            typography = Typography,
            shapes = KoveShapes,
            content = content,
        )
    }
}
