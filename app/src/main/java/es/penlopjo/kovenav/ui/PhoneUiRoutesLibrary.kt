package es.penlopjo.kovenav.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue


import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.RouteLibraryStore
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveScroll
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * **Biblioteca** (la sección de la biblioteca de la pantalla «Rutas y tracks»; Todo T1.2): guardar la
 * carta actual con un nombre, cargar una entrada guardada (sustituye la carta por
 * `RouteOps.replaceRoute`), renombrar, borrar **con confirmación** y exportar su GPX. Aquí viven
 * también los **favoritos** (los lugares guardados con ★): la biblioteca es donde el rider busca
 * lo guardado, así que la lista de favoritos se pinta en esta sección y no en la búsqueda. Sale de
 * `PhoneUi.kt` por la regla dura 9 (una pantalla del rider = un fichero).
 *
 * Las reglas viven en core ([RouteLibrary] y [RouteLibraryStore]): aquí solo se pintan las filas
 * y se registran sus claves (`lib/…`, sólo de teléfono — el menú nunca se espeja). El estado de la
 * biblioteca se lee de [RouteLibraryStore.data] (hard rule 3: la pantalla no guarda la biblioteca,
 * la lee), y el estado transitorio de la fila (la confirmación del `✕`, el campo de renombrar)
 * vive en `remember`: al salir de la pantalla se cae, y una confirmación abierta no vuelve al
 * entrar.
 *
 * El campo del nombre y el de renombrar son **puertas de teclado** (`●` los enfoca y abre el
 * teclado del teléfono), la misma puerta que [RemoteUiKeys.SEARCH_FIELD]: escribir con guantes no
 * existe, y sin foco el campo no se puede corregir con el mando.
 */
@Composable
internal fun RoutesLibrarySection(
    form: PhoneUiForm,
    act: PhoneUiActions,
    night: Boolean,
    route: List<Prediction>,
) {
    // Las puertas vienen en [PhoneUiActions]; los nombres se quedan como la pantalla los escribió.
    val onSaveRoute = act.onSaveRoute
    val onLoadRoute = act.onLoadRoute
    val onDeleteRoute = act.onDeleteRoute
    val onRenameRoute = act.onRenameRoute
    val onExportEntryGpx = act.onExportEntryGpx
    // La biblioteca se lee del store (hard rule 3): la pantalla no tiene copia, solo la pinta.
    val library by RouteLibraryStore.data.collectAsState()
    // Estado transitorio de la fila: la confirmación del ✕ y el campo de renombrar. Mutuamente
    // excluyentes por fila (abrir una cierra la otra), y `remember` (no `form`): al salir de la
    // pantalla se caen, y una pregunta abierta no vuelve al entrar.
    var confirming by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var routeName by remember { mutableStateOf("") }

    Section("Guardar la ruta actual") {
        // El campo es una puerta de teclado (la misma regla que SEARCH_FIELD): ● lo enfoca y el
        // teclado del teléfono abre; la label es la palabra que el rider ve.
        val nameFocus = remember { FocusRequester() }
        val saveAction: () -> Unit = { if (onSaveRoute(routeName)) routeName = "" }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = routeName,
                onValueChange = { routeName = it },
                label = { Text("Nombre de la ruta") },
                modifier = Modifier
                    .weight(1f)
                    .remoteUiTarget(RemoteUiKeys.LIB_NAME, "Nombre de la ruta", { nameFocus.requestFocus() })
                    .focusRequester(nameFocus)
                    .remoteUiRing(RemoteUiKeys.LIB_NAME, KoveShape.FIELD.dp),
            )
            // `Guardar` se registra **siempre**: sin ruta o sin nombre, la puerta lo dice en el
            // log (hard rule 5: una puerta sin línea no se puede comprobar en campo), y un botón
            // deshabilitado con anillo encima sería una pulsación que no responde.
            Button(
                onClick = saveAction,
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.LIB_SAVE, "Guardar la ruta actual", saveAction)
                    .remoteUiRing(RemoteUiKeys.LIB_SAVE, KoveShape.FIELD.dp),
            ) { Text("Guardar") }
        }
        Text(
            if (route.isEmpty()) "La ruta está vacía: añade paradas en la búsqueda."
            else "La ruta actual: ${route.size} parada(s). Al guardar con un nombre ya usado, sus paradas se sustituyen.",
            fontSize = KoveSp.META.sp,
        )
    }

    Section("Rutas guardadas") {
        if (library.entries.isEmpty()) {
            Text("Aún no hay rutas guardadas: guarda la ruta actual de arriba.", fontSize = KoveSp.BODY.sp)
        }
        // La lista es **lazy** por la misma regla que los waypoints de Gestión de tracks: con un
        // `forEach` dentro del scroll de la pantalla, el anillo caminaría por filas bajo el pliegue
        // que el rider no ve. `rowsOfLibrary` describe la fila como está pintada (confirmación o
        // renombrar cambian sus botones), así que el anillo nunca pisa un botón que no está ahí.
        val libState = rememberLazyListState()
        RemoteUiLazyColumn(
            RemoteUiKeys.SECTION_LIBRARY,
            "biblioteca de rutas",
            libState,
            rowsOf = { RemoteUiKeys.rowsOfLibrary(library.entries, confirming, renaming) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = KoveScroll.PAGE.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            items(library.entries) { e ->
                when {
                    e.id == confirming -> Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
                    ) {
                        Text("¿Borrar «${e.name}»?", modifier = Modifier.weight(1f), fontSize = KoveSp.BODY.sp)
                        OutlinedButton(
                            onClick = { confirming = null },
                            modifier = Modifier
                                .remoteUiTarget(RemoteUiKeys.libDelNo(e.id), "No borrar", { confirming = null })
                                .remoteUiRing(RemoteUiKeys.libDelNo(e.id), KoveShape.FIELD.dp),
                        ) { Text("No") }
                        Button(
                            onClick = {
                                onDeleteRoute(e.id)
                                confirming = null
                            },
                            modifier = Modifier
                                .remoteUiTarget(RemoteUiKeys.libDelYes(e.id), "Borrar ${e.name}", {
                                    onDeleteRoute(e.id)
                                    confirming = null
                                })
                                .remoteUiRing(RemoteUiKeys.libDelYes(e.id), KoveShape.FIELD.dp),
                        ) { Text("Sí") }
                    }

                    e.id == renaming -> Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
                    ) {
                        val renFocus = remember(e.id) { FocusRequester() }
                        TextField(
                            value = renameText,
                            onValueChange = { renameText = it },
                            label = { Text("Nombre nuevo") },
                            modifier = Modifier
                                .weight(1f)
                                .remoteUiTarget(RemoteUiKeys.libRenField(e.id), "Nombre nuevo de ${e.name}", {
                                    renFocus.requestFocus()
                                })
                                .focusRequester(renFocus)
                                .remoteUiRing(RemoteUiKeys.libRenField(e.id), KoveShape.FIELD.dp),
                        )
                        OutlinedButton(
                            onClick = {
                                onRenameRoute(e.id, renameText)
                                renaming = null
                            },
                            modifier = Modifier
                                .remoteUiTarget(RemoteUiKeys.libRenSave(e.id), "Guardar el nombre", {
                                    onRenameRoute(e.id, renameText)
                                    renaming = null
                                })
                                .remoteUiRing(RemoteUiKeys.libRenSave(e.id), KoveShape.FIELD.dp),
                        ) { Text("Guardar") }
                        OutlinedButton(
                            onClick = { renaming = null },
                            modifier = Modifier
                                .remoteUiTarget(RemoteUiKeys.libRenCancel(e.id), "Cancelar el nombre", { renaming = null })
                                .remoteUiRing(RemoteUiKeys.libRenCancel(e.id), KoveShape.FIELD.dp),
                        ) { Text("Cancelar") }
                    }

                    else -> Column(modifier = Modifier.fillMaxWidth()) {
                        Text(e.name, fontWeight = FontWeight.Bold, fontSize = KoveSp.CARD.sp)
                        Text(
                            "guardada ${dayLabel(e.savedAt)} · ${e.stops.size} parada(s)",
                            fontSize = KoveSp.META.sp,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
                        ) {
                            // `Cargar` sustituye la carta por la entrada (la regla y el log viven
                            // en RouteLibraryStore.loadIntoCard → RouteOps.replaceRoute).
                            OutlinedButton(
                                onClick = { onLoadRoute(e.id) },
                                modifier = Modifier
                                    .remoteUiTarget(RemoteUiKeys.libLoad(e.id), "Cargar ${e.name}", {
                                        onLoadRoute(e.id)
                                    })
                                    .remoteUiRing(RemoteUiKeys.libLoad(e.id), KoveShape.FIELD.dp),
                            ) { Text("Cargar") }
                            OutlinedButton(
                                onClick = {
                                    renaming = e.id
                                    renameText = e.name
                                    confirming = null
                                },
                                modifier = Modifier
                                    .remoteUiTarget(RemoteUiKeys.libRen(e.id), "Renombrar ${e.name}", {
                                        renaming = e.id
                                        renameText = e.name
                                        confirming = null
                                    })
                                    .remoteUiRing(RemoteUiKeys.libRen(e.id), KoveShape.FIELD.dp),
                            ) { Text("Renombrar") }
                            OutlinedButton(
                                onClick = { onExportEntryGpx(e.id) },
                                modifier = Modifier
                                    .remoteUiTarget(RemoteUiKeys.libGpx(e.id), "Exportar el GPX de ${e.name}", {
                                        onExportEntryGpx(e.id)
                                    })
                                    .remoteUiRing(RemoteUiKeys.libGpx(e.id), KoveShape.FIELD.dp),
                            ) { Text("GPX") }
                            OutlinedButton(
                                onClick = {
                                    confirming = e.id
                                    renaming = null
                                },
                                modifier = Modifier
                                    .remoteUiTarget(RemoteUiKeys.libDel(e.id), "Borrar ${e.name}", {
                                        confirming = e.id
                                        renaming = null
                                    })
                                    .remoteUiRing(RemoteUiKeys.libDel(e.id), KoveShape.FIELD.dp),
                            ) { Text("✕") }
                        }
                    }
                }
            }
        }
    }

    Section("Favoritos") {
        // Los lugares guardados con ★ (Todo T1.2): pulsar el nombre los añade al track (la misma
        // puerta que el `+` de un resultado, con sus coordenadas registradas), y su ✕ los quita.
        // La lista es **lazy** y registra `SECTION_FAVORITES` con sus filas
        // (`rowsOfFavorites`: nombre + ✕), la misma puerta de scroll que tenía en la búsqueda.
        val onUseFavorite = act.onUseFavorite
        val onRemoveFavorite = act.onRemoveFavorite
        if (library.favorites.isEmpty()) {
            Text("Sin favoritos todavía: pulsa ★ en un resultado para guardarlos.", fontSize = KoveSp.BODY.sp)
        }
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
        if (library.favorites.isNotEmpty()) {
            Text("Pulsa un favorito para añadirlo al track; ✕ lo quita.", fontSize = KoveSp.META.sp)
        }
    }
}

/** La fecha de la fila en la forma que lee el rider: «22/12/2026». El año no se esconde: una
 *  ruta guardada hace dos inviernos se reconoce por su fecha, no por su posición en la lista. */
private fun dayLabel(millis: Long): String =
    SimpleDateFormat("d/M/yyyy", Locale.getDefault()).format(Date(millis))