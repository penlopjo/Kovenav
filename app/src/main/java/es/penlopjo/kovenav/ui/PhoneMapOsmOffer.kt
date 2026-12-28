package es.penlopjo.kovenav.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.MapSource
import es.penlopjo.kovenav.core.MapSourceStore

/**
 * La oferta contextual de cartografía (Todo T4.1, punto 5 del diseño): cuando la ruta va por
 * caminos OSM (`KoveState.legalPathsOnly` on = OFFROAD) y la carta escogida es Google, la carta de
 * ruta ofrece la carta OSM. El estado vive aquí —fuera de [PhoneMapScreen], que ya roza el límite
 * de norma dura 9— porque es una sección de la superficie del móvil con sus propias puertas.
 *
 * La regla de cuándo se ofrece es pura (`MapSource.offerVisible`, norma dura 3); lo que vive aquí
 * es la memoria de sesión del «Ahora no» y las dos puertas, que escriben su línea de log en el área
 * `mapa` (norma dura 5). Sólo de toque: el panel pintado nunca pinta la oferta, así que no nace
 * clave de anillo (norma dura 2).
 */
internal class OsmOffer(
    /** Cierto cuando la carta debe pintar la oferta (Activar / Ahora no). */
    val visible: Boolean,
    /** La puerta del rider: la carta de fondo pasa a OSM por la puerta única del store. */
    val onAccept: () -> Unit,
    /** La puerta del rider: la oferta se calla hasta que cambie la familia de caminos. */
    val onDismiss: () -> Unit,
)

/** El estado de sesión de la oferta: se recalcula con la familia de caminos y la carta escogida, y
 *  el «Ahora no» se resetea cuando la familia cambia, así que la próxima ruta OFFROAD vuelve a
 *  preguntar (la oferta es por ruta, no para siempre). */
@Composable
internal fun rememberOsmOffer(legalPathsOnly: Boolean): OsmOffer {
    val context = LocalContext.current
    val mapSource by MapSourceStore.source.collectAsState()
    var dismissed by remember { mutableStateOf(false) }
    val visible = MapSource.offerVisible(legalPathsOnly, mapSource, dismissed)
    LaunchedEffect(legalPathsOnly) { dismissed = false }
    LaunchedEffect(visible) {
        // Norma dura 5: la puerta escribe su línea al abrirse, en palabras del rider.
        if (visible) KoveLog.add("mapa", "la ruta va por caminos OSM: se ofrece la carta OSM (Activar / Ahora no)")
    }
    return OsmOffer(
        visible = visible,
        onAccept = { MapSourceStore.set(context, MapSource.Osm) },
        onDismiss = {
            dismissed = true
            KoveLog.add("mapa", "la oferta de la carta OSM se descarta hasta que cambie la familia de caminos")
        },
    )
}