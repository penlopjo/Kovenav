package es.penlopjo.kovenav.ui

import android.Manifest
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.kove.BleBonds
import es.penlopjo.kovenav.wifi.WifiNetwork
import es.penlopjo.kovenav.wifi.WifiProbe
import kotlinx.coroutines.delay

/**
 * The phone panel, organised as screens so the rider gets things done with the
 * bike gloves on:
 *
 * - **Main**: connect / disconnect the bike, then the six daily tiles in order —
 *   map, destination search, tracks, bike connection, settings. The next-turn
 *   strip stays here, where the rider glances at the phone.
 * - **Buscar destino**: text + voice search, add the predictions to the track.
 * - **Tracks**: the waypoint list, navigate / stop, simulate, GPX export/import,
 *   the phone map preview and the turn-by-turn readout.
 * - **Conexión con la moto**: WiFi hotspot, BLE bonding, MAC/SSID, mirroring
 *   start/stop, night/auto switches, bike telemetry.
 * - **Ajustes**: every permission in one place, each row showing granted/missing
 *   with its grant button, plus the log tools, and the entry to the info form.
 * - **Información**: the link status panel (BLE, control, video, heartbeat, mirror,
 *   service, IP, TFT window). It is a form of its own, opened from Ajustes, so the
 *   main screen stays with only the buttons the rider presses with the gloves on.
 *
 * Everything is state-driven (StateFlow) so the UI always shows the real link
 * state while the service mirrors to the TFT.
 */
private enum class Screen { Main, Search, Tracks, Connection, Settings, Info }

@Composable
fun PhoneUi(
    savedMac: String,
    savedSsid: String,
    onLocateWifi: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onUseNetwork: (String) -> Unit,
    onJoinNetwork: (String) -> Unit,
    onConnectBike: (String, String) -> Unit,
    onScanBle: () -> Unit,
    onUseBondedMac: (String) -> Unit,
    onRequestOverlay: () -> Unit,
    onShareLog: () -> Unit,
    onClearLog: () -> Unit,
    onSearch: (String, (List<Prediction>) -> Unit) -> Unit,
    onAddToRoute: (Prediction) -> Unit,
    onRemoveFromRoute: (Prediction) -> Unit,
    onClearRoute: () -> Unit,
    onMoveUp: (Prediction) -> Unit,
    onMoveDown: (Prediction) -> Unit,
    onInvertRoute: () -> Unit,
    onStartNav: (Boolean, Float) -> Unit,
    onStopNav: () -> Unit,
    onAcceptTerms: () -> Unit,
    onStartMirror: (String, String) -> Unit,
    onStopMirror: () -> Unit,
    onToggleNight: () -> Unit,
    onToggleAuto: () -> Unit,
    onExportGpx: () -> Unit,
    onImportRoute: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onShowMap: () -> Unit,
    onVoiceSearch: () -> Unit,
    onPerms: (List<String>) -> Unit,
) {
    var screen by remember { mutableStateOf(Screen.Main) }
    var mac by remember { mutableStateOf(savedMac) }
    var ssid by remember { mutableStateOf(savedSsid) }
    var query by remember { mutableStateOf("") }
    var predictions by remember { mutableStateOf<List<Prediction>>(emptyList()) }
    var simulate by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(60f) }
    var showAll by remember { mutableStateOf(false) }

    val ble by KoveState.bleConnected.collectAsState()
    val control by KoveState.controlConnected.collectAsState()
    val video by KoveState.videoConnected.collectAsState()
    val heartbeat by KoveState.heartbeatConnected.collectAsState()
    val mirroring by KoveState.mirroring.collectAsState()
    val running by KoveState.serviceRunning.collectAsState()
    val navRunning by KoveState.navRunning.collectAsState()
    val ip by KoveState.wifiIp.collectAsState()
    val gateway by KoveState.gateway.collectAsState()
    val bytes by KoveState.bytesSent.collectAsState()
    val frames by KoveState.frames.collectAsState()
    val tftWindow by KoveState.tftWindow.collectAsState()
    val tftDisplay by KoveState.tftDisplayId.collectAsState()
    val night by KoveState.nightMode.collectAsState()
    val auto by KoveState.autoMirror.collectAsState()
    val bike by KoveState.bike.collectAsState()
    val handlebar by KoveState.handlebarKey.collectAsState()
    val acc by KoveState.accessibilityGranted.collectAsState()
    val nacc by KoveState.notificationAccessGranted.collectAsState()
    val media by KoveState.mediaTitle.collectAsState()
    val call by KoveState.incomingCall.collectAsState()
    val tbt by KoveState.tbt.collectAsState()
    val stepsKeys by KoveState.stepsKeys.collectAsState()
    val navStatus by KoveState.navStatus.collectAsState()
    val route by KoveRuntime.route.collectAsState()
    val log by KoveLog.lines.collectAsState()
    val wifiNetworks by WifiProbe.networks.collectAsState()
    val wifiStatus by WifiProbe.status.collectAsState()
    val wifiScanning by WifiProbe.scanning.collectAsState()
    val wifiOn by WifiProbe.wifiOn.collectAsState()
    val bleDevices by BleBonds.bonded.collectAsState()
    val bleStatus by BleBonds.status.collectAsState()
    val overlayGranted by KoveState.overlayGranted.collectAsState()
    val permsLoc by KoveState.permsLoc.collectAsState()
    val permsBle by KoveState.permsBle.collectAsState()
    val permsNotif by KoveState.permsNotif.collectAsState()

    // Debounced autocomplete.
    LaunchedEffect(query) {
        if (query.isBlank()) {
            predictions = emptyList()
            return@LaunchedEffect
        }
        delay(350)
        onSearch(query) { predictions = it }
    }

    // Auto-fill: once the phone is on the bike's hotspot, or the Kove TBox is
    // paired, the fields write themselves — no typing MACs or SSIDs by hand.
    LaunchedEffect(wifiNetworks) {
        val bike = wifiNetworks.firstOrNull { it.bikeHotspot }
        if (bike != null && bike.connected && ssid != bike.ssid) {
            ssid = bike.ssid
            onUseNetwork(bike.ssid)
        }
    }
    LaunchedEffect(bleDevices) {
        val kove = bleDevices.firstOrNull { it.isKove }
        if (kove != null && mac.isEmpty()) {
            mac = kove.mac
            onUseBondedMac(kove.mac)
        }
    }

    // «Conectar moto» in the main card uses what the app already knows, in this
    // order: the pair saved in prefs (`ble_mac` / `hotspot_ssid`), the Kove TBox in
    // the BLE bonds, the bike hotspot the phone is joined to. The rider presses one
    // button; no typing, no trip to the Conexión screen.
    val koveBond = bleDevices.firstOrNull { it.isKove }
    val joinedBike = wifiNetworks.firstOrNull { it.connected && it.bikeHotspot }
    val connectMac = mac.ifEmpty { koveBond?.mac.orEmpty() }
    val connectSsid = ssid.ifEmpty { joinedBike?.ssid.orEmpty() }

    // Dictated phrase from the voice launcher: it lands in the search box and the
    // screen jumps to it (one-shot Flow, cleared here so it does not re-fire).
    val voice by KoveState.voiceSearch.collectAsState()
    LaunchedEffect(voice) {
        val v = voice
        if (v != null) {
            query = v
            KoveState.voiceSearch.value = null
            screen = Screen.Search
        }
    }

    // Edge-to-edge is forced with `targetSdk 37`: the panel is drawn full-screen,
    // behind the status bar (the notifications zone) and behind the system buttons.
    // The insets padding goes **before** the scroll, so the viewport itself sits in
    // the safe area and the rows scroll under neither bar; the 16 dp margin is the
    // rider's margin, not the clearance of the bars.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when (screen) {

            // ------------------------------------------------------------------ MAIN
            Screen.Main -> {
                Text("KoveNav · Kove 800X", style = MaterialTheme.typography.titleLarge)

                // The link status panel is not here: it lives in its own form, opened
                // from Ajustes. The main screen keeps the buttons and the next-turn
                // strip, nothing that is only read.

                // Connect / disconnect the bike: one press, in the honest order.
                // The phone has to be inside the bike hotspot for the TFT to reach
                // it, so the button first gets the rider into `CQKY_…` (Android only
                // joins with a system dialog) and only mirrors once it is in.
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            // Persist the pair actually used, so the next press and
                            // the auto-mirroring start from the same values.
                            if (connectMac.isNotEmpty() && connectMac != mac) {
                                mac = connectMac
                                onUseBondedMac(connectMac)
                            }
                            if (connectSsid.isNotEmpty() && connectSsid != ssid) {
                                ssid = connectSsid
                                onUseNetwork(connectSsid)
                            }
                            onConnectBike(connectMac, connectSsid)
                        },
                        enabled = !running && (joinedBike != null || connectSsid.isNotEmpty()),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            when {
                                running -> "Conectado"
                                joinedBike == null -> "Conectar WiFi de la moto"
                                else -> "Conectar moto"
                            },
                        )
                    }
                    OutlinedButton(
                        onClick = onStopMirror,
                        enabled = running,
                        modifier = Modifier.weight(1f),
                    ) { Text("Desconectar") }
                }
                // The pair used is shown, so a press that does nothing is diagnosable
                // without opening the log: which half is missing and how to fix it.
                Text(
                    when {
                        !wifiOn ->
                            "El WiFi del teléfono está apagado: enciéndelo y vuelve a pulsar"
                        connectMac.isEmpty() && connectSsid.isEmpty() ->
                            "Falta el BLE (registra la moto y pulsa «Detectar moto BLE») " +
                                "y el hotspot (únete al CQKY_… en Ajustes WiFi)"
                        connectMac.isEmpty() ->
                            "Falta el MAC BLE: registra la moto y pulsa «Detectar moto BLE»"
                        joinedBike == null ->
                            "No estás unido al hotspot $connectSsid: la app manda la sugerencia " +
                                "y abre Ajustes WiFi, acepta allí unirse. Estando dentro, vuelve " +
                                "a pulsar y arranca el mirroring."
                        else -> "Conectar usa BLE ${connectMac.uppercase()} · WiFi $connectSsid"
                    },
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )

                Tile("Mapa", "Tu posición y el track trazado, en la pantalla", onShowMap)
                Tile("Buscar destino", "Escribe o dicta el lugar; se añade al track", { screen = Screen.Search })
                Tile(
                    "Gestión de tracks",
                    if (route.isEmpty()) "Vacío: añade lugares en la búsqueda"
                    else "${route.size} waypoints · navegar · GPX",
                    { screen = Screen.Tracks },
                )
                Tile("Conexión con la moto", "WiFi hotspot · BLE · mirroring · modo noche", { screen = Screen.Connection })
                Tile("Ajustes", "Permisos, acceso, registro y el panel de información", { screen = Screen.Settings })

                // Next-turn strip: the rider glances at the phone, not the log.
                if (navRunning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // The SDK's own Google Maps arrow (BITMAP step images).
                        tbt.maneuverIcon?.let {
                            Image(
                                bitmap = it.asImageBitmap(),
                                contentDescription = "Maniobra",
                                modifier = Modifier.size(42.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Navegando · $navStatus", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            Text(tbtLine(tbt.distanceToStepMeters, tbt.road, tbt.remainingMeters, tbt.remainingSeconds))
                        }
                    }
                }
            }

            // ------------------------------------------------------------------ SEARCH
            Screen.Search -> {
                TopBar("Buscar destino", { screen = Screen.Main })
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Lugar (Places Autocomplete)") },
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = onVoiceSearch) { Text("Voz") }
                }

                // The Google Maps quick row for a bike stop: one press writes the query
                // and the debounced autocomplete fires, so the rider types nothing.
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(PlacesSearch.QUICK_CHIPS) { (label, _) ->
                        OutlinedButton(
                            onClick = { query = label },
                            shape = RoundedCornerShape(22.dp),
                        ) { Text(label, fontSize = 13.sp) }
                    }
                }

                predictions.forEach { p ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    p.primary,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                // Google Maps shows how far each result is.
                                val d = p.distanceLabel()
                                if (d.isNotEmpty()) {
                                    Text(d, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(p.secondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                val c = p.categoryLabel()
                                if (c.isNotEmpty()) Text(c, fontSize = 12.sp)
                            }
                        }
                        OutlinedButton(onClick = { onAddToRoute(p) }) { Text("Añadir") }
                    }
                }
                if (query.isNotBlank() && predictions.isEmpty()) {
                    Text("Sin coincidencias…", fontSize = 12.sp)
                }

                // Waypoints added from the predictions, in order (last = final
                // destination): sortable with arrows, invertible, and one press
                // away from following the route.
                Title("Waypoints añadidos")
                if (route.isEmpty()) {
                    Text("Ninguno todavía: pulsa «Añadir» en los resultados.", fontSize = 12.sp)
                }
                route.forEachIndexed { i, p ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${i + 1}. ${p.primary}",
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp,
                        )
                        OutlinedButton(onClick = { onMoveUp(p) }, enabled = i > 0) { Text("↑") }
                        OutlinedButton(onClick = { onMoveDown(p) }, enabled = i < route.lastIndex) { Text("↓") }
                        OutlinedButton(onClick = { onRemoveFromRoute(p) }) { Text("✕") }
                    }
                }
                Text("El último es el destino final; ↑ ↓ ordenan, ✕ quita.", fontSize = 11.sp)
                Button(
                    onClick = { onStartNav(false, speed) },
                    enabled = route.isNotEmpty() && !navRunning,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Seguir ruta") }
                OutlinedButton(
                    onClick = onInvertRoute,
                    enabled = route.size > 1,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Invertir orden (invierte el rumbo de la lista)") }
                if (navRunning) {
                    Text("Navegando · $navStatus", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(tbtLine(tbt.distanceToStepMeters, tbt.road, tbt.remainingMeters, tbt.remainingSeconds))
                }
            }

            // ------------------------------------------------------------------ TRACKS
            Screen.Tracks -> {
                TopBar("Gestión de tracks", { screen = Screen.Main })
                if (route.isEmpty()) {
                    Text("Track vacío: usa la búsqueda para añadir lugares.")
                }
                route.forEachIndexed { i, p ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${i + 1}. ${p.primary}", modifier = Modifier.weight(1f))
                        OutlinedButton(onClick = { onRemoveFromRoute(p) }) { Text("Quitar") }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { onStartNav(simulate, speed) }, enabled = route.isNotEmpty()) {
                        Text("Navegar")
                    }
                    OutlinedButton(onClick = onStopNav, enabled = navRunning) { Text("Parar") }
                    OutlinedButton(onClick = onClearRoute) { Text("Vaciar") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onShowMap, modifier = Modifier.weight(1f)) {
                        Text("Ver mapa en el teléfono")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onExportGpx, enabled = route.isNotEmpty()) {
                        Text("Exportar GPX")
                    }
                    OutlinedButton(onClick = onImportRoute) { Text("Importar GPX/KML") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = simulate, onCheckedChange = { simulate = it })
                    Text("Simular (prueba sin mover la moto)", fontSize = 13.sp)
                }
                if (simulate) {
                    Slider(
                        value = speed,
                        onValueChange = { speed = it },
                        valueRange = 10f..120f,
                        onValueChangeFinished = {},
                    )
                    Text("Velocidad simulada: ${speed.toInt()} km/h", fontSize = 12.sp)
                }
                OutlinedButton(onClick = onAcceptTerms) { Text("Aceptar términos Navigation SDK") }

                Title("Indicaciones")
                Text(navStatus, fontWeight = FontWeight.Bold)
                Text(tbtLine(tbt.distanceToStepMeters, tbt.road, tbt.remainingMeters, tbt.remainingSeconds))
                if (stepsKeys.isNotEmpty()) {
                    Text("Claves del SDK: ${stepsKeys.joinToString()}", fontSize = 11.sp)
                }
            }

            // ------------------------------------------------------------------ CONNECTION
            Screen.Connection -> {
                TopBar("Conexión con la moto", { screen = Screen.Main })

                Text("WiFi del hotspot", style = MaterialTheme.typography.titleSmall)
                val joined = wifiNetworks.firstOrNull { it.connected }
                Text(
                    "WiFi: ${if (wifiOn) "encendido" else "apagado"} · " +
                        "red ${joined?.ssid ?: "ninguna"}",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                )
                Text(wifiStatus, fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onLocateWifi, enabled = !wifiScanning) {
                        Text(if (wifiScanning) "Buscando…" else "Localizar WiFi")
                    }
                    OutlinedButton(onClick = onOpenWifiSettings) {
                        Text("Ajustes WiFi")
                    }
                }
                if (wifiNetworks.isEmpty()) {
                    Text(
                        "Ninguna red: Android ya no deja escanear desde la app. Únete al " +
                            "hotspot de la moto en Ajustes WiFi; la app lo detecta sola.",
                        fontSize = 12.sp,
                    )
                }
                wifiNetworks.forEach { n -> WifiRow(n, onUseNetwork, onJoinNetwork) }

                Text("Bluetooth de la moto", style = MaterialTheme.typography.titleSmall)
                OutlinedButton(onClick = onScanBle) { Text("Detectar moto BLE") }
                Text(bleStatus, fontSize = 12.sp)
                if (bike.version.isNotEmpty() || bike.odometer >= 0 || bike.tirePressure >= 0) {
                    Text(
                        "Moto: odómetro ${bike.odometer} · viaje ${bike.trip} · presión " +
                            "${bike.tirePressure} · aceite ${bike.remainingOil} · " +
                            "autonomía ${bike.endurance} · firmware ${bike.version}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                bleDevices.forEach { d ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                (if (d.isKove) "★ " else "") + d.name,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                            )
                            Text(d.mac, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        }
                        OutlinedButton(onClick = { mac = d.mac; onUseBondedMac(d.mac) }) {
                            Text("Usar")
                        }
                    }
                }

                TextField(
                    value = mac,
                    onValueChange = { mac = it },
                    label = { Text("BLE MAC de la moto (CQKY_…)") },
                    modifier = Modifier.fillMaxWidth(),
                )
                TextField(
                    value = ssid,
                    onValueChange = { ssid = it },
                    label = { Text("SSID del hotspot WiFi") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "El SSID y el MAC se rellenan solos cuando la app ve el hotspot " +
                        "CQKY_… y la moto registrada por Bluetooth.",
                    fontSize = 12.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { onStartMirror(mac, ssid) }, enabled = !running) {
                        Text("Iniciar mirroring")
                    }
                    OutlinedButton(onClick = onStopMirror, enabled = running) {
                        Text("Parar")
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Modo noche en la TFT", fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = night, onCheckedChange = { onToggleNight() })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Arrancar mirroring solo al unirse al hotspot de la moto",
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = auto, onCheckedChange = { onToggleAuto() })
                }
                Text(
                    "El teléfono no se apaga por completo: su pantalla sí puede " +
                        "apagarse (el servicio mantiene el CPU despierto). El audio de " +
                        "las indicaciones sale por el Bluetooth de la moto.",
                    fontSize = 12.sp,
                )
                Text(
                    "La telemetría de la moto, la música y las llamadas se leen en el " +
                        "panel de información (Ajustes → Panel de información).",
                    fontSize = 12.sp,
                )
            }

            // ------------------------------------------------------------------ SETTINGS
            Screen.Settings -> {
                TopBar("Ajustes", { screen = Screen.Main })

                // The link status panel moved out of the main screen: it is a form of
                // its own, and the way in is this tile.
                Tile(
                    "Panel de información",
                    if (running) "Servicio activo · IP $ip · frames $frames"
                    else "Servicio parado · BLE ${if (ble) "conectado" else "cerrado"}",
                    { screen = Screen.Info },
                )

                Title("Permisos")
                PermRow(
                    "Ubicación (GPS para el SDK y el punto azul)",
                    permsLoc,
                    { onPerms(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) },
                )
                PermRow(
                    "Bluetooth (vínculo y escaneo BLE)",
                    permsBle,
                    { onPerms(listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)) },
                )
                PermRow(
                    "Notificaciones y WiFi cercano (API 33+)",
                    permsNotif,
                    {
                        onPerms(
                            listOf(
                                Manifest.permission.POST_NOTIFICATIONS,
                                Manifest.permission.NEARBY_WIFI_DEVICES,
                            ),
                        )
                    },
                )
                PermRow(
                    "Mostrar encima de otras apps (ventana del mapa en la TFT)",
                    overlayGranted,
                    { onRequestOverlay() },
                )
                PermRow(
                    "Acceso de accesibilidad (música en la TFT)",
                    acc,
                    { onOpenAccessibility() },
                )
                PermRow(
                    "Acceso a notificaciones (llamadas en la TFT)",
                    nacc,
                    { onOpenNotificationAccess() },
                )

                Title("Registro")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onShareLog) { Text("Compartir log") }
                    OutlinedButton(onClick = { showAll = !showAll }) {
                        Text(if (showAll) "Ver menos" else "Ver todo")
                    }
                    OutlinedButton(onClearLog) { Text("Vaciar pantalla") }
                }
                Text(
                    "Fichero en el teléfono: ${KoveLog.filePath()}\n" +
                        "(rota a kovenav-fecha.log al llegar a 2 MB, se guardan 12 sesiones)",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
                val shown = (if (showAll) log.takeLast(200) else log.takeLast(24)).reversed()
                Text(
                    "${log.size} líneas en memoria · de más nueva a más vieja (${shown.size} visibles)",
                    fontSize = 11.sp,
                )
                Column {
                    shown.forEach { Text(it, fontSize = 11.sp, fontFamily = FontFamily.Monospace) }
                }
                Text(
                    "Atribuciones: los componentes de Google Navigation SDK, Maps SDK y " +
                        "Places API incluidos en la app están bajo la licencia de Google " +
                        "(ver NOTICE.txt del SDK). El protocolo de la pantalla Kove se " +
                        "implementó a partir del proyecto open source KoveMirror " +
                        "(github.com/nakturk/kovemirror).",
                    fontSize = 11.sp,
                )
            }

            // ------------------------------------------------------------------ INFO
            Screen.Info -> {
                TopBar("Panel de información", { screen = Screen.Settings })

                StatusCard(
                    ble = ble, control = control, video = video, heartbeat = heartbeat,
                    mirroring = mirroring, running = running, ip = ip, gateway = gateway,
                    bytes = bytes, frames = frames, tftWindow = tftWindow, tftDisplay = tftDisplay,
                )

                Text(
                    "Panel de estado del mirroring: se abre desde Ajustes para que la " +
                        "pantalla principal quede sólo con los botones que se pulsan con " +
                        "los guantes puestos.",
                    fontSize = 12.sp,
                )

                Title("Moto (telemetría del BLE de control)")
                if (bike.version.isNotEmpty() || bike.odometer >= 0 || bike.tirePressure >= 0) {
                    Text(
                        "Moto: odómetro ${bike.odometer} · viaje ${bike.trip} · presión " +
                            "${bike.tirePressure} · aceite ${bike.remainingOil} · " +
                            "autonomía ${bike.endurance} · firmware ${bike.version}",
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                } else {
                    Text("Sin datos: el BLE de control no está conectado.", fontSize = 12.sp)
                }

                if (media.isNotEmpty()) Text("Suena: $media", fontSize = 11.sp)
                if (call.isNotEmpty()) {
                    Text("Llamada entrante: $call", fontSize = 11.sp, color = Color.Red)
                }
                if (handlebar.isNotEmpty()) {
                    Text("Manillar: $handlebar", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

private fun tbtLine(distanceToStepMeters: Int, road: String, remainingMeters: Int, remainingSeconds: Int): String =
    if (distanceToStepMeters >= 0) {
        "→ ${road.ifEmpty { "?" }} en $distanceToStepMeters m · " +
            "total ${(remainingMeters / 1000f)} km · ${(remainingSeconds / 60)} min"
    } else {
        "Esperando datos de pasos del SDK…"
    }

@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedButton(onClick = onBack) { Text("← Main") }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
    HorizontalDivider()
}

@Composable
private fun Tile(title: String, sub: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(sub, fontSize = 12.sp)
        }
    }
}

@Composable
private fun PermRow(label: String, ok: Boolean, action: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (ok) "✓ $label" else "$label — falta",
            fontSize = 12.sp,
            modifier = Modifier.weight(1f),
            color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
        OutlinedButton(onClick = action) { Text(if (ok) "Revisar" else "Conceder") }
    }
}

@Composable
private fun Title(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun WifiRow(
    n: WifiNetwork,
    onUseNetwork: (String) -> Unit,
    onJoinNetwork: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                (if (n.bikeHotspot) "★ " else "") + n.ssid +
                    (if (n.bikeHotspot) "  (moto)" else "") +
                    (if (n.connected) "  · conectado" else ""),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
            val detail = buildString {
                append(n.security)
                if (n.band.isNotEmpty()) append(" · ${n.band}")
                if (n.rssi != 0) append(" · ${n.rssi} dBm (${n.signal})")
                if (n.connected) append(" · IP ${n.phoneIp} · gw ${n.gateway}")
            }
            Text(detail, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
        }
        if (n.connected) {
            OutlinedButton(onClick = { onUseNetwork(n.ssid) }) { Text("Usar") }
        } else {
            OutlinedButton(onClick = { onJoinNetwork(n.ssid) }) { Text("Unirse") }
        }
    }
}

@Composable
private fun StatusCard(
    ble: Boolean,
    control: Boolean,
    video: Boolean,
    heartbeat: Boolean,
    mirroring: Boolean,
    running: Boolean,
    ip: String,
    gateway: String,
    bytes: Long,
    frames: Long,
    tftWindow: String,
    tftDisplay: Int,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            // The five link chips must never share one line: a plain Row gives each
            // chip the width that is left, and the last one («Mirror») was squeezed to
            // five dp, so its letters went down the screen one by one. FlowRow puts
            // three on the first line and the rest below, each chip with the width it
            // needs, and `maxLines = 1` makes any overflow an ellipsis, not a column.
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                maxItemsInEachRow = 3,
            ) {
                Chip("BLE", ble)
                Chip("Control", control)
                Chip("Vídeo", video)
                Chip("HB", heartbeat)
                Chip("Mirror", mirroring)
                Chip("Servicio", running)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "IP ${ip} · gateway ${gateway} · ${bytes / 1024} KB · frames ${frames}",
                fontSize = 12.sp,
            )
            Text(
                "Ventana TFT: display $tftDisplay · $tftWindow",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
            )
            // Field diagnosis: the rider reads the missing step in words, no PC needed.
            if (running && !video) {
                Text(
                    "La moto no abre el puerto de vídeo (15456): el teléfono tiene que estar " +
                        "en el hotspot CQKY_… de la moto; la TFT arranca la pantalla al " +
                        "recibir la orden de mirroring.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (running && tftWindow == "sin ventana") {
                Text(
                    "No hay ventana del mapa en el display de la TFT: revisa el permiso " +
                        "«mostrar encima de otras apps».",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean) {
    Box(
        modifier = Modifier
            .padding(2.dp)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            "$label ${if (on) "✓" else "—"}",
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
    }
}
