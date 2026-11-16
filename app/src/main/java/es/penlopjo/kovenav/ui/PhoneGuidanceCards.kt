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
import es.penlopjo.kovenav.ui.theme.ChipGrayDark
import es.penlopjo.kovenav.ui.theme.GoogleBlue
import es.penlopjo.kovenav.ui.theme.GoogleBlueSoft
import es.penlopjo.kovenav.ui.theme.GoogleGreen
import es.penlopjo.kovenav.ui.theme.OnSurfaceDark
import es.penlopjo.kovenav.ui.theme.OnSurfaceLight
import es.penlopjo.kovenav.ui.theme.PillDark
import es.penlopjo.kovenav.ui.theme.PillLight
import es.penlopjo.kovenav.ui.theme.SubtleLight
import es.penlopjo.kovenav.ui.theme.SubtleDark
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.ui.theme.GoogleRed

/**
 * Google Maps' speed-camera card, in the same slot (top-left): the limit in Google red,
 * the metres of route left to the camera, and the OSM label (the road and the km the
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
    Row(
        modifier = Modifier
            .width(230.dp)
            .background(if (night) PillDark else PillLight, RoundedCornerShape(16.dp))
            .border(1.5.dp, GoogleRed, RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // The limit circle, the same red circle Google Maps puts on its camera card.
        Box(
            modifier = Modifier
                .size(42.dp)
                .background(GoogleRed, RoundedCornerShape(21.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                ahead.limitKmh?.toString() ?: "📷",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFFFFFFF),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Radar · $meters",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
            )
            if (ahead.label.isNotBlank()) {
                Text(ahead.label, fontSize = 11.sp, maxLines = 2, color = if (night) SubtleDark else SubtleLight)
            }
            // The warning is not a decorative tag: a camera that looks the other way is
            // not a risk on this ride, so the rider must see why it is not being announced.
            Text(
                if (guiding) "aviso activo" else "lista de la ruta",
                fontSize = 10.sp,
                color = GoogleRed,
            )
        }
    }
}

/**
 * The ride as a progress bar: the line is the whole route, painted blue up to the rider,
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
    Column(
        modifier = Modifier
            .width(230.dp)
            .background(if (night) PillDark else PillLight, RoundedCornerShape(16.dp))
            .border(1.5.dp, GoogleBlue, RoundedCornerShape(16.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            if (kmNow != null) "${"%.1f".format(kmNow)} km de ${"%.1f".format(totalKm)}"
            else "${"%.1f".format(totalKm)} km de ruta",
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().height(26.dp)) {
            val w = maxWidth
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .align(Alignment.Center)
                    .background(if (night) SubtleDark else SubtleLight, RoundedCornerShape(3.dp)),
            )
            if (kmNow != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((kmNow / totalKm).toFloat().coerceIn(0f, 1f))
                        .height(5.dp)
                        .align(Alignment.Center)
                        .background(GoogleBlue, RoundedCornerShape(3.dp)),
                )
            }
            marks.forEach { m ->
                val frac = (m.km / totalKm).toFloat().coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .align(Alignment.Center)
                        .offset(x = (w * frac) - 9.dp)
                        .background(if (night) PillDark else PillLight, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        when (m.kind) {
                            RouteProgress.DEST -> "🏁"
                            RouteProgress.GAS -> "⛽"
                            RouteProgress.RADAR -> "📷"
                            else -> "●"
                        },
                        fontSize = 10.sp,
                        color = if (m.kind == RouteProgress.DEST) GoogleRed else Color.Unspecified,
                    )
                }
            }
        }
        Text(
            "$wp paradas · $gas ⛽ · $radar 📷",
            fontSize = 11.sp,
            color = if (night) SubtleDark else SubtleLight,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
