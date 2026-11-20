package es.penlopjo.kovenav.ui
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.RadarAhead
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.ProgressMark
import es.penlopjo.kovenav.core.RouteProgress
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoutingFlags
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.GuidanceArrow
import es.penlopjo.kovenav.core.TbtInfo
import es.penlopjo.kovenav.kove.KoveProtocol
import es.penlopjo.kovenav.ui.theme.CardNight
import es.penlopjo.kovenav.ui.theme.CardLight
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.ui.theme.KoveElev
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.ui.theme.KoveSize

/**
 * The speed-camera card, in CartoDroid's own attention colour: the limit painted in
 * `#FFFF00` (the solid form of `FLASH_COLOR` `#88FFFF00`, the yellow CRTDRD flashes a selected
 * feature with), the
 * metres of route left to the camera, and the OSM label (the road and the km the
 * mapper wrote, e.g. `A-6 Km 171.09 DIR Coruña`).
 *
 * The card is what the rider sees **while guiding**: the 1 Hz radar watch projects the
 * road-snapped position on the route, so `metros` is metres **of route**, not as the
 * crow flies. Mirrored to the TFT with the rest of the phone screen, since the Kove HUD
 * JSON has no radar fields.
 */
@Composable
internal fun RadarCard(ahead: RadarAhead, night: Boolean, guiding: Boolean) {
    val meters = if (ahead.meters < 950) "${ahead.meters} m" else "%.1f km".format(ahead.meters / 1000.0)
    val pal = kovePalNow()
    // The card is the **card** language (radius, hairline); the alarm state is the
    // accent border, so the yellow border and the yellow circle are the only two accents.
    Row(
        modifier = Modifier
            .width(230.dp)
            .koveSurface(
                radius = KoveShape.CARD,
                elev = KoveElev.CARD,
                stroke = KoveStroke.ACCENT,
                accent = pal.warn,
                fill = pal.fill,
            )
            .padding(KoveSpace.ROW_V.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
    ) {
        // The limit circle, in CartoDroid's yellow. The letters go in the dark brown of
        // `colorPrimaryDark`: white on `#FFFF00` is 1.7:1, and a limit the rider cannot read at
        // 60 km/h is not a limit.
        Box(
            modifier = Modifier
                .size(42.dp)
                .background(pal.warn, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                ahead.limitKmh?.toString() ?: "📷",
                style = KoveType.cardTitle,
                color = pal.onWarn,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text("Radar · $meters", style = KoveType.cardTitle)
            if (ahead.label.isNotBlank()) {
                Text(ahead.label, style = KoveType.meta, maxLines = 2, color = pal.soft)
            }
            // The warning is not a decorative tag: a camera that looks the other way is
            // not a risk on this ride, so the rider must see why it is not being announced.
            Text(
                if (guiding) "aviso activo" else "lista de la ruta",
                style = KoveType.caption,
                color = pal.warn,
            )
        }
    }
}

/**
 * The phone turn card: the maneuver, the metres to the maneuver, the kilometres left, and the
 * red square that stops the guidance. The SDK card is the SDK's own UI and is not ours to mark up
 * (`StylingOptions` only tints it); this card is the app card for the same guided ride, so the
 * rider sees the next step even when the SDK card is not on the phone map, and `■` is painted on
 * the card itself, not only in the right column.
 *
 * The card uses the same TBT payload as the Kove HUD: `guidanceText` is the router instruction
 * when OSM is guiding, `maneuverIcon` is the Google maneuver bitmap when the SDK is guiding, and
 * `KoveProtocol.koveIcon` maps the SDK maneuver int to the Kove icon table. A card without a step
 * is not painted (`GuidanceCard.visible`).
 *
 * **Physical test required**: the card is a map surface, so the turn glyph, the SDK bitmap, the
 * red square and the top band padding must be seen on the phone with the bike guiding.
 */
@Composable
internal fun GuidanceTurnCard(
    tbt: TbtInfo,
    night: Boolean,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val pal = kovePalNow()
    val icon = if (KoveState.osmRiding.value) {
        KoveState.osmGuidance.value?.icon ?: GuidanceArrow.iconOfText(tbt.guidanceText)
    } else {
        KoveProtocol.koveIcon(tbt.maneuver)
    }
    val glyph = GuidanceArrow.glyphOf(icon)
    val meters = if (tbt.distanceToStepMeters >= 0) "${tbt.distanceToStepMeters} m" else null
    val remaining = if (tbt.remainingMeters >= 0) "${"%.1f".format(tbt.remainingMeters / 1000.0)} km" else null
    val summary = listOfNotNull(meters, remaining).joinToString(" · ")
    val title = when {
        tbt.guidanceText.isNotBlank() -> tbt.guidanceText
        tbt.road.isNotBlank() -> "Seguir por ${tbt.road}"
        else -> "Guía"
    }

    Row(
        modifier = modifier
            .width(KoveSize.GUIDE_CARD_W.dp)
            .koveSurface(
                radius = KoveShape.CARD,
                elev = KoveElev.CARD,
                stroke = KoveStroke.ACCENT,
                accent = pal.warn,
                fill = pal.fill,
            )
            .padding(KoveSpace.ROW_V.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
    ) {
        // The maneuver plate is CartoDroid's attention yellow, with the SDK bitmap when the SDK
        // has one, and the Kove icon glyph when the router has no bitmap. The red square is the
        // stop door, so it sits on the card the rider is looking at.
        Box(
            modifier = Modifier
                .size(KoveSize.LIMIT_CIRCLE.dp)
                .background(pal.warn, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val bmp = tbt.maneuverIcon
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "manipura",
                    modifier = Modifier.size(KoveSize.MANEUVER_ICON.dp),
                )
            } else {
                Text(glyph, style = KoveType.cardTitle, color = pal.onWarn)
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = KoveType.cardTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (summary.isNotBlank()) {
                Text(summary, style = KoveType.meta, color = pal.soft)
            }
            Text("guía en marcha", style = KoveType.caption, color = pal.warn)
        }
        RowActionChip(
            RemoteUiKeys.GUIDANCE_STOP,
            RemoteUiKeys.TILE_STOP,
            "Parar la guía",
            night,
            pal.onDanger,
            KoveSize.TILE.dp,
            onStop,
            fill = pal.danger,
        )
    }
}

/**
 * The ride as a progress bar: the line is the whole route, painted cyan (CartoDroid's
 * `colorAccent`) up to the rider,
 * with one tick per mark at its kilometre — `●` waypoint, `🏁` destination, `⛽` gas
 * station, `📷` radar that faces the rider. The summary line above says how far the rider
 * is along it, the line below counts what is ahead, so a glance answers "how much is left
 * and what do I pass on the way" without opening a card.
 *
 * It lives in the same slot as the radar card (top-left), not in the SDK's footer, which
 * the app does not own: `setTripProgressBarEnabled(false)` hides the SDK bar, and
 * `StylingOptions` can only tint it, never mark it.
 */
@Composable
internal fun GuidanceProgressStrip(marks: List<ProgressMark>, totalKm: Double, kmNow: Double?, night: Boolean) {
    val wp = marks.count { it.kind == RouteProgress.WP }
    val gas = marks.count { it.kind == RouteProgress.GAS }
    val radar = marks.count { it.kind == RouteProgress.RADAR }
    val pal = kovePalNow()
    Column(
        modifier = Modifier
            .width(230.dp)
            .koveSurface(
                radius = KoveShape.CARD,
                elev = KoveElev.CARD,
                stroke = KoveStroke.ACCENT,
                accent = pal.accent,
                fill = pal.fill,
            )
            .padding(KoveSpace.ROW_V.dp),
        verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
    ) {
        Text(
            if (kmNow != null) "${"%.1f".format(kmNow)} km de ${"%.1f".format(totalKm)}"
            else "${"%.1f".format(totalKm)} km de ruta",
            style = KoveType.cardTitle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(KoveSize.BAR_ROW.dp)) {
            val w = maxWidth
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .align(Alignment.Center)
                    .background(pal.outline, RoundedCornerShape(3.dp)),
            )
            if (kmNow != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((kmNow / totalKm).toFloat().coerceIn(0f, 1f))
                        .height(5.dp)
                        .align(Alignment.Center)
                        .background(pal.accent, RoundedCornerShape(3.dp)),
                )
            }
            marks.forEach { m ->
                val frac = (m.km / totalKm).toFloat().coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .align(Alignment.Center)
                        .offset(x = (w * frac) - 9.dp)
                        .background(if (night) CardNight else CardLight, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        when (m.kind) {
                            RouteProgress.DEST -> "🏁"
                            RouteProgress.GAS -> "⛽"
                            RouteProgress.RADAR -> "📷"
                            else -> "●"
                        },
                        style = KoveType.micro,
                        color = if (m.kind == RouteProgress.DEST) pal.warn else Color.Unspecified,
                    )
                }
            }
        }
        Text(
            "$wp paradas · $gas ⛽ · $radar 📷",
            style = KoveType.meta,
            color = pal.soft,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
