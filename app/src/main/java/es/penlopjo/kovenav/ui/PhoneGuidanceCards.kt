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
import es.penlopjo.kovenav.core.GuidanceArrow
import es.penlopjo.kovenav.core.RadarAhead
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.TbtInfo
import es.penlopjo.kovenav.core.TrackGuide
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

/**
 * La carta de giro del móvil: las **mismas palabras** que la cabecera de la TFT
 * ([es.penlopjo.kovenav.mirror.TftGuidance]), porque con la carta OSM el `NavigationView`
 * del SDK no entra en la composición y su carta de giros no existe: el panel de guía del
 * móvil es esta (queja del rider 2026-12-23: «no se muestran los paneles de guiado»). El
 * icono y las distancias salen de los mismos ayudantes puros que la TFT
 * ([GuidanceArrow], [RoadPois.distLabel]), así las dos superficies no derivan.
 */
@Composable
internal fun TrackGuideCard(step: TrackGuide.Step) {
    val pal = kovePalNow()
    Row(
        modifier = Modifier
            .width(230.dp)
            .koveSurface(
                radius = KoveShape.CARD,
                elev = KoveElev.CARD,
                fill = pal.fill,
            )
            .padding(KoveSpace.ROW_V.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
    ) {
        Box(modifier = Modifier.size(42.dp), contentAlignment = Alignment.Center) {
            Text(step.arrow, style = KoveType.cardTitle, color = pal.ink)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text("giro en ${RoadPois.distLabel(step.meters.toInt())}", style = KoveType.cardTitle, maxLines = 2)
            Text(step.label, style = KoveType.meta, color = pal.soft)
        }
    }
}

@Composable
internal fun TurnCard(tbt: TbtInfo, icon: Int) {
    val pal = kovePalNow()
    val distance = if (tbt.distanceToStepMeters >= 0) RoadPois.distLabel(tbt.distanceToStepMeters) else "–"
    val instruction = tbt.guidanceText.ifBlank { tbt.road.ifBlank { "Guía" } }
    val remaining = if (tbt.remainingMeters >= 0) RoadPois.distLabel(tbt.remainingMeters) else "–"
    Row(
        modifier = Modifier
            .width(230.dp)
            .koveSurface(
                radius = KoveShape.CARD,
                elev = KoveElev.CARD,
                fill = pal.fill,
            )
            .padding(KoveSpace.ROW_V.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
    ) {
        Box(modifier = Modifier.size(42.dp), contentAlignment = Alignment.Center) {
            Text(GuidanceArrow.glyphOf(icon), style = KoveType.cardTitle, color = pal.ink)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(instruction, style = KoveType.cardTitle, maxLines = 2)
            Text("$distance · quedan $remaining", style = KoveType.meta, color = pal.soft)
        }
    }
}
