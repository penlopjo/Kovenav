package es.penlopjo.kovenav.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.Item
import es.penlopjo.kovenav.core.ItemState
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.Maintenance
import es.penlopjo.kovenav.core.MaintenanceStore
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.StoreData
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import java.time.LocalDate

/**
 * **Mantenimiento** (Todo T2.7, receta B del rider: pantalla propia del menú): elementos con
 * intervalo editable, «Hecho hoy» y alta de elementos propios. Sale de `PhoneUi.kt` por la regla
 * dura 9 (una pantalla del rider = un fichero).
 *
 * Las reglas viven en core ([Maintenance] puro y [MaintenanceStore] persistencia): aquí solo se
 * pintan las filas y se registran sus claves (`maint/…`, sólo de teléfono — el menú nunca se
 * espeja). Los elementos y los contadores se leen de [MaintenanceStore.data] (norma dura 3: la
 * pantalla no guarda el mantenimiento, lo lee), y el odómetro efectivo se calcula con
 * [Maintenance.odoKm] a partir del estado en vivo (BLE conectado y lectura) — la misma mesa que
 * leen el watcher y el aviso al conectar.
 *
 * Los intervalos **no se inventan**: los elementos nacen con intervalo 0 («sin ajustar») y el
 * rider pone los km reales del fabricante. El estado transitorio (qué elemento edita su
 * intervalo, el nombre del elemento nuevo) vive en `remember`: al salir de la pantalla se cae, y
 * un campo abierto no vuelve al entrar.
 */
@Composable
internal fun PhoneUiMaintenanceScreen(
    form: PhoneUiForm,
) {
    var screen by form.screen
    val context = LocalContext.current
    // El mantenimiento se lee del store (norma dura 3): la pantalla no tiene copia, solo la pinta.
    val data by MaintenanceStore.data.collectAsState()
    // El estado en vivo del odómetro efectivo (la misma mesa que el watcher y el aviso).
    val bike by KoveState.bike.collectAsState()
    val bleConnected by KoveState.bleConnected.collectAsState()
    val odo = Maintenance.odoKm(bleConnected, bike.odometer, data.baseKm, data.gpsKm)
    // Estado transitorio: qué elemento edita su intervalo (null = nadie) y el nombre del nuevo.
    var editing by remember { mutableStateOf<String?>(null) }
    var editText by remember { mutableStateOf("") }
    var newName by remember { mutableStateOf("") }
    TopBar("Mantenimiento", { screen = PhoneUiScreen.Main })

    Section("Elementos") {
        data.items.forEach { item ->
            ItemRow(
                item = item,
                odo = odo,
                editing = item.name == editing,
                editText = editText,
                onEditText = { editText = it },
                onStartEdit = {
                    editing = item.name
                    editText = if (item.intervalKm > 0) item.intervalKm.toInt().toString() else ""
                },
                onEditDone = {
                    val km = editText.replace(',', '.').toDoubleOrNull() ?: 0.0
                    MaintenanceStore.setInterval(context, item.name, km)
                    editing = null
                },
                onEditCancel = { editing = null },
                onDoneToday = {
                    MaintenanceStore.markDone(context, item.name, odo, LocalDate.now().toString())
                },
            )
        }
        // Alta de un elemento propio: campo (puerta de teclado, la misma regla que
        // `SEARCH_FIELD`/`LIB_NAME`) + `Añadir`. Un nombre vacío o repetido no cambia nada
        // (lo dice [MaintenanceStore.addItem] en el log).
        val newFocus = remember { FocusRequester() }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                value = newName,
                onValueChange = { newName = it },
                label = { Text("Nombre del elemento") },
                modifier = Modifier
                    .weight(1f)
                    .remoteUiTarget(RemoteUiKeys.MAINT_NEW_FIELD, "Nombre del elemento", { newFocus.requestFocus() })
                    .focusRequester(newFocus)
                    .remoteUiRing(RemoteUiKeys.MAINT_NEW_FIELD, KoveShape.FIELD.dp),
            )
            Button(
                onClick = {
                    MaintenanceStore.addItem(context, newName)
                    newName = ""
                },
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.MAINT_NEW_ADD, "Añadir el elemento", {
                        MaintenanceStore.addItem(context, newName)
                        newName = ""
                    })
                    .remoteUiRing(RemoteUiKeys.MAINT_NEW_ADD, KoveShape.FIELD.dp),
            ) { Text("Añadir") }
        }
        Text(
            "Los elementos nacen sin intervalo: pon los km reales del fabricante (no se inventan).",
            fontSize = KoveSp.META.sp,
        )
    }

    Section("Odómetro") {
        Text(odoLine(data, odo, bleConnected), fontSize = KoveSp.BODY.sp)
        Text(
            "Con la moto conectada manda la lectura del dash; sin BLE, la base persistida más los km GPS del hueco (al volver el BLE se reconcilian sin contar doble).",
            fontSize = KoveSp.META.sp,
        )
    }
}

/** La fila de un elemento: nombre, estado, detalle y sus botones. Mientras se edita el
 *  intervalo, la fila es el campo + `Guardar` + `Cancelar` (los otros botones no están pintados y
 *  el anillo no puede caminar sobre ellos — la misma regla que la confirmación de la biblioteca). */
@Composable
private fun ItemRow(
    item: Item,
    odo: Double,
    editing: Boolean,
    editText: String,
    onEditText: (String) -> Unit,
    onStartEdit: () -> Unit,
    onEditDone: () -> Unit,
    onEditCancel: () -> Unit,
    onDoneToday: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
        ) {
            Text(item.name, fontWeight = FontWeight.Bold, fontSize = KoveSp.CARD.sp, modifier = Modifier.weight(1f))
            Text(stateWord(item, odo), fontSize = KoveSp.META.sp)
        }
        Text(detailLine(item, odo), fontSize = KoveSp.META.sp)
        if (editing) {
            val kmFocus = remember(item.name) { FocusRequester() }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
            ) {
                TextField(
                    value = editText,
                    onValueChange = onEditText,
                    label = { Text("Km del intervalo") },
                    modifier = Modifier
                        .weight(1f)
                        .remoteUiTarget(RemoteUiKeys.maintKmField(item.name), "Km del intervalo de ${item.name}", {
                            kmFocus.requestFocus()
                        })
                        .focusRequester(kmFocus)
                        .remoteUiRing(RemoteUiKeys.maintKmField(item.name), KoveShape.FIELD.dp),
                )
                OutlinedButton(
                    onClick = onEditDone,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.maintKmSave(item.name), "Guardar el intervalo", onEditDone)
                        .remoteUiRing(RemoteUiKeys.maintKmSave(item.name), KoveShape.FIELD.dp),
                ) { Text("Guardar") }
                OutlinedButton(
                    onClick = onEditCancel,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.maintKmCancel(item.name), "Cancelar el intervalo", onEditCancel)
                        .remoteUiRing(RemoteUiKeys.maintKmCancel(item.name), KoveShape.FIELD.dp),
                ) { Text("Cancelar") }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
            ) {
                // «Hecho hoy» registra el odómetro de ahora y el día de hoy (la regla y el log
                // viven en MaintenanceStore.markDone). Se registra **siempre**: con el odómetro a
                // 0 la puerta lo dice en el log, y un botón deshabilitado con anillo encima sería
                // una pulsación que no responde (la regla de la biblioteca).
                OutlinedButton(
                    onClick = onDoneToday,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.maintDone(item.name), "Hecho hoy ${item.name}", onDoneToday)
                        .remoteUiRing(RemoteUiKeys.maintDone(item.name), KoveShape.FIELD.dp),
                ) { Text("Hecho hoy") }
                OutlinedButton(
                    onClick = onStartEdit,
                    modifier = Modifier
                        .remoteUiTarget(RemoteUiKeys.maintKm(item.name), "Intervalo de ${item.name}", onStartEdit)
                        .remoteUiRing(RemoteUiKeys.maintKm(item.name), KoveShape.FIELD.dp),
                ) { Text("Intervalo") }
            }
        }
    }
}

/** La palabra de estado que lee el rider: sin intervalo no hay juicio que dar. */
private fun stateWord(item: Item, odo: Double): String = when (Maintenance.state(item, odo)) {
    ItemState.UNKNOWN -> "sin ajustar"
    ItemState.OK -> "al día"
    ItemState.DUE_SOON -> "pronto"
    ItemState.DUE -> "¡toca!"
}

/** El detalle de la fila: cada cuánto, el último hacer y lo que lleva desde entonces. */
private fun detailLine(item: Item, odo: Double): String {
    val last =
        if (item.lastDoneDay.isEmpty()) "nunca hecho"
        else "último ${item.lastDoneDay} (${kmLabel(item.lastDoneKm)})"
    return if (item.intervalKm <= 0.0) "$last · sin intervalo"
    else "cada ${kmLabel(item.intervalKm)} km · $last · lleva ${kmLabel(Maintenance.sinceLastDone(item, odo))} km"
}

/** La línea del odómetro efectivo y de dónde viene. */
private fun odoLine(data: StoreData, odo: Double, bleConnected: Boolean): String {
    val live = if (bleConnected) "lectura del dash vigente" else "sin BLE: base + km GPS del hueco"
    return "Odómetro: ${kmLabel(odo)} ($live) · base ${kmLabel(data.baseKm)} · GPS ${kmLabel(data.gpsKm)}"
}

private fun kmLabel(km: Double): String = "%.0f km".format(km)