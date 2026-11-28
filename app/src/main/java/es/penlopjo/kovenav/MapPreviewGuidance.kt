package es.penlopjo.kovenav

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.location.Geocoder
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.preference.PreferenceManager
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapsInitializer
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.FollowMyLocationOptions
import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.navigation.ForceNightMode
import com.google.android.libraries.navigation.NavigationView
import com.google.android.libraries.navigation.RoadSnappedLocationProvider
import com.google.android.libraries.navigation.SpeedometerUiOptions
import com.google.android.libraries.navigation.StylingOptions
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.escapePanels
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RadarWatch
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.mirror.MapRouteOverlay
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.nav.OsmRouter
import es.penlopjo.kovenav.ui.PhoneMapScreen
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.RemoteUiScreen
import es.penlopjo.kovenav.ui.coordPin
import es.penlopjo.kovenav.ui.isManualPin
import androidx.compose.ui.graphics.toArgb
import es.penlopjo.kovenav.ui.theme.KoveNavTheme
import es.penlopjo.kovenav.ui.theme.CartBrownDark
import es.penlopjo.kovenav.ui.theme.CartYellow
import es.penlopjo.kovenav.ui.theme.TrailBrown
import es.penlopjo.kovenav.ui.theme.kovePal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * **El estilo de la guía y la pantalla despierta, solos.** Sale de `MapPreviewActivity.kt` por la regla dura
 * 9 de AGENTS.md, y por la norma dura 7: el SDK no expone mando para su carta de giros, su footer ni su
 * tema, así que la app fuerza el modo noche y el estilo; el flag de pantalla despierta es la regla que
 * mantiene viva la TFT con el teléfono en el bolsillo.
 */
/**
 * The one rule that keeps the TFT map alive in the pocket: the window flag that keeps the
 * phone screen awake, applied while the mirror is running. The virtual display follows the
 * state of the phone screen, so an off phone screen means `pantalla TFT OFF` and a black bike
 * screen even when `vídeo=true`; the rider asked for the phone closed, and the answer is that
 * the phone screen stays on while the TFT is mirrored, not that the display is forced.
 */
/**
 * The guidance UI of the SDK (turn card, route line, speedometer, trip bar) painted with
 * the CRTDRD palette: the **yellow** line of the route over the map with the **brown**
 * secondary (CRTDRD paints its navigation line `#FFFFFF00`), the card letters of the
 * palette (`pal.ink` / `pal.soft`) and CartoDroid's cyan `#00BEF3` for the maneuver icons.
 * The SDK style is **imperative** (a `StylingOptions` object applied once), so it is
 * re-applied when `🌙` flips: the inks of the card move with the mode.
 *
 * **Physical test required**: the SDK cards land on the map, so the tint has to be seen
 * riding (the route yellow at speed, the letters of the header against the card).
 */
internal fun MapPreviewActivity.applyGuidanceStyle() {
    val nv = navView ?: return
    val pal = kovePal(KoveState.nightMode.value)
    val yellow = CartYellow.toArgb()
    val brown = TrailBrown.toArgb()
    // Measured on the phone: `primaryNightModeThemeColor` tints the guidance card
    // **in both modes**, so the card is CRTDRD's flash yellow at day and at night. The
    // letters that read on yellow are the dark brown of `colorPrimaryDark` (10.6:1) — the
    // app's `pal.ink` (white at night) measured 1.7:1 on the yellow card, so the header
    // ink is brown in both modes. The inks of the card of the palette are for the cards
    // the app paints, not for the card the SDK paints with its theme color.
    val inkOnYellow = CartBrownDark.toArgb()
    val inkIcons = CartBrownDark.toArgb()
    // `🌙` **forces** the SDK's night mode, so the card of the SDK follows the app's
    // night flag: the card of day is painted with the theme color (yellow) and needs
    // dark brown letters, the card of night is dark and needs white. Left in AUTO, the
    // SDK card follows the time of the place, and the app's `🌙` would paint letters
    // that do not match the card the rider is looking at.
    navStep("forceNight") {
        nv.setForceNightMode(if (KoveState.nightMode.value) ForceNightMode.FORCE_NIGHT else ForceNightMode.FORCE_DAY)
    }
    navStep("styling") {
        nv.setStylingOptions(
            StylingOptions()
                .primaryDayModeThemeColor(yellow)
                .primaryNightModeThemeColor(yellow)
                .secondaryDayModeThemeColor(brown)
                .secondaryNightModeThemeColor(brown)
                // The SDK paints the guidance header **with the theme color**, so in day mode
                // the card is the attention yellow of CRTDRD: the letters must be the dark
                // brown of `colorPrimaryDark` (10.6:1 on yellow; white on yellow is 1.7:1,
                // and white letters are the SDK's default). In night mode the card is the dark
                // panel with the yellow accent, so the letters are the card ink of the palette.
                .headerInstructionsTextColor(inkOnYellow)
                .headerDistanceValueTextColor(inkOnYellow)
                .headerDistanceUnitsTextColor(inkOnYellow)
                .headerNextStepTextColor(inkOnYellow)
                // The maneuver arrow: brown on the yellow card of day, CartoDroid cyan on the
                // dark card of night (the cyan is the accent of CRTDRD on dark panels).
                .headerLargeManeuverIconColor(inkIcons)
                .headerSmallManeuverIconColor(inkIcons)
                .headerGuidanceRecommendedLaneColor(inkIcons),
        )
    }
    // The speedometer, painted as CartoDroid paints its HUD (`activity_gmaps.xml`: `#7000`
    // panels with `#EEE` letters, `FLASH_COLOR` yellow for what must be seen). The normal
    // plate is the card of the palette (`pal.fill` / `pal.ink`), so `🌙` moves it with the
    // cards. Over the limit the plate is CartoDroid's yellow `#FFFF00` in both modes with the
    // dark brown letters of `colorPrimaryDark`: the SDK gives white digits on a red pill, and
    // white on yellow is 1.7:1 — the over-limit number is the one the rider must read at a
    // glance (`WarnInkDay`). The parameter order is: bg day/minor, bg night/minor, text
    // day/minor, text night/minor, then the same four for the over-limit (major) severity.
    navStep("speedometerStyle") {
        nv.setSpeedometerUiOptions(
            SpeedometerUiOptions(
                pal.fill.toArgb(), // day, normal: the day card (47 % black over the map)
                pal.fill.toArgb(), // night, normal: the panel gray of CartoDroid
                pal.ink.toArgb(), // day, normal: `#EEE`, the HUD letters of CRTDRD
                pal.ink.toArgb(), // night, normal: white
                CartYellow.toArgb(), // day, over limit: the attention yellow
                CartYellow.toArgb(), // night, over limit: the same yellow
                CartBrownDark.toArgb(), // day, over limit: `colorPrimaryDark` on yellow
                CartBrownDark.toArgb(), // night, over limit: the same pair
            ),
        )
    }
}

internal fun MapPreviewActivity.applyKeepScreenOn(on: Boolean) {
    if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
}
