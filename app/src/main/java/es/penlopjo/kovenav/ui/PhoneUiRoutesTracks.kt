package es.penlopjo.kovenav.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import java.util.Date
import es.penlopjo.kovenav.core.GpxKml
import es.penlopjo.kovenav.core.OffroadWatcher
import es.penlopjo.kovenav.core.MapTrackStore
import es.penlopjo.kovenav.core.RemoteUiTrackKeys
import es.penlopjo.kovenav.core.TrackGuideStore
import es.penlopjo.kovenav.core.colorWord
import es.penlopjo.kovenav.core.widthWord
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveSp

/**
 * **Tracks del mapa** (la sección de las capas GPX de la pantalla «Rutas y tracks»; Todo Fase D,
 * D5): ficheros GPX que el rider pinta sobre la carta, **conviviendo con la ruta activa** (las
 * tracks se dibujan debajo de la carretera; la carta no se escribe nunca por su cuenta, norma dura
 * 6). Sale de `PhoneUiRoutes.kt` por la regla dura 9 (una pantalla del rider = un fichero, una
 * sección = su fichero).
 *
 * Las reglas viven en core ([MapTrackStore] y [MapTracks]): aquí solo se pintan las filas y se
 * registran sus claves (`trk/…`, sólo de teléfono — el menú nunca se espeja, y la TFT no pinta el
 * gestor). El estado se lee de [MapTrackStore.tracks] (hard rule 3: la pantalla no guarda las
 * tracks, las lee — el mismo Flow que pintan el overlay del móvil y la TFT). El estado transitorio
 * de la fila (la confirmación del `✕`) vive en `remember`: al salir de la pantalla se cae, y una
 * confirmación abierta no vuelve al entrar.
 *
 * Los chips de estilo (**tocar** cicla la mesa: color → siguiente color, grosor → siguiente
 * grosor, transparencia → siguiente paso) no llevan picker: la misma decisión que el ciclo `🌙`
 * del modo noche. Las palabras de los chips ([colorWord], [widthWord]) son las que lee el rider,
 * la misma mesa que la línea de log del store (norma dura 5).
 */
@Composable
internal fun RoutesTracksSection(
    form: PhoneUiForm,
    act: PhoneUiActions,
    night: Boolean,
) {
    // Las puertas vienen en [PhoneUiActions]; el estado de las tracks se lee del store.
    val onImportTrackUri = act.onImportTrackUri
    val onToggleTrackVisible = act.onToggleTrackVisible
    val onToggleTrackInverted = act.onToggleTrackInverted
    val onCycleTrackStyle = act.onCycleTrackStyle
    val onRemoveTrack = act.onRemoveTrack
    val onFollowTrack = act.onFollowTrack
    val tracks by MapTrackStore.tracks.collectAsState()
    // La track que se sigue (Todo §3.2): la fila dice «Seguir» o «Dejar» según la mesa.
    val following by TrackGuideStore.activeId.collectAsState()
    // Estado transitorio de la fila: la confirmación del ✕ (como la biblioteca). `remember` (no
    // `form`): al salir de la pantalla se cae, y una pregunta abierta no vuelve al entrar.
    var confirming by remember { mutableStateOf<String?>(null) }
    // El selector de ficheros del teléfono: `Importar GPX` abre el documento y la puerta lee el
    // fichero elegido (la lectura y el parseo viven en la puerta, en Dispatchers.Default).
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { onImportTrackUri(it) }
    }

    Section("Tracks del mapa") {
        Text(
            "Capas GPX que se pintan sobre la carta, debajo de la ruta activa. Importa un fichero " +
                "GPX y aparecerá aquí: puedes esconderla, invertirla, cambiar su estilo y borrarla. " +
                "La carta no se toca.",
            fontSize = KoveSp.META.sp,
        )
        val importAction: () -> Unit = { importLauncher.launch(arrayOf("*/*")) }
        Button(
            onClick = importAction,
            modifier = Modifier
                .remoteUiTarget(RemoteUiTrackKeys.TRK_IMPORT, "Importar GPX", importAction)
                .remoteUiRing(RemoteUiTrackKeys.TRK_IMPORT, KoveShape.FIELD.dp),
        ) { Text("Importar GPX") }
        if (tracks.isEmpty()) {
            Text(
                "Aún no hay tracks: importa un fichero GPX de arriba.",
                fontSize = KoveSp.BODY.sp,
            )
        } else {
            // La lista es **lazy** por la misma regla que la biblioteca: con un `forEach` dentro
            // del scroll de la pantalla, el anillo caminaría por filas bajo el pliegue que el
            // rider no ve. `rowsOfTracks` describe la fila como está pintada (la confirmación del
            // ✕ cambia sus botones), así que el anillo nunca pisa un botón que no está ahí.
            val trkState = rememberLazyListState()
            RemoteUiLazyColumn(
                RemoteUiTrackKeys.SECTION_TRACKS,
                "tracks del mapa",
                trkState,
                rowsOf = { RemoteUiTrackKeys.rowsOfTracks(tracks, confirming) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = KoveScroll.PAGE.dp),
                verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
            ) {
                items(tracks) { t ->
                    if (t.id == confirming) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
                        ) {
                            Text("¿Borrar «${t.name}» del mapa?", modifier = Modifier.weight(1f), fontSize = KoveSp.BODY.sp)
                            OutlinedButton(
                                onClick = { confirming = null },
                                modifier = Modifier
                                    .remoteUiTarget(RemoteUiTrackKeys.trkDelNo(t.id), "No borrar", { confirming = null })
                                    .remoteUiRing(RemoteUiTrackKeys.trkDelNo(t.id), KoveShape.FIELD.dp),
                            ) { Text("No") }
                            Button(
                                onClick = {
                                    onRemoveTrack(t.id)
                                    confirming = null
                                },
                                modifier = Modifier
                                    .remoteUiTarget(RemoteUiTrackKeys.trkDelYes(t.id), "Borrar ${t.name}", {
                                        onRemoveTrack(t.id)
                                        confirming = null
                                    })
                                    .remoteUiRing(RemoteUiTrackKeys.trkDelYes(t.id), KoveShape.FIELD.dp),
                            ) { Text("Sí") }
                        }
                    } else {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(t.name, fontWeight = FontWeight.Bold, fontSize = KoveSp.CARD.sp)
                            Text(
                                buildString {
                                    append("${t.points.size} punto(s) · ")
                                    append(if (t.visible) "en el mapa" else "escondida")
                                    if (t.inverted) append(" · invertida")
                                },
                                fontSize = KoveSp.META.sp,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
                            ) {
                                // Las acciones: esconder/mostrar, invertir el sentido y borrar
                                // (con confirmación). Cada una es su clave de anillo.
                                OutlinedButton(
                                    onClick = { onToggleTrackVisible(t.id, !t.visible) },
                                    modifier = Modifier
                                        .remoteUiTarget(
                                            RemoteUiTrackKeys.trkEye(t.id),
                                            if (t.visible) "Esconder ${t.name} del mapa" else "Volver a pintar ${t.name} en el mapa",
                                            { onToggleTrackVisible(t.id, !t.visible) },
                                        )
                                        .remoteUiRing(RemoteUiTrackKeys.trkEye(t.id), KoveShape.FIELD.dp),
                                ) { Text(if (t.visible) "Esconder" else "Mostrar") }
                                OutlinedButton(
                                    onClick = { onToggleTrackInverted(t.id, !t.inverted) },
                                    modifier = Modifier
                                        .remoteUiTarget(
                                            RemoteUiTrackKeys.trkInv(t.id),
                                            if (t.inverted) "Volver al sentido original de ${t.name}" else "Invertir el sentido de ${t.name}",
                                            { onToggleTrackInverted(t.id, !t.inverted) },
                                        )
                                        .remoteUiRing(RemoteUiTrackKeys.trkInv(t.id), KoveShape.FIELD.dp),
                                ) { Text("⇅") }
                                OutlinedButton(
                                    onClick = { onFollowTrack(t.id) },
                                    modifier = Modifier
                                        .remoteUiTarget(
                                            RemoteUiTrackKeys.trkFollow(t.id),
                                            if (following == t.id) "Dejar de seguir ${t.name}" else "Seguir ${t.name} con la guía turn-by-turn",
                                            { onFollowTrack(t.id) },
                                        )
                                        .remoteUiRing(RemoteUiTrackKeys.trkFollow(t.id), KoveShape.FIELD.dp),
                                ) { Text(if (following == t.id) "Dejar" else "Seguir") }
                                OutlinedButton(
                                    onClick = { confirming = t.id },
                                    modifier = Modifier
                                        .remoteUiTarget(RemoteUiTrackKeys.trkDel(t.id), "Borrar ${t.name}", { confirming = t.id })
                                        .remoteUiRing(RemoteUiTrackKeys.trkDel(t.id), KoveShape.FIELD.dp),
                                ) { Text("✕") }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
                            ) {
                                // Los chips de estilo: tocarlos cicla la mesa (color, grosor,
                                // transparencia), sin picker. La palabra del chip es la que lee
                                // el rider (la misma mesa que la línea de log del store).
                                OutlinedButton(
                                    onClick = { onCycleTrackStyle(t.id, MapTrackStore.StyleAxis.COLOR) },
                                    modifier = Modifier
                                        .remoteUiTarget(RemoteUiTrackKeys.trkColor(t.id), "Color de ${t.name}", {
                                            onCycleTrackStyle(t.id, MapTrackStore.StyleAxis.COLOR)
                                        })
                                        .remoteUiRing(RemoteUiTrackKeys.trkColor(t.id), KoveShape.FIELD.dp),
                                ) { Text(colorWord(t.style.color)) }
                                OutlinedButton(
                                    onClick = { onCycleTrackStyle(t.id, MapTrackStore.StyleAxis.WIDTH) },
                                    modifier = Modifier
                                        .remoteUiTarget(RemoteUiTrackKeys.trkWidth(t.id), "Grosor de ${t.name}", {
                                            onCycleTrackStyle(t.id, MapTrackStore.StyleAxis.WIDTH)
                                        })
                                        .remoteUiRing(RemoteUiTrackKeys.trkWidth(t.id), KoveShape.FIELD.dp),
                                ) { Text(widthWord(t.style.width)) }
                                OutlinedButton(
                                    onClick = { onCycleTrackStyle(t.id, MapTrackStore.StyleAxis.ALPHA) },
                                    modifier = Modifier
                                        .remoteUiTarget(RemoteUiTrackKeys.trkAlpha(t.id), "Transparencia de ${t.name}", {
                                            onCycleTrackStyle(t.id, MapTrackStore.StyleAxis.ALPHA)
                                        })
                                        .remoteUiRing(RemoteUiTrackKeys.trkAlpha(t.id), KoveShape.FIELD.dp),
                                ) { Text("${t.style.alpha.percent} %") }
                            }
                        }
                    }
                }
            }
        }
    }

    // Pistas offroad sobre la carta OSM (rider 2026-12-30): la mesa es OffroadWatcher (receta D)
    // y la fila importa la pista como track por MapTrackStore.importText (norma dura 6: toda
    // escritura de track pasa por la puerta del store, con su línea de log).
    val offroad by OffroadWatcher.state.collectAsState()
    val offroadCtx = LocalContext.current
    Section("Pistas offroad (carta OSM)") {
        Text(
            "Busca pistas (highway=track y senderos sin asfaltar) en la zona .map descargada, " +
                "alrededor de tu posición. Toca una fila para importarla como track y poder " +
                "guiarla paso a paso.",
            fontSize = KoveSp.META.sp,
        )
        val searchAction: () -> Unit = { OffroadWatcher.search() }
        Button(
            onClick = searchAction,
            modifier = Modifier
                .remoteUiTarget(RemoteUiTrackKeys.TRK_OFFROAD_SEARCH, "Buscar pistas", searchAction)
                .remoteUiRing(RemoteUiTrackKeys.TRK_OFFROAD_SEARCH, KoveShape.FIELD.dp),
        ) { Text(if (offroad.busy) "Buscando…" else "Buscar pistas offroad") }
        offroad.error?.let { err ->
            Text(err, fontSize = KoveSp.META.sp, color = kovePalNow(night).warn)
        }
        if (!offroad.busy && offroad.error == null && offroad.results.isEmpty() && offroad.visible) {
            Text(
                "Ninguna pista cerca: la zona .map no trae ways offroad en este cuadro.",
                fontSize = KoveSp.META.sp,
            )
        }
        offroad.results.forEachIndexed { i, f ->
            val addKey = RemoteUiTrackKeys.trkOffroadAdd(i)
            val addAction: () -> Unit = {
                val gpx = GpxKml.buildGpx(
                    f.track.pts.map { GpxKml.Point(it[0], it[1], f.label) },
                    Date(),
                )
                MapTrackStore.importText(offroadCtx, "Pista offroad ${i + 1}", gpx)
            }
            OutlinedButton(
                onClick = addAction,
                modifier = Modifier
                    .remoteUiTarget(addKey, f.label, addAction)
                    .remoteUiRing(addKey, KoveShape.FIELD.dp),
            ) { Text("${f.label} · Añadir como track") }
        }
    }
}
