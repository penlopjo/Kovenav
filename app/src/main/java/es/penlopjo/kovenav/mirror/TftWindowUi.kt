package es.penlopjo.kovenav.mirror

import androidx.compose.ui.graphics.toArgb
import com.google.android.libraries.navigation.SpeedometerUiOptions
import com.google.android.libraries.navigation.StylingOptions
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.ui.theme.CartBrownDark
import es.penlopjo.kovenav.ui.theme.CartYellow
import es.penlopjo.kovenav.ui.theme.GuidanceArrowInk
import es.penlopjo.kovenav.ui.theme.RouteYellow
import es.penlopjo.kovenav.ui.theme.TrailBrown
import es.penlopjo.kovenav.ui.theme.kovePalInt

/**
 * The SDK panel UI surface of [TftWindow], split out of `TftWindow.kt` (hard rule 9: one
 * surface per file). The window lifecycle, the map setup and the ring controls stay in
 * `TftWindow.kt`; this file owns **how the SDK paints the panel** — theme colours, which
 * cards show and the speedometer. It is an extension so `navStep` and `navigationView`
 * stay `internal` in `TftWindow.kt` and this surface can drive them.
 */

/**
 * The Kove panel's Google Maps shape, decided for the Kove 800X HUD:
 *
 * - the SDK paints its turn and arrival cards inside the configured visible area;
 * - the **speedometer + speed limit** are on: those are the two things a rider
 *   wants on a bike screen, and they sit in the corners, away from the Kove HUD;
 * - the app's own guidance cards are reserved for the painted path;
 * - the recenter button is off: the TFT is not a touch screen the rider can use
 *   with gloves, the handlebar keys move the camera;
 * - the theme colour is CartoDroid's yellow road line, so the SDK cards match the phone
 *   screen and the painted route.
 *
 * Every call is guarded: the SDK throws `ApiIllegalStateException` from its state
 * machine, which on a bike (no PC) means a black panel and a dead process.
 *
 * **Physical test required**: these cards land on the streamed panel, so they have
 * to be checked against the real TFT for overlap with the Kove HUD strips.
 */
internal fun TftWindow.configureUi() {
    navStep("styling") {
        // The strip is painted with the CartoDroid palette: the yellow line of the route
        // (`RouteYellow`, the `NAVIGATIONLINE_STROKE_COLOR_TOP` CRTDRD paints its navigation
        // line with) as primary, and the brown of `colorPrimary` as secondary, so the
        // SDK strip matches the painted route on the overlay and the card on the phone.
        val yellow = RouteYellow.toArgb()
        val brown = TrailBrown.toArgb()
        navigationView.setStylingOptions(
            StylingOptions()
                .primaryDayModeThemeColor(yellow)
                .primaryNightModeThemeColor(yellow)
                .secondaryDayModeThemeColor(brown)
                .secondaryNightModeThemeColor(brown)
                .headerInstructionsTextColor(GuidanceArrowInk.toArgb())
                .headerDistanceValueTextColor(GuidanceArrowInk.toArgb())
                .headerDistanceUnitsTextColor(GuidanceArrowInk.toArgb()),
        )
    }
    navStep("navUi") { navigationView.setNavigationUiEnabled(true) }
    navStep("header") { navigationView.setHeaderEnabled(true) }
    navStep("speedometer") { navigationView.setSpeedometerEnabled(true) }
    navStep("speedLimit") { navigationView.setSpeedLimitIconEnabled(true) }
    // Same as the phone: the SDK bar is asked off, and measured on the phone it stays in
    // the footer (the SDK owns it, `StylingOptions` has no knob for it). The marked bar
    // the rider reads is the app's strip (see `TftPanelRender`).
    navStep("tripProgress") { navigationView.setTripProgressBarEnabled(false) }
    navStep("etaCard") { navigationView.setEtaCardEnabled(true) }
    navStep("recenter") { navigationView.setRecenterButtonEnabled(false) }
    navStep("reportIncident") { navigationView.setReportIncidentButtonEnabled(false) }
    // The speedometer, same colours as the phone: the card of the palette (`pal.fill` with
    // `pal.ink`) so `🌙` moves it with the cards, and CartoDroid's yellow `#FFFF00` with the
    // dark brown of `colorPrimaryDark` when over the limit.
    // Parameter order: bg day/minor, bg night/minor, text day/minor, text
    // night/minor, then the same four for the over-limit severity.
    navStep("speedometerStyle") {
        val pal = kovePalInt(KoveState.nightMode.value)
        navigationView.setSpeedometerUiOptions(
            SpeedometerUiOptions(
                pal.fill, // day, normal: the day card (47 % black over the map)
                pal.fill, // night, normal: the panel gray of CartoDroid
                pal.ink, // day, normal: `#EEE`, the HUD letters of CRTDRD
                pal.ink, // night, normal: white
                CartYellow.toArgb(), // day, over limit: the attention yellow
                CartYellow.toArgb(), // night, over limit: the same yellow
                CartBrownDark.toArgb(), // day, over limit: `colorPrimaryDark` on yellow
                CartBrownDark.toArgb(), // night, over limit: the same pair
            ),
        )
    }
}