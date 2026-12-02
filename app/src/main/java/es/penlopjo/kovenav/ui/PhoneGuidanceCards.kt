package es.penlopjo.kovenav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import es.penlopjo.kovenav.core.RadarAhead
import es.penlopjo.kovenav.ui.theme.KoveElev
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.KoveType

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
