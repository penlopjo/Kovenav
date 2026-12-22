package es.penlopjo.kovenav.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue


import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RouteLibrary
import es.penlopjo.kovenav.core.RouteLibraryStore
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.core.TbtInfo

/**
 * **Buscar destino**: el campo, la voz, los chips de parada en bici y los resultados, con las paradas
 * añadidas y `Seguir`. Sale de `PhoneUi.kt` (regla dura 9). La lista de resultados y la de paradas
 * son **lazy** y registran `SECTION_RESULTS` / `SECTION_WAYPOINTS` con sus `rowsOf`: un
 * `verticalScroll` compone todas las filas, y el anillo andaba por filas bajo el pliegue que el
 * rider no veía (P2 de `TODO-mando-ui.md`).
 */
@Composable
internal fun PhoneUiSearchScreen(
    form: PhoneUiForm,
    act: PhoneUiActions,
    night: Boolean,
    route: List<Prediction>,
    navRunning: Boolean,
    navStatus: String,
    tbt: TbtInfo,
) {
    var screen by form.screen
    var query by form.query
    var predictions by form.predictions
    var speed by form.speed
    // Las puertas vienen en [PhoneUiActions]; los nombres se quedan como la pantalla
    // los escribió, así que el código de la pantalla es el de antes, palabra por palabra.
    val onAddToRoute = act.onAddToRoute
    val onInvertRoute = act.onInvertRoute
    val onMoveDown = act.onMoveDown
    val onMoveUp = act.onMoveUp
    val onRemoveFromRoute = act.onRemoveFromRoute
    val onShowMap = act.onShowMap
    val onStartNav = act.onStartNav
    val onVoiceSearch = act.onVoiceSearch
    val onToggleFavorite = act.onToggleFavorite
    val onUseFavorite = act.onUseFavorite
    val onRemoveFavorite = act.onRemoveFavorite
    // La biblioteca se lee del store (hard rule 3): el ★ de cada fila y la lista de favoritos
    // pintan el mismo Flow que la pantalla «Biblioteca de rutas», así que las dos superficies no
    // se pueden desdar (norma dura 3).
    val library by RouteLibraryStore.data.collectAsState()
    TopBar("Buscar destino", { screen = PhoneUiScreen.Main })

    Section("Buscar lugar") {
        // The field is a **keyboard door**: `●` focuses it and the phone's keyboard
        // opens. Writing with gloves does not exist, so the door that matters is
        // the correction of the word the dictation left in the field, and without
        // focus the field cannot be corrected with the remote.
        val fieldFocus = remember { FocusRequester() }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Lugar (Places Autocomplete)") },
                modifier = Modifier
                    .weight(1f)
                    .remoteUiTarget(RemoteUiKeys.SEARCH_FIELD, "Campo de búsqueda", {
                        fieldFocus.requestFocus()
                    })
                    .focusRequester(fieldFocus)
                    .remoteUiRing(RemoteUiKeys.SEARCH_FIELD, KoveShape.FIELD.dp),
            )
            OutlinedButton(
                onClick = onVoiceSearch,
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.PILL_VOICE, "Voz para buscar", onVoiceSearch)
                    .remoteUiRing(RemoteUiKeys.PILL_VOICE, KoveShape.FIELD.dp),
            ) { Text("Voz") }
        }

        // The Google Maps quick row for a bike stop: one press writes the query
        // and the debounced autocomplete fires, so the rider types nothing.
        // The row is **lazy**: it has 11 chips and the phone composes ~5, so the
        // chips outside the viewport are not in the ring until ◀▶ bring them in
        // (the scroll door, see `TODO-mando-ui.md` P1). The label **is** the key
        // (the shared quick-chip family), so the ring walks the chip being read.
        val chipsState = rememberLazyListState()
        RemoteUiLazyRow(
            RemoteUiKeys.SECTION_CHIPS,
            "chips de paradas",
            chipsState,
            rowsOf = {
                RemoteUiKeys.rowsOfQuickChips(
                    PlacesSearch.QUICK_CHIPS.map { it.first },
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(KoveSize.CHIP_ROW.dp),
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
        ) {
            items(PlacesSearch.QUICK_CHIPS) { (label, _) ->
                OutlinedButton(
                    onClick = { query = label },
                    shape = RoundedCornerShape(KoveShape.PILL.dp),
                    modifier = Modifier
                        .remoteUiTarget(label, label, { query = label })
                        .remoteUiRing(label, KoveShape.PILL.dp),
                ) { Text(label, fontSize = KoveSp.BODY.sp) }
            }
        }
        RemoteUiScrollHint(chipsState, night, "chips")

        // Con el campo vacío, la lista de **favoritos** (Todo T1.2): los lugares que el rider
        // guardó con ★. Pulsar el nombre los añade al track (la misma puerta que el `Añadir` de
        // un resultado, con sus coordenadas registradas), y su ✕ los quita. La lista es **lazy**
        // por la misma regla que los resultados, y su puerta de scroll conoce sus filas
        // (`rowsOfFavorites`: nombre + ✕).
        if (query.isBlank()) {
            val favsState = rememberLazyListState()
            RemoteUiLazyColumn(
                RemoteUiKeys.SECTION_FAVORITES,
                "favoritos",
                favsState,
                rowsOf = { RemoteUiKeys.rowsOfFavorites(library.favorites) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = KoveScroll.PAGE_WIDE.dp),
                verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
            ) {
                items(library.favorites) { f ->
                    val rowKey = RemoteUiKeys.favRow(f.name)
                    val delKey = RemoteUiKeys.favDel(f.name)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .remoteUiTarget(rowKey, f.name, { onUseFavorite(f.name) })
                            .remoteUiRing(rowKey, KoveShape.CARD.dp)
                            .clickable { onUseFavorite(f.name) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(f.name, fontWeight = FontWeight.Bold, fontSize = KoveSp.CARD.sp)
                        }
                        OutlinedButton(
                            onClick = { onRemoveFavorite(f.name) },
                            modifier = Modifier
                                .remoteUiTarget(delKey, "Quitar ${f.name}", { onRemoveFavorite(f.name) })
                                .remoteUiRing(delKey, KoveShape.FIELD.dp),
                        ) { Text("✕") }
                    }
                }
            }
            RemoteUiScrollHint(favsState, night, "favoritos")
            Text(
                if (library.favorites.isEmpty()) "Sin favoritos todavía: pulsa ★ en un resultado para guardarlos."
                else "Pulsa un favorito para añadirlo al track; ✕ lo quita.",
                fontSize = KoveSp.META.sp,
            )
        } else {
            // The results as a **lazy** list, not as the `forEach` this screen used:
            // inside the screen's `verticalScroll` every row is composed, so the ring
            // walked rows below the fold the rider cannot see, and `●` added a stop
            // nobody was looking at. Here the rows outside the card are not composed,
            // and the door of `SECTION_RESULTS` brings them in.
            //
            // `●` on a row is the press the row gets with a thumb: **añadir al track**,
            // the same press as its `Añadir`, so the row carries `res::<placeId>`. El `★` es
            // la otra puerta de la fila (guardar/quitar de favoritos, Todo T1.2), con su clave
            // propia (`res-fav::…`) porque su acción no es la de la fila.
            val resultsState = rememberLazyListState()
            RemoteUiLazyColumn(
                RemoteUiKeys.SECTION_RESULTS,
                "resultados",
                resultsState,
                // Two keys per row: the row (`res::…`, añadir al track) and its star
                // (`res-fav::…`, favoritos). The `Añadir` button carries no key: it is the
                // row's own press, and the ring walks the row it is drawn on.
                rowsOf = {
                    RemoteUiKeys.rowsOfResults(
                        predictions,
                        starRung = false,
                        favRung = true,
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = KoveScroll.PAGE_WIDE.dp),
                verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
            ) {
                items(predictions) { p ->
                    val rowKey = RemoteUiKeys.resRow(p.placeId)
                    val favKey = RemoteUiKeys.resFav(p.placeId)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .remoteUiTarget(rowKey, p.primary, { onAddToRoute(p) })
                            .remoteUiRing(rowKey, KoveShape.CARD.dp)
                            .clickable { onAddToRoute(p) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    p.primary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = KoveSp.CARD.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                // Google Maps shows how far each result is.
                                val d = p.distanceLabel()
                                if (d.isNotEmpty()) {
                                    Text(d, fontSize = KoveSp.BODY.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp)) {
                                Text(p.secondary, fontSize = KoveSp.BODY.sp, modifier = Modifier.weight(1f))
                                val c = p.categoryLabel()
                                if (c.isNotEmpty()) Text(c, fontSize = KoveSp.BODY.sp)
                            }
                        }
                        // El ★: guarda o quita el resultado de favoritos. El estado que pinta lo
                        // da RouteLibraryStore.data (hard rule 3), no el valor de la pulsación.
                        OutlinedButton(
                            onClick = { onToggleFavorite(p) },
                            modifier = Modifier
                                .remoteUiTarget(favKey, if (RouteLibrary.isFavorite(library, p.placeId))
                                    "Quitar ${p.primary} de favoritos" else "Guardar ${p.primary} en favoritos",
                                    { onToggleFavorite(p) })
                                .remoteUiRing(favKey, KoveShape.FIELD.dp),
                        ) { Text(if (RouteLibrary.isFavorite(library, p.placeId)) "★" else "☆") }
                        OutlinedButton(onClick = { onAddToRoute(p) }) { Text("Añadir") }
                    }
                }
            }
            RemoteUiScrollHint(resultsState, night, "resultados")
            if (predictions.isEmpty()) {
                Text("Sin coincidencias…", fontSize = KoveSp.BODY.sp)
            }
        }
    }

    Section("Waypoints añadidos") {
        // Waypoints added from the predictions, in order (last = final
        // destination): sortable with arrows, invertible, and one press
        // away from following the route.
        if (route.isEmpty()) {
            Text("Ninguno todavía: pulsa «Añadir» en los resultados.", fontSize = KoveSp.BODY.sp)
        }
        // The list is **lazy** for the same reason as the results: with the plain
        // `forEach` inside the screen's scroll, every waypoint was composed, so the
        // ring walked rows below the fold. The arrows register **only when they are
        // enabled** (the first row has no `↑`, the last no `↓`): `rowsOfWaypoints`
        // describes the rows as they are drawn, and a ring on a disabled arrow
        // would press nothing, so the rider reads a ring that answers nothing.
        val wayState = rememberLazyListState()
        RemoteUiLazyColumn(
            RemoteUiKeys.SECTION_WAYPOINTS,
            "paradas del menú",
            wayState,
            rowsOf = { RemoteUiKeys.rowsOfWaypoints(route) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = KoveScroll.PAGE.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            itemsIndexed(route) { i, p ->
                val upKey = RemoteUiKeys.wayUp(p.placeId)
                val downKey = RemoteUiKeys.wayDown(p.placeId)
                val delKey = RemoteUiKeys.wayDel(p.placeId)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${i + 1}. ${p.primary}",
                        modifier = Modifier.weight(1f),
                        fontSize = KoveSp.BODY.sp,
                    )
                    OutlinedButton(
                        onClick = { onMoveUp(p) },
                        enabled = i > 0,
                        modifier = if (i > 0) {
                            Modifier
                                .remoteUiTarget(upKey, "Subir ${p.primary}", { onMoveUp(p) })
                                .remoteUiRing(upKey, KoveShape.FIELD.dp)
                        } else Modifier,
                    ) { Text("↑") }
                    OutlinedButton(
                        onClick = { onMoveDown(p) },
                        enabled = i < route.lastIndex,
                        modifier = if (i < route.lastIndex) {
                            Modifier
                                .remoteUiTarget(downKey, "Bajar ${p.primary}", { onMoveDown(p) })
                                .remoteUiRing(downKey, KoveShape.FIELD.dp)
                        } else Modifier,
                    ) { Text("↓") }
                    OutlinedButton(
                        onClick = { onRemoveFromRoute(p) },
                        modifier = Modifier
                            .remoteUiTarget(delKey, "Quitar ${p.primary}", { onRemoveFromRoute(p) })
                            .remoteUiRing(delKey, KoveShape.FIELD.dp),
                    ) { Text("✕") }
                }
            }
        }
        RemoteUiScrollHint(wayState, night, "paradas")
        Text("El último es el destino final; ↑ ↓ ordenan, ✕ quita.", fontSize = KoveSp.META.sp)
        // `Seguir` is the same control as the card's, so it is the same key
        // (`card-start`): the ring the rider reads on the phone is the ring the
        // panel paints, and the label is the word of this screen.
        val canStart = route.isNotEmpty() && !navRunning
        val startAction: () -> Unit = {
            onStartNav(false, speed)
            // `Seguir` es el final de la búsqueda: la ruta se pinta
            // sobre las carreteras en el mapa del SDK, así que la pantalla
            // entrega al rider al mapa (el mismo que abre el tile «Mapa»)
            // en cuanto arranca la guía, no en esta lista de resultados.
            onShowMap()
        }
        Button(
            onClick = startAction,
            enabled = canStart,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (canStart) {
                        Modifier
                            .remoteUiTarget(RemoteUiKeys.CARD_START, "Seguir", startAction)
                            .remoteUiRing(RemoteUiKeys.CARD_START, KoveShape.FIELD.dp)
                    } else Modifier,
                ),
        ) { Text("Seguir") }
        val canInvert = route.size > 1
        OutlinedButton(
            onClick = onInvertRoute,
            enabled = canInvert,
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (canInvert) {
                        Modifier
                            .remoteUiTarget(RemoteUiKeys.MAIN_INVERT, "Invertir orden", onInvertRoute)
                            .remoteUiRing(RemoteUiKeys.MAIN_INVERT, KoveShape.FIELD.dp)
                    } else Modifier,
                ),
        ) { Text("Invertir orden (invierte el rumbo de la lista)") }
        if (navRunning) {
            Text("Navegando · $navStatus", fontWeight = FontWeight.Bold, fontSize = KoveSp.BODY.sp)
            Text(tbtLine(tbt.distanceToStepMeters, tbt.road, tbt.remainingMeters, tbt.remainingSeconds))
        }
    }
}
