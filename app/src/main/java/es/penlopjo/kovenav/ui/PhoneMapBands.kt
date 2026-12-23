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
import androidx.compose.foundation.layout.asPaddingValues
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.escapePanels
import es.penlopjo.kovenav.core.searchTakesPanelSlot
import es.penlopjo.kovenav.core.toggleLayers
import es.penlopjo.kovenav.core.togglePois
import es.penlopjo.kovenav.core.toggleRoutes
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.MapBottomBand
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.MapLeftBand
import es.penlopjo.kovenav.core.MapTopBand
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RouteRoad
import es.penlopjo.kovenav.core.RouteCardRules
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.core.RoutingFlags
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.RangeWarning
import es.penlopjo.kovenav.core.WaypointBearing
import es.penlopjo.kovenav.ui.theme.KoveElev
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveStroke
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.ui.kovePalNow

/**
 * **Las bandas medidas del mapa del teléfono, solas.** Sale de `PhoneMapScreen.kt` por la regla dura 9 de
 * AGENTS.md, y por la norma dura 4: `MapTopBand` y `MapBottomBand` publican bordes reales por
 * `onGloballyPositioned`, y la ranura de resultados deja de publicar cuando la UI de búsqueda se oculta.
 * La carta de telemetría y la medida de la foto de la fila viajan con las bandas.
 */
/** The **photo square** a result row can use in the width it is drawn in. The row pays, before the
 *  words get anything: 12 dp of list padding on each side, 12 dp of card padding on each side, and the
 *  photo square plus one 10 dp gap. Whatever remains is the words, and the words have a **floor** of
 *  150 dp (≈ 18 characters at 15 sp) because they are the only thing in the row that cannot be paid by
 *  shrinking a glyph: with a fixed 52 dp photo on a 360 dp phone they only got ~113 dp, and a name or an
 *  address folded into a vertical strip of letters (what the photos showed). So the floor is what is
 *  fixed and the photo is what is computed — the square is the first casualty (0 dp below 300 dp inside
 *  the paddings, where a thumb is not worth a quarter of the row; Google Maps drops it in its compact
 *  rows too), it comes back at 40 dp in a mid-size row and at 52 dp in a wide one. **The action tiles
 *  are out of the row**: the `＋`/`🏁` route actions belonged to the search surface, and the surface is
 *  not drawn with a route loaded ([SearchRules]), so the row has no route action to pay, and the title
 *  link carries `resCard`. A long name or address does not fold either: the lines that must not wrap take
 *  `maxLines = 1` + `Ellipsis`, and the title link opens the full card with the address. `inside` is the
 *  width the container carrying the rail reports (`maxWidth`).
 */
internal fun rowSearchPhoto(inside: Dp): Dp {
    // The row paddings are paid twice (the row is measured inside the card, and the card
    // carries the row paddings), so the words get `inside` minus the paddings of both.
    val rowIn = inside - (KoveSpace.PAD.dp * 2) - (KoveSpace.PAD.dp * 2)
    return when {
        rowIn >= 400.dp -> KoveSize.PHOTO_WIDE.dp
        rowIn >= 300.dp -> KoveSize.PHOTO_MID.dp
        else -> 0.dp
    }
}

/**
 * Publishes the bottom edge of this container (px, root coordinates) as one slot of the top band
 * ([MapTopBand]), and clears the slot when the container leaves the composition. Each top container
 * is one slot, so the band is the **max** of what is really on screen: closing the layers panel gives
 * the whole screen back, and a results list that grows with the rows that arrive takes part of it.
 *
 * The routes block is **not** a top slot: `🛣` opens it inside the route card, which hangs at the
 * bottom, so the routes never push a top band over the map (see [bottomBandSlot]).
 *
 * Measured, never budgeted: the panel is laid out with `heightIn` (it measures less than its
 * budget when the rows are few), and the dp formulas in this file are budgets for the **layout**, not
 * the drawing the screen ended with. The camera padding reads the px the screen measured.
 */
@Composable
internal fun Modifier.topBandSlot(slot: String): Modifier {
    DisposableEffect(slot) {
        onDispose { MapTopBand.clearSlot(slot) }
    }
    return this.onGloballyPositioned { coords ->
        MapTopBand.setSlot(slot, coords.boundsInRoot().bottom.toInt())
    }
}

/**
 * Publishes the **top** edge of this container (px, root coordinates) as one slot of the bottom band
 * ([MapBottomBand]), and clears the slot when the container leaves the composition. Today the slot is
 * the **route card**, anchored bottom-left in planning **and** guiding, and the `🛣` routes block that
 * opens inside it. The card hangs at the bottom, so the bottom edge measures the gap under it: the
 * room the camera padding has to pay is from the container's **top** down to the bottom of the
 * screen, and the band is the **min** of the slots (the topmost edge is the tallest room).
 *
 * Measured, never budgeted: the card is `heightIn(max = cardH)`, its POI section opens inside it, the
 * routes block opens inside it, and the rows come and go with the route. The camera padding reads the
 * px the screen measured, not the dp the layout budgeted.
 */
@Composable
internal fun Modifier.bottomBandSlot(slot: String): Modifier {
    DisposableEffect(slot) {
        onDispose { MapBottomBand.clearSlot(slot) }
    }
    return this.onGloballyPositioned { coords ->
        MapBottomBand.setSlot(slot, coords.boundsInRoot().top.toInt())
    }
}

/**
 * **La carta de telemetría del teléfono** (A35): `Bat`, `Aut`, `Comb`, **compacta** y pegada al **borde de
 * abajo a la derecha** (la corrección del rider del 2026-11-27), con la **carta de ruta** abajo a la izquierda.
 * **Sin rótulo** (la regla del rider del 2026-11-27: la carta son las tres filas, y la palabra `TELEMETRÍA` no
 * se pinta). Entra por la puerta compartida `koveCard` (norma dura 1: la forma está en `ui/KoveStyle.kt`, no
 * escrita a mano), y la **banda de abajo** la mide (`MapBottomBand.SLOT_TELEMETRY`). Es **superficie de solo lectura**: no
 * registra clave de anillo (norma dura 2, la **línea de progreso** es el precedente), y `tools/ring-keys.ps1` no
 * ve clave nueva.
 *
 * Las filas vienen de `Telemetry.rows` (`core`), y la letra es la del escalón `META` de la tabla
 * (`KoveSp.META`), la misma que lee la **panel pintado** (`skin.sp(KoveSp.META)`). La fila sin dato pinta la
 * unidad con `-` (`Bat - %`), y la carta no se oculta: el rider ve que el interruptor está ON y que la cabecera
 * no manda el dato. La fila de presión (`tire`, Todo T2.4) se añade al final cuando la cabecera reporta
 * > 0: no es una fila de interruptores, la condiciona el dato (la misma mesa que pinta la TFT).
 */
@Composable
internal fun TelemetryCard(
    rows: List<String>,
    values: Map<String, String>,
    tire: String? = null,
    modifier: Modifier = Modifier,
) {
    val pal = kovePalNow()
    Column(
        modifier = modifier.koveCard().padding(KoveSpace.XS.dp),
        verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
    ) {
        rows.forEach { label ->
            Text(
                Telemetry.rowLine(label, values.getValue(label)),
                style = KoveType.meta,
                fontFamily = FontFamily.Monospace,
                color = pal.ink,
                maxLines = 1,
            )
        }
        // La fila de presión al final (Todo T2.4): sólo existe si la cabecera reporta > 0 — la
        // misma mesa que pinta la TFT (`Telemetry.tireLine`, norma dura 3). No conmuta: la
        // condiciona el dato, no un interruptor de Ajustes.
        tire?.let {
            Text(
                it,
                style = KoveType.meta,
                fontFamily = FontFamily.Monospace,
                color = pal.ink,
                maxLines = 1,
            )
        }
    }
}

/**
 * **El banner del aviso de autonomía y repostaje** (Todo T1.3, receta C): pinta el texto que
 * [RangeWarning.bannerText] escribe en `core` — la misma mesa que lee la TFT, norma dura 3 —.
 * **Superficie de solo lectura**: no registra clave de anillo (norma dura 2, la línea de progreso
 * y la carta de telemetría son el precedente), y `tools/ring-keys.ps1` no ve clave nueva.
 *
 * El estado lo publica [es.penlopjo.kovenav.core.RangeWatcher]; el banner cuelga del stack de guía
 * (la ranura `guidance` de la banda medida, debajo de la sala de la carta del SDK) para no pelear
 * con el panel de giros. El borde es el acento de aviso (`pal.warn`, la misma carta de lenguaje que
 * la carta de radar): un aviso que no destaca no es un aviso.
 */
@Composable
internal fun RangeBanner(status: RangeWarning.Status, modifier: Modifier = Modifier) {
    val text = RangeWarning.bannerText(status) ?: return
    val pal = kovePalNow()
    Row(
        modifier = modifier
            .width(260.dp)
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
        Text("⛽", style = KoveType.cardTitle, color = pal.warn)
        Text(text, style = KoveType.meta, color = pal.ink, maxLines = 3)
    }
}

/**
 * **El lectura del rumbo a la siguiente parada** (Todo T2.1, receta C): pinta `CAP 235° · 4,2 km`
 * con la flecha relativa girada según [WaypointBearing.Next.arrowDeg] (rumbo a la parada − rumbo
 * actual: 0° en frente, positiva a la derecha, negativa a la izquierda). El dato lo publica
 * [es.penlopjo.kovenav.core.WaypointWatcher] desde la misma mesa que lee la TFT (norma dura 3).
 *
 * **Superficie de solo lectura**: no registra clave de anillo (norma dura 2), igual que [RangeBanner]
 * y la carta de telemetría, y `tools/ring-keys.ps1` no ve clave nueva. El rumbo absoluto ("CAP"), la
 * distancia y la flecha los escribe [WaypointBearing] en `core`; aquí sólo se pintan.
 */
@Composable
internal fun WaypointReadout(next: WaypointBearing.Next, modifier: Modifier = Modifier) {
    val pal = kovePalNow()
    Row(
        modifier = modifier
            .width(260.dp)
            .koveSurface(
                radius = KoveShape.CARD,
                elev = KoveElev.CARD,
                stroke = KoveStroke.ACCENT,
                accent = pal.accent,
                fill = pal.fill,
            )
            .padding(KoveSpace.ROW_V.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
    ) {
        // La flecha es una `↑` girada por la flecha relativa: no hay activo que rotar, el glifo basta.
        Text(
            "↑",
            style = KoveType.cardTitle,
            color = pal.accent,
            modifier = Modifier.rotate(next.arrowDeg.toFloat()),
        )
        Text(
            WaypointBearing.label(next),
            style = KoveType.meta,
            color = pal.ink,
            maxLines = 1,
        )
    }
}
