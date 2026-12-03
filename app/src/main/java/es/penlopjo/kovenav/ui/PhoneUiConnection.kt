package es.penlopjo.kovenav.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue


import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.kove.BleBonds
import es.penlopjo.kovenav.wifi.WifiNetwork
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveScroll

/**
 * **Conexión con la moto**: el hotspot WiFi, los vínculos BLE, el par MAC/SSID y la ventana de
 * mirroring con sus dos interruptores. Sale de `PhoneUi.kt` (regla dura 9). Las dos listas (redes,
 * enlaces) son lazy con `SECTION_WIFI` / `SECTION_BLE`, y los dos campos son puertas de teclado:
 * `●` los enfoca, porque el auto-relleno escribe solo y corregir un MAC mal copiado sin foco es
 * imposible con el mando.
 */
@Composable
internal fun PhoneUiConnectionScreen(
    form: PhoneUiForm,
    act: PhoneUiActions,
    wifiNetworks: List<WifiNetwork>,
    wifiStatus: String,
    wifiScanning: Boolean,
    wifiOn: Boolean,
    savedWifi: String,
    bleDevices: List<BleBonds.BondedDevice>,
    bleStatus: String,
    running: Boolean,
    night: Boolean,
    auto: Boolean,
    autoConnect: Boolean,
) {
    var screen by form.screen
    var mac by form.mac
    var ssid by form.ssid
    // Las puertas vienen en [PhoneUiActions]; los nombres se quedan como la pantalla
    // los escribió, así que el código de la pantalla es el de antes, palabra por palabra.
    val onJoinNetwork = act.onJoinNetwork
    val onLocateWifi = act.onLocateWifi
    val onOpenWifiSettings = act.onOpenWifiSettings
    val onScanBle = act.onScanBle
    val onStartMirror = act.onStartMirror
    val onStopMirror = act.onStopMirror
    val onToggleAuto = act.onToggleAuto
    val onToggleAutoConnect = act.onToggleAutoConnect
    val onToggleNight = act.onToggleNight
    val onUseBondedMac = act.onUseBondedMac
    val onUseNetwork = act.onUseNetwork
    TopBar("Conexión con la moto", { screen = PhoneUiScreen.Main })

    Section("WiFi del hotspot") {
        val joined = wifiNetworks.firstOrNull { it.connected }
        Text(
            "WiFi: ${if (wifiOn) "encendido" else "apagado"} · " +
                "red ${joined?.ssid ?: "ninguna"}",
            fontWeight = FontWeight.Bold,
            fontSize = KoveSp.CARD.sp,
        )
        Text(wifiStatus, fontSize = KoveSp.BODY.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            // Botones registrados **sólo cuando están habilitados** (la misma regla
            // de Tracks): un anillo sobre un botón disabled es un press que no
            // responde, y el rider lee el anillo.
            Button(
                onClick = onLocateWifi,
                enabled = !wifiScanning,
                modifier = Modifier.then(
                    if (!wifiScanning) {
                        Modifier
                            .remoteUiTarget(RemoteUiKeys.MAIN_WIFI_SCAN, "Localizar WiFi", onLocateWifi)
                            .remoteUiRing(RemoteUiKeys.MAIN_WIFI_SCAN, KoveShape.FIELD.dp)
                    } else Modifier,
                ),
            ) {
                Text(if (wifiScanning) "Buscando…" else "Localizar WiFi", maxLines = 1)
            }
            OutlinedButton(
                onClick = onOpenWifiSettings,
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.MAIN_WIFI_SETTINGS, "Ajustes WiFi", onOpenWifiSettings)
                    .remoteUiRing(RemoteUiKeys.MAIN_WIFI_SETTINGS, KoveShape.FIELD.dp),
            ) {
                Text("Ajustes WiFi", maxLines = 1)
            }
        }
        if (wifiNetworks.isEmpty()) {
            Text(
                "Ninguna red: Android ya no deja escanear desde la app. Únete al " +
                    "hotspot de la moto en Ajustes WiFi; la app lo detecta sola.",
                fontSize = KoveSp.BODY.sp,
            )
        }
        // La lista de redes es **lazy** (`SECTION_WIFI`): con `forEach` dentro del
        // `verticalScroll` de la pantalla, todas las filas estaban compuestas y el
        // anillo andaba por redes bajo el pliegue que el rider no ve. Cada fila
        // dibuja un solo botón, así que `rowsOfWifi` es la lista exacta de claves.
        val wifiState = rememberLazyListState()
        RemoteUiLazyColumn(
            RemoteUiKeys.SECTION_WIFI,
            "redes WiFi",
            wifiState,
            rowsOf = { RemoteUiKeys.rowsOfWifi(wifiNetworks) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = KoveScroll.PAGE.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            itemsIndexed(wifiNetworks) { _, n ->
                WifiRow(n, savedWifi, onUseNetwork, onJoinNetwork)
            }
        }
        RemoteUiScrollHint(wifiState, night, "redes")
    }

    Section("Bluetooth de la moto") {
        OutlinedButton(
            onClick = onScanBle,
            modifier = Modifier
                .remoteUiTarget(RemoteUiKeys.MAIN_BLE_SCAN, "Detectar moto BLE", onScanBle)
                .remoteUiRing(RemoteUiKeys.MAIN_BLE_SCAN, KoveShape.FIELD.dp),
        ) { Text("Detectar moto BLE", maxLines = 1) }
        Text(bleStatus, fontSize = KoveSp.BODY.sp)
        val bleState = rememberLazyListState()
        RemoteUiLazyColumn(
            RemoteUiKeys.SECTION_BLE,
            "enlaces Bluetooth",
            bleState,
            rowsOf = { RemoteUiKeys.rowsOfBle(bleDevices) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = KoveScroll.PAGE.dp),
            verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
        ) {
            itemsIndexed(bleDevices) { _, d ->
                val key = RemoteUiKeys.bleUse(d.mac)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            (if (d.isKove) "★ " else "") + d.name,
                            fontWeight = FontWeight.Bold,
                            fontSize = KoveSp.CARD.sp,
                        )
                        Text(d.mac, fontSize = KoveSp.META.sp, fontFamily = FontFamily.Monospace)
                    }
                    OutlinedButton(
                        onClick = { mac = d.mac; onUseBondedMac(d.mac) },
                        modifier = Modifier
                            .remoteUiTarget(key, "Usar ${d.name}", { mac = d.mac; onUseBondedMac(d.mac) })
                            .remoteUiRing(key, KoveShape.FIELD.dp),
                    ) {
                        Text("Usar")
                    }
                }
            }
        }
        RemoteUiScrollHint(bleState, night, "enlaces")
    }

    Section("Par de la conexión") {
        // Los dos campos son puertas de teclado: `●` los enfoca, porque el
        // auto-relleno escribe solo, y la corrección de un MAC mal copiado sin
        // foco es imposible con el mando.
        val macFocus = remember { FocusRequester() }
        val ssidFocus = remember { FocusRequester() }
        TextField(
            value = mac,
            onValueChange = { mac = it },
            label = { Text("BLE MAC de la moto (CQKY_…)") },
            modifier = Modifier
                .fillMaxWidth()
                .remoteUiTarget(RemoteUiKeys.MAIN_MAC_FIELD, "MAC BLE de la moto", {
                    macFocus.requestFocus()
                })
                .focusRequester(macFocus)
                .remoteUiRing(RemoteUiKeys.MAIN_MAC_FIELD, KoveShape.FIELD.dp),
        )
        TextField(
            value = ssid,
            onValueChange = { ssid = it },
            label = { Text("SSID del hotspot WiFi") },
            modifier = Modifier
                .fillMaxWidth()
                .remoteUiTarget(RemoteUiKeys.MAIN_SSID_FIELD, "SSID del hotspot", {
                    ssidFocus.requestFocus()
                })
                .focusRequester(ssidFocus)
                .remoteUiRing(RemoteUiKeys.MAIN_SSID_FIELD, KoveShape.FIELD.dp),
        )
        Text(
            "El SSID y el MAC se rellenan solos cuando la app ve el hotspot " +
                "CQKY_… y la moto registrada por Bluetooth.",
            fontSize = KoveSp.BODY.sp,
        )
    }

    Section("Mirroring en la TFT") {
        val startMirrorAction: () -> Unit = { onStartMirror(mac, ssid) }
        Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
            Button(
                onClick = startMirrorAction,
                enabled = !running,
                // `Iniciar mirroring` y `Parar` de la ventana TFT son controles
                // **distintos** de `■` (la guía), así que cada uno tiene su clave:
                // un anillo que compartiera la clave de parar pararía la guía al
                // rider que quería apagar la ventana.
                modifier = Modifier.then(
                    if (!running) {
                        Modifier
                            .remoteUiTarget(RemoteUiKeys.MAIN_MIRROR_START, "Iniciar pantalla TFT", startMirrorAction)
                            .remoteUiRing(RemoteUiKeys.MAIN_MIRROR_START, KoveShape.FIELD.dp)
                    } else Modifier,
                ),
            ) {
                Text("Iniciar TFT", maxLines = 1)
            }
            OutlinedButton(
                onClick = onStopMirror,
                enabled = running,
                modifier = Modifier.then(
                    if (running) {
                        Modifier
                            .remoteUiTarget(RemoteUiKeys.MAIN_MIRROR_STOP, "Parar mirroring", onStopMirror)
                            .remoteUiRing(RemoteUiKeys.MAIN_MIRROR_STOP, KoveShape.FIELD.dp)
                    } else Modifier,
                ),
            ) { Text("Parar") }
        }
        val capturePhone = { act.onCapturePhone(mac, ssid) }
        OutlinedButton(
            onClick = capturePhone,
            enabled = running,
            modifier = if (running) Modifier
                .remoteUiTarget(RemoteUiKeys.MAIN_CAPTURE_PHONE, "Reflejar pantalla del móvil", capturePhone)
                .remoteUiRing(RemoteUiKeys.MAIN_CAPTURE_PHONE, KoveShape.FIELD.dp) else Modifier,
        ) { Text("Reflejar pantalla del móvil") }
        if (running) {
            OutlinedButton(
                onClick = act.onUseAppPanel,
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.MAIN_APP_PANEL, "Usar mapa KoveNav", act.onUseAppPanel)
                    .remoteUiRing(RemoteUiKeys.MAIN_APP_PANEL, KoveShape.FIELD.dp),
            ) { Text("Usar mapa KoveNav") }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Modo noche en la TFT", fontSize = KoveSp.BODY.sp, modifier = Modifier.weight(1f))
            // El mismo control que el `🌙` del panel de capas (la bandera de noche),
            // así que la misma clave.
            Switch(
                checked = night,
                onCheckedChange = { onToggleNight() },
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.LAYERS_NIGHT, "Noche en la TFT", { onToggleNight() })
                    .remoteUiRing(RemoteUiKeys.LAYERS_NIGHT, KoveShape.FIELD.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Arrancar mirroring solo al unirse al hotspot de la moto",
                fontSize = KoveSp.BODY.sp,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = auto,
                onCheckedChange = { onToggleAuto() },
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.MAIN_AUTO_MIRROR, "Mirroring solo al unirse", { onToggleAuto() })
                    .remoteUiRing(RemoteUiKeys.MAIN_AUTO_MIRROR, KoveShape.FIELD.dp),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Conexión automática al detectar el BLE de la moto",
                fontSize = KoveSp.BODY.sp,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = autoConnect,
                onCheckedChange = { onToggleAutoConnect() },
                modifier = Modifier
                    .remoteUiTarget(RemoteUiKeys.MAIN_AUTO_CONNECT, "Conexión automática por BLE", { onToggleAutoConnect() })
                    .remoteUiRing(RemoteUiKeys.MAIN_AUTO_CONNECT, KoveShape.FIELD.dp),
            )
        }
        Text(
            "El teléfono no se apaga por completo: su pantalla sí puede " +
                "apagarse (el servicio mantiene el CPU despierto). El audio de " +
                "las indicaciones sale por el Bluetooth de la moto.",
            fontSize = KoveSp.BODY.sp,
        )
        Text(
            "La telemetría de la moto, la música, las llamadas y el estado del " +
                "enlace se leen en Ajustes.",
            fontSize = KoveSp.BODY.sp,
        )
    }
}
