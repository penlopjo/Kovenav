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
import es.penlopjo.kovenav.core.OsmPlan
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RouteCardRules
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.core.AemetAlerts
import es.penlopjo.kovenav.core.AemetAlertWatcher
import es.penlopjo.kovenav.core.WeatherPlan
import es.penlopjo.kovenav.core.WeatherWatcher
import kotlinx.coroutines.delay
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.ui.kovePalNow

/** The route card: **the one and only route surface**, anchored bottom-left on the phone and
 *  painted in planning **and** guiding (see the layout note in [PhoneMapScreen]). It carries the
 *  waypoints in order (last = destination), `Calcular` in the card head, and — with `🛣` open — the
 *  rows of the routes the engine answered (see [VariantsSection]): the routes of the selected type
 *  in ONROAD, the road of the router in OFFROAD, marked `●` on the row the rider touched.
 *
 *  **Radar is not in this card.** The `Avisos` switch, the `avisos 1 km / 500 m / 200 m` caption, the head
 *  `Radares del camino (N)`, the census line and the radar rows are gone (phone **and** painted Kove card):
 *  the card is the route surface, and a speed camera is not a route action, so a card that carried the radar
 *  list had a section with **no key to press** (`SECTION_RADARS` was the phone-only gap of the ring) and a
 *  switch it had to repeat. The radar is read where the rider reads it: the `📷` switch of the layers panel
 *  (`LAYERS_RADAR_WATCH`), the radar card at top-left while guiding, the `📷` marks of the progress strip, the
 *  results of the `Radar` category in the chips row (the pill opens it), and the pins the overlay paints. The census state is read in the
 *  Ajustes form, whose `Actualizar censo` is the only refresh door.
 *
 *  The `🛣` routes **panel** is gone: a card and a panel that showed the same list gave the ring
 *  two `Calcular` keys, two sets of row keys and the Kove screen two painted surfaces answering
 *  the same rider in two words. One card, one prefix `card`, one door per control.
 *
 *  The routing knobs are **not** in this card: the route type is the one-choice block of the
 *  Ajustes form (see [RouteType]), and the old chips `Moto`, `Sin autovías`, `Sin peajes` and
 *  `Alternativas` are retired with it. The chips row is not in this card either: the POI chips/search rows
 *  belong to the search surface, not to the route surface. */
@Composable
internal fun RouteCard(
    route: List<Prediction>,
    night: Boolean,
    /** `🛣` opens the routes block **inside this card** (the rows of the 4 route types), in
     *  planning **and** guiding: swapping a route mid-ride is one press of the same tile, and the
     *  block is the only tenant of the routes door. `Calcular` is in the card head, so the tile
     *  opens the list without moving the head action. */
    routesOpen: Boolean,
    onStart: () -> Unit,
    onClear: () -> Unit,
    onRemove: (Prediction) -> Unit,
    onMove: (Prediction, Int) -> Unit,
    onOverview: () -> Unit,
    /** The routes of this trip, the state of the sweep, and the key of the route the Ajustes
     *  block is on (see [VariantsSection]). */
    variants: List<RouteVariant>,
    variantsBusy: Boolean,
    onCalcVariants: () -> Unit,
    /** The road family of the ride: `Rutas solo por caminos legales` decides which engine answered
     *  the rows the card paints (see [RouteFamily]), and it is the line the head prints. */
    legalPathsOnly: Boolean,
    /** Oferta contextual (T4.1, punto 5 del diseño): la ruta va por caminos OSM y la carta
     *  escogida es Google; la carta ofrece la carta OSM (`MapSource.offerVisible`). Sólo de
     *  toque: el panel pintado nunca pinta la oferta, así que no nace clave de anillo
     *  (norma dura 2). */
    osmOffer: Boolean,
    onAcceptOsm: () -> Unit,
    onDismissOsm: () -> Unit,
    /** The road the router answered in the OFFROAD family (`null` while the wire is open). */
    osmPlan: OsmPlan?,
    /** The row the rider has touched (`card/alt::<n>`), `-1` none. */
    selectedRow: Int,
    /** Press of one route row: the phone and the painted Kove card run the same door
     *  (`RouteOps.pickRow`), so a row is one action in the two screens. */
    onPickRow: (Int) -> Unit,
) {
    val pal = kovePalNow(night)
    // Todo T1.4 (receta D): línea de aviso del **tiempo en ruta**, de solo lectura (sin clave,
    // norma dura 2). Pinta la amenaza más próxima cuando el tiempo está cargado; la pide la
    // sección de gestión de tracks (receta D.a: a demanda), así que sin abrirla la línea no se pinta.
    val weatherStatus by WeatherWatcher.status.collectAsState()
    val weatherPoints by WeatherWatcher.weather.collectAsState()
    // El texto de la amenaza más próxima lo calcula `WeatherPlan.threatLine` (core): la misma mesa
    // que pinta la TFT (norma dura 3, receta C). `null` si no hay amenaza → la línea no se pinta.
    val threatLine = WeatherPlan.threatLine(weatherPoints)
    // Los avisos AEMET que pisan la ruta (Todo Fase D, D2): la misma mesa que habla con voz
    // (`AemetAlertWatcher.alerts`, core), norma dura 3.
    val aemetAlerts by AemetAlertWatcher.alerts.collectAsState()
    // **La carta se pinta con 0 paradas.** `RouteCardRules.visible` es la puerta del rider, no el
    // recuento de stops: la carta vacía es la superficie que dice por qué `Calcular` no responde
    // (2026-11-21, `carta-no-abre`: `🛣` abría el bloque, el log lo contaba, y la pantalla no pintaba
    // nada porque el `return` de la carta vacía y la regla `routeSize > 0` escondían la única puerta).
    val emptyCard = route.isEmpty()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            // The card is the **card** language: the card radius, the lift, the hairline and the
            // surface the palette gives a card (white by day, the night sheet by night). It is
            // not the panel sheet, so it does not share the panel radius in the same screen.
            .koveCard()
            .padding(KoveSpace.PAD.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp)) {
            // The routing knobs are not here any more: `Moto`, `Sin autovías`, `Sin peajes` and
            // the `Alternativas` chip of this head are retired, and the route type is the
            // one-choice block of the Ajustes form (see [RouteType]). `Moto` is gone because the
            // SDK two-wheeler mode answers `NO_ROUTE_FOUND` outside the US (this app rides in
            // Spain), and the two avoids are the four options of the block, so the row of four
            // chips that needed ≈260 dp in a card of ≈257 dp is not a row the card has to buy.
            // Same overflow one level down: `Seguir` + `Vaciar` eat ≈170 dp of the
            // ≈257 dp card, so the header line had ≈87 dp left, wrapped into a narrow
            // column and was clipped out of the tree (the rider saw the card without its
            // header). The header gets **its own line**, where the full width is free, and
            // it names the destination, so the rider reads *where* the route ends without
            // counting rows.
            Text(
                // El head nombra el estado: con paradas dice dónde acaba la ruta, y con la carta vacía
                // dice la puerta que la llena, para que el rider lea el motivo en la carta.
                if (emptyCard) "la carta está vacía: un destino en la pill"
                else "${route.size} waypoint(s) · destino: ${route.last().primary}",
                fontSize = KoveSp.BODY.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
            // La línea de aviso del tiempo en ruta (T1.4): solo con amenaza cargada, en warn. El texto
            // lo escribe `WeatherPlan.threatLine` (core), la misma mesa que pinta la TFT.
            if (weatherStatus == WeatherWatcher.LoadState.OK && threatLine != null) {
                Text(
                    "⚠ $threatLine",
                    fontSize = KoveSp.BODY.sp,
                    color = pal.warn,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            // La línea de avisos AEMET (Todo Fase D, D2): sólo con avisos activos que pisan la
            // ruta, en warn. El texto lo escribe `AemetAlerts.cardLine` (core), **la misma mesa que
            // pinta la TFT** (norma dura 3): el peor aviso y cuántos más.
            val aemetLine = AemetAlerts.cardLine(aemetAlerts)
            if (aemetLine != null) {
                Text(
                    "⚠ $aemetLine",
                    fontSize = KoveSp.BODY.sp,
                    color = pal.warn,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Seguir",
                    fontSize = KoveSp.BODY.sp,
                    fontWeight = FontWeight.Bold,
                    // `RouteCardRules.startEnabled`: la carta vacía pinta la letra suave, y el
                    // anillo sigue siendo `card-start` (la misma puerta en las dos pantallas).
                    color = if (RouteCardRules.startEnabled(route.size)) pal.accent else pal.soft,
                    maxLines = 1,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.CARD_START, "Seguir", onStart)
                        .background(pal.accentSoft, RoundedCornerShape(KoveShape.CARD.dp))
                        .remoteUiRing(RemoteUiKeys.CARD_START, KoveShape.CARD.dp)
                        .clickable(enabled = RouteCardRules.startEnabled(route.size), onClick = onStart)
                        .padding(horizontal = KoveSpace.MD.dp, vertical = KoveSpace.SM.dp),
                )
                Text(
                    "Vaciar",
                    fontSize = KoveSp.BODY.sp,
                    color = if (RouteCardRules.clearEnabled(route.size)) pal.accent else pal.soft,
                    maxLines = 1,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.CARD_CLEAR, "Vaciar ruta", onClear)
                        .remoteUiRing(RemoteUiKeys.CARD_CLEAR, KoveShape.ACTION.dp)
                        .clickable(enabled = RouteCardRules.clearEnabled(route.size), onClick = onClear)
                        .padding(horizontal = KoveSpace.SM.dp, vertical = KoveSpace.SM.dp),
                )
                // `Calcular` es un head de la carta: se pinta con la carta, y con la carta vacía la
                // pulsación escribe el motivo (`RouteOps.calcVariants`: `la carta está vacía`), porque el
                // chip **es** la puerta que el rider ve y la respuesta es una línea de log que la carta
                // no puede pintar en dos letras.
                MapChip(
                    "Calcular",
                    false,
                    night,
                    id = RemoteUiKeys.calc(RemoteUiKeys.PREFIX_CARD),
                    onClick = onCalcVariants,
                )
            }
            // La oferta contextual (T4.1, punto 5 del diseño): ruta OFFROAD + carta Google → se
            // ofrece la carta OSM. Sólo es una oferta: el rider la confirma o la descarta y la app
            // nunca cambia sola (la regla es `MapSource.offerVisible`, norma dura 3). La puerta
            // escribe su línea de log desde la superficie que la muestra (norma dura 5).
            // Encima del censo: con 97 paradas la lista se come la carta entera, y una oferta
            // debajo de la lista es una oferta que nadie ve (campo 2026-12-28: el log sonaba y la
            // pantalla no pintaba nada).
            if (osmOffer) {
                OsmOfferRow(onAcceptOsm, onDismissOsm)
                Spacer(Modifier.height(2.dp))
            }
            if (!emptyCard) {
            // `heightIn`, not `height`: as a weighted child of the planning column the
            // card gets the space the results leave, so a fixed 150 dp list would eat
            // space the card does not have and clip what is below it.
            val wayState = rememberLazyListState()
            RemoteUiLazyColumn(
                RemoteUiKeys.SECTION_WAYPOINTS,
                "paradas de la ruta",
                wayState,
                rowsOf = { RemoteUiKeys.rowsOfWaypoints(route) },
                // `heightIn`, not `height`: as a weighted child of the planning column the
                // card gets the space the results leave, so a fixed 150 dp list would eat
                // space the card does not have and clip what is below it.
                modifier = Modifier.heightIn(max = KoveScroll.WAYPOINTS.dp),
                verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
            ) {
                itemsIndexed(route) { i, p ->
                    // The last waypoint **is** the destination, and Google Maps marks it
                    // as the end of the route (red flag, bold letter), so the rider reads
                    // the destination in the card instead of guessing which row is it.
                    val last = i == route.lastIndex
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            (if (last) "🏁 " else "· ") + p.primary,
                            fontSize = KoveSp.BODY.sp,
                            fontWeight = if (last) FontWeight.Bold else FontWeight.Normal,
                            color = if (last) pal.warn else Color.Unspecified,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        // `▲`/`▼` reorder with the thumb (swap with the neighbour): the
                        // arrow that can only do nothing is not drawn, so the first row
                        // has no `▲` and the destination has no `▼`.
                        if (i > 0) {
                            Text(
                                "▲",
                                fontSize = KoveSp.BODY.sp,
                                color = pal.accent,
                                modifier = Modifier
                                    .remoteUiTarget(RemoteUiKeys.wayUp(p.placeId), "▲ ${p.primary}", { onMove(p, -1) })
                                    .remoteUiRing(RemoteUiKeys.wayUp(p.placeId), KoveShape.FIELD.dp)
                                    .clickable { onMove(p, -1) }
                                    .padding(horizontal = KoveSpace.SM.dp),
                            )
                        }
                        if (i < route.lastIndex) {
                            Text(
                                "▼",
                                fontSize = KoveSp.BODY.sp,
                                color = pal.accent,
                                modifier = Modifier
                                    .remoteUiTarget(RemoteUiKeys.wayDown(p.placeId), "▼ ${p.primary}", { onMove(p, 1) })
                                    .remoteUiRing(RemoteUiKeys.wayDown(p.placeId), KoveShape.FIELD.dp)
                                    .clickable { onMove(p, 1) }
                                    .padding(horizontal = KoveSpace.SM.dp),
                            )
                        }
                        Text(
                            "✕",
                            fontSize = KoveSp.CARD.sp,
                            color = pal.accent,
                            modifier = Modifier
                                .remoteUiTarget(RemoteUiKeys.wayDel(p.placeId), "✕ ${p.primary}", { onRemove(p) })
                                .remoteUiRing(RemoteUiKeys.wayDel(p.placeId), KoveShape.FIELD.dp)
                                .clickable { onRemove(p) }
                                .padding(horizontal = KoveSpace.SM.dp),
                        )
                    }
                }
            }
            RemoteUiScrollHint(wayState, night, "paradas")
            Spacer(Modifier.height(2.dp))
            }
            // `🛣` abre las filas **dentro** de la carta, y la carta vacía no tiene filas que pintar
            // (el motor no tiene paradas que pedir), así que la sección se registra solo con paradas:
            // `SECTION_VARIANTS` vive en la carta de las dos pantallas, y una sección registrada sin
            // filas es una página que el anillo no puede entrar.
            if (routesOpen && !emptyCard) {
                // The rows are the routes the engine answered, in ONE row model ([RouteFamily.rowsOf]),
                // so the phone and the painted Kove card paint the same list with the same keys.
                VariantsSection(
                    RouteFamily.rowsOf(legalPathsOnly, variants, osmPlan, selectedRow),
                    variantsBusy,
                    RouteFamily.labelOf(legalPathsOnly),
                    onPickRow,
                )
                Spacer(Modifier.height(2.dp))
            }
            // The card is the route surface and nothing else: `Calcular`, `Seguir`, `Vaciar`,
            // the waypoints and, with `🛣` open, the rows of the 4 route types. No radar section:
            // the head `Radares del camino (N)`, the census line, the radar rows, the `Avisos` chip and the
            // section id `SECTION_RADARS` are gone from this card (phone and painted Kove card): a section
            // whose rows draw no key is a page the ring cannot enter, and the radar is read where the rider
            // reads it — the `📷` switch of the layers panel, the radar card at top-left while
            // guiding, the `📷` marks of the strip, the results of the `Radar` category in the chips row and
            // the pins the overlay paints. No chip-row group, POI row or help text is injected here.
        }
    }
}

/**
 * La oferta contextual (T4.1, punto 5 del diseño): la ruta va por caminos OSM (`Rutas solo por
 * caminos legales` on = OFFROAD) y la cartografía escogida es Google, así que la carta ofrece la
 * carta OSM. Sólo es una oferta: el rider la confirma con «Activar» o la descarta con «Ahora no», y
 * la app nunca cambia sola (la decisión última es suya; la regla pura es
 * [es.penlopjo.kovenav.core.MapSource.offerVisible], norma dura 3). Sólo de toque: el panel
 * pintado nunca pinta la oferta, así que no nace clave de anillo (norma dura 2); la puerta escribe
 * su línea de log (norma dura 5).
 */
@Composable
private fun OsmOfferRow(onAccept: () -> Unit, onDismiss: () -> Unit) {
    val pal = kovePalNow()
    Column(Modifier.fillMaxWidth()) {
        Text(
            "Esta ruta va por caminos OSM. ¿Activar la carta OSM?",
            fontSize = KoveSp.META.sp,
            fontWeight = FontWeight.Medium,
            color = pal.ink,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(KoveSpace.SM.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            KoveChipShell(
                selected = false,
                modifier = Modifier
                    .clickable(onClick = onAccept)
                    .padding(horizontal = KoveSpace.MD.dp, vertical = KoveSpace.SM.dp),
            ) {
                Text("Activar", fontSize = KoveSp.BODY.sp, fontWeight = FontWeight.Bold, color = pal.accent)
            }
            KoveChipShell(
                selected = false,
                modifier = Modifier
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = KoveSpace.MD.dp, vertical = KoveSpace.SM.dp),
            ) {
                Text("Ahora no", fontSize = KoveSp.BODY.sp, color = pal.soft)
            }
        }
    }
}

/**
 * The routes of the ride: the rows the engine answered, with the km and the minutes, `●` on the row
 * the rider has touched, and the family line printed above them (`Rutas solo por caminos legales`
 * decides the engine, see [RouteFamily]).
 *
 * **ONROAD**: the SDK answers the route with the selected type, and `Calcular` sweeps it, so the rows
 * are the routes of that type. **OFFROAD**: the public router answers **one** road (measured:
 * `max_alternates=3` gives 1 route), so there is one row today, in the phone **and** in the Kove,
 * and the row model is ready for more.
 *
 * `Calcular` lives in the card head, not in this section, so the rider can calculate with one stop
 * before opening the list. Pressing a row selects the route (`RouteOps.pickRow`): it does **not**
 * start guidance (`Seguir` is the door that starts it). The section lives **only** in the route card,
 * behind `🛣`, in planning **and** guiding: the routes panel that repeated it with a second prefix is
 * gone (one card = one `Calcular` key, one set of row keys, one painted card on the Kove screen).
 */
@Composable
internal fun VariantsSection(
    rows: List<RouteFamily.RouteRow>,
    busy: Boolean,
    familyLine: String,
    onPick: (Int) -> Unit,
) {
    val pal = kovePalNow()
    Text(
        familyLine,
        style = KoveType.caption,
        color = pal.soft,
        modifier = Modifier.fillMaxWidth(),
    )
    if (busy) {
        Text(
            "pidiendo rutas…",
            style = KoveType.caption,
            color = pal.soft,
        )
    }
    if (rows.isNotEmpty()) {
        val varState = rememberLazyListState()
        RemoteUiLazyColumn(
            RemoteUiKeys.sectionVariants(RemoteUiKeys.PREFIX_CARD),
            "filas de ruta",
            varState,
            rowsOf = { RemoteUiKeys.rowsOfAlts(RemoteUiKeys.PREFIX_CARD, rows) },
            modifier = Modifier.heightIn(max = KoveScroll.MIN.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            itemsIndexed(rows) { i, r ->
                val altId = RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, r.index)
                // Todo T3.3: la puntuación de curvidad viaja con los números de la fila (la misma
                // palabra que pinta la carta de la Kove, `RouteFamily.curvinessSuffix`).
                val score = RouteFamily.curvinessSuffix(r.curviness)
                Row(
                    modifier = Modifier
                        .remoteUiTarget(altId, "${r.km} km · ${r.min} min$score · ${r.label}", { onPick(i) })
                        .fillMaxWidth()
                        .remoteUiRing(altId, KoveShape.ACTION.dp)
                        .clickable { onPick(i) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        // The two numbers the engine reports for this route, in one line: the road
                        // is read on the map, so the row is the name of the route, not a paragraph.
                        // Con la puntuación de curvidad (Todo T3.3) detrás, cuando es medible.
                        Text(
                            "${r.km} km · ${r.min} min$score",
                            style = KoveType.bodyBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            r.label,
                            style = KoveType.meta,
                            color = pal.soft,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // `●` is the row the rider has touched; `✓` of the Ajustes type is not painted
                    // here, because the rows are routes, not the 4 types, and the types are read in
                    // Ajustes.
                    if (r.active) {
                        Text("●", style = KoveType.bodyBold, color = pal.accent)
                    }
                }
            }
        }
    }
}
