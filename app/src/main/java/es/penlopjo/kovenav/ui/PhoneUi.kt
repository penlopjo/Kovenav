package es.penlopjo.kovenav.ui

import android.Manifest
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.TftPreview
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.kove.BleBonds
import es.penlopjo.kovenav.wifi.WifiNetwork
import es.penlopjo.kovenav.wifi.WifiProbe
import kotlinx.coroutines.delay
import es.penlopjo.kovenav.ui.theme.KovePanelAlpha
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveType
import es.penlopjo.kovenav.ui.theme.KoveScroll
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.kovePalNow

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
 * - **Ajustes**: organised as the info panel, with the same card sections as every
 *   other screen — the link status card first (BLE, control, video, heartbeat,
 *   mirror, service, IP, TFT window), then the bike telemetry, the radar census and
 *   its refresh (the dataset belongs to the menu, not to the layers panel of the map,
 *   whose switchboard is the map itself), every permission
 *   with its grant button, the log tools and the attributions.
 *
 * Every screen uses the same primitives: `TopBar` with the back button, `Section`
 * (the card with the title and the rows inside) and `Tile` for the entries, so the
 * panels read the same with the gloves on.
 *
 * Everything is state-driven (StateFlow) so the UI always shows the real link
 * state while the service mirrors to the TFT.
 */
private enum class Screen { Main, Search, Tracks, Connection, Settings }

@Composable
fun PhoneUi(
    savedMac: String,
    savedSsid: String,
    onLocateWifi: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onUseNetwork: (String) -> Unit,
    onJoinNetwork: (String) -> Unit,
    /** La pulsación «Conectar» armada aterrizó dentro del hotspot: la activity lanza la ventana
     *  de aceptar la captura (sólo una activity puede) y el servicio arranca con la proyección. */
    onJoinLanded: (String) -> Unit,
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
    /** `Actualizar censo` of the Ajustes form: the Overpass refresh of the radar census,
     *  forced. The census ships in the APK and refreshes itself once a day on launch, so
     *  the door is for the rider who wants today's answer now (it runs in background, and
     *  the line under the button says what the dataset holds). */
    onUpdateCensus: () -> Unit,
    /** El bloque **Tipo de ruta** de la forma Ajustes: la opción elegida (excluyente), aplicada a
     *  las `RoutingOptions` del SDK (see [RouteType]). El mapa recolecta el Flow y recompute la
     *  ruta guiada, así que la elección se aplica en el primer segundo de la ruta siguiente. */
    onRouteType: (RouteType) -> Unit,
    /** El interruptor `Alternativas` del SDK (`SHOW_ALL`), que sale de los paneles y de la carta de
     *  ruta y vive en el mismo bloque: pinta las líneas grises del mapa, así que no es una de las
     *  cuatro opciones excluyentes. */
    onShowAlt: (Boolean) -> Unit,
    /** El interruptor **Rutas solo por caminos legales** de Ajustes: es la familia de rutas
     *  ([RouteFamily]), no una guía aparte. Off = el SDK de Google (la red asfaltada), on = el router
     *  OSM, el único motor que mete un `track` y un camino legal en la carretera. Con la fila on, las
     *  4 opciones de `Tipo de ruta` están desactivadas: son mandos del SDK, y el servidor público
     *  ignora las esclusas, así que `onRouteType` lo dice en el log y no escribe la preferencia. */
    onLegalPaths: (Boolean) -> Unit,
    /** Las filas **POI en la línea de ruta** de Ajustes: el tick de una categoría
     *  ([RoadPois.CATS]) escribe `KoveRuntime.roadPoiCats`, el único Flow que manda la búsqueda del
     *  corredor y lo que la línea de la izquierda pinta ([RouteLine]). La clave es de teléfono
     *  (`ajustes/line-poi::<key>`): la forma Ajustes no se espeja, y `tools/ring-keys.ps1` no escanea
     *  `ui/PhoneUi.kt`, como `ajustes/route-type::…`. */
    onLinePoi: (String, Boolean) -> Unit,
    /** **El grupo Telemetría de Ajustes** (A35): una bandera por fila de la carta (`Bat`, `Aut`, `Comb`), y el
     *  único Flow `KoveState.telemetryFlags` que pintan las dos superficies. */
    onTelemetry: (String, Boolean) -> Unit,
    onTftPreview: (Boolean) -> Unit,
    /** El slider **Transparencia de las cartas** de Ajustes: el alfa del panel que la mesa de
     *  diseño escribe en `KoveState.panelTransparency`, leído por el móvil (`kovePal`) y por la
     *  pantalla pintada de la moto (`kovePalInt`). */
    onPanelAlpha: (Int) -> Unit,
    onPerms: (List<String>) -> Unit,
    /** The arrow atrás at the root of the menu: the activity goes back (see the escape door
     *  registered below). */
    onBack: () -> Unit,
) {
    var screen by remember { mutableStateOf(Screen.Main) }
    var mac by remember { mutableStateOf(savedMac) }
    var ssid by remember { mutableStateOf(savedSsid) }
    var query by remember { mutableStateOf("") }
    var predictions by remember { mutableStateOf<List<Prediction>>(emptyList()) }
    var simulate by remember { mutableStateOf(false) }
    var speed by remember { mutableStateOf(60f) }
    var showAll by remember { mutableStateOf(false) }

    /**
     * `● doble` on the remote is the arrow atrás of this screen (see [RemoteUiFocus.escape],
     * which runs the door of the screen in front). The menu owns its own levels, so it registers
     * the door with them: a sub-screen goes back to `Main`, the expanded log closes, and at the
     * root the door is the arrow of the system, so the menu goes to the launcher. Going back is
     * **not** stopping the ride: the mirroring service keeps running with the phone in the pocket,
     * and the panel takes the ring when the screen sleeps (see `mirror/TftRemoteUi.kt`).
     */
    DisposableEffect(Unit) {
        RemoteUiFocus.registerEscape("main") {
            when {
                showAll -> {
                    showAll = false
                    KoveLog.add("mando", "escape: el log pasa de Ver todo a Ver menos")
                    true
                }
                screen != Screen.Main -> {
                    val from = screen
                    screen = Screen.Main
                    KoveLog.add("mando", "escape: la pantalla '$from' vuelve a la raíz del menú")
                    true
                }
                else -> {
                    KoveLog.add("mando", "escape: el menú se va al launcher (el espejo sigue vivo)")
                    onBack()
                    true
                }
            }
        }
        onDispose { RemoteUiFocus.unregisterEscape("main") }
    }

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
    val qxs by KoveState.qxsKeys.collectAsState()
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
    /** La red de la moto **guardada en el móvil**: la SSID que el teléfono tiene registrada, y la
     *  que, por tanto, no necesita la pantalla de elegir red. Se lee de la Flow de `WifiProbe`, no
     *  de un `remember`, para que la respuesta sea la misma tras matar el proceso. */
    val savedWifi by WifiProbe.savedSsid.collectAsState()
    val bleDevices by BleBonds.bonded.collectAsState()
    val bleStatus by BleBonds.status.collectAsState()
    val overlayGranted by KoveState.overlayGranted.collectAsState()
    val permsLoc by KoveState.permsLoc.collectAsState()
    val permsBle by KoveState.permsBle.collectAsState()
    val permsNotif by KoveState.permsNotif.collectAsState()
    // The radar dataset: the count and the age of the census, read by the Ajustes form.
    val census by RadarStore.census.collectAsState()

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
    // **La pulsación armada aterrizó dentro del hotspot**: el rider pulsó una sola vez
    // «Conectar moto» con la red guardada, y el mirroring tiene que arrancar sin una segunda
    // pulsación. La ventana de capturar pantalla solo la puede lanzar la activity, así que el
    // aterrizaje (`WifiProbe.joinLanded`) se contesta aquí, en la puerta de la activity.
    val joinLanded by WifiProbe.joinLanded.collectAsState()
    LaunchedEffect(joinLanded) {
        val s = joinLanded
        if (s != null) onJoinLanded(s)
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
    //
    // The root is a **scroll section** (`menu`), not a bare `verticalScroll`: a
    // `verticalScroll` composes **every** child of the screen, so the six tiles of the main
    // screen, the buttons of Conexión and the log lines below the fold had bounds, and the
    // bounds below the fold were registered: `●` pressed a tile the rider could not see, and ▲▼
    // measured a jump to a point off the screen (P2 de `TODO-mando-ui.md`, la misma regla que la
    // tarjeta de capas: la sección publica su rect visible, y un control cortado por él no entra
    // en el anillo). ▲▼ en el borde de la pantalla desplazan el menú una fila.
    val menuScroll = rememberScrollState()
    // The menu is **one** screen of the same app: the sections, the chips and the tiles take the
    // palette of the map's night flag through this provider, so Ajustes and the map do not drift
    // into two different palettes on the same phone.
    CompositionLocalProvider(LocalKoveNight provides night) {
        RemoteUiScrollColumn(
        RemoteUiKeys.SECTION_MENU,
        "menú del móvil",
        menuScroll,
        // One row of the rider's buttons: the step ▲▼ lands per press, the same step the layers
        // panel uses, so the rhythm is the same on the two sections of the phone.
        with(LocalDensity.current) { 44.dp.toPx().toInt() },
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(KoveSpace.PAD.dp),
        verticalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
    ) {
        when (screen) {

            // ------------------------------------------------------------------ MAIN
            Screen.Main -> {
                Text("KoveNav · Kove 800X", style = MaterialTheme.typography.titleLarge)

                // The link status card is not here: it opens Ajustes, which is organised
                // as the info panel. Main keeps only what the rider presses with the
                // gloves on, plus the next-turn strip.

                // Connect / disconnect the bike: one press, in the honest order.
                // The phone has to be inside the bike hotspot for the TFT to reach
                // it, so the button first gets the rider into `CQKY_…` (Android only
                // joins with a system dialog) and only mirrors once it is in.
                Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
                    // El anillo llega hasta estos dos botones (P4 de `TODO-mando-ui.md`: eran la
                    // raíz del menú sin anillo, y el rider con guantes no podía conectar la moto
                    // desde la raíz). Se registran **sólo cuando están habilitados**, y la label
                    // es la palabra que el rider ve, así que el log nombra la puerta que abre.
                    val connectAction: () -> Unit = {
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
                    }
                    val canConnect = !running && (joinedBike != null || connectSsid.isNotEmpty())
                    val connectLabel = when {
                        running -> "Conectado"
                        joinedBike == null && connectSsid == savedWifi -> "Conectar WiFi guardado"
                        joinedBike == null -> "Conectar WiFi de la moto"
                        else -> "Conectar moto"
                    }
                    Button(
                        onClick = connectAction,
                        enabled = canConnect,
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (canConnect) {
                                    Modifier
                                        .remoteUiTarget(RemoteUiKeys.MAIN_CONNECT, connectLabel, connectAction)
                                        .remoteUiRing(RemoteUiKeys.MAIN_CONNECT, KoveShape.FIELD.dp)
                                } else Modifier,
                            ),
                    ) {
                        Text(connectLabel, maxLines = 1)
                    }
                    // `Desconectar` de la raíz es la misma puerta que `Parar` de la ventana TFT
                    // en Conexión (escribe la misma bandera de mirroring), así que la misma clave.
                    OutlinedButton(
                        onClick = onStopMirror,
                        enabled = running,
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (running) {
                                    Modifier
                                        .remoteUiTarget(RemoteUiKeys.MAIN_MIRROR_STOP, "Desconectar moto", onStopMirror)
                                        .remoteUiRing(RemoteUiKeys.MAIN_MIRROR_STOP, KoveShape.FIELD.dp)
                                } else Modifier,
                            ),
                    ) { Text("Desconectar", maxLines = 1) }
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
                        joinedBike == null && connectSsid == savedWifi ->
                            "Estás fuera del hotspot $connectSsid, pero está guardada en el teléfono: " +
                                "la app selecciona esa red, la pide sin preguntar y suelta la red actual; " +
                                "el mirroring arranca al entrar, con esta misma pulsación."
                        joinedBike == null ->
                            "No estás unido al hotspot $connectSsid: la app manda la sugerencia " +
                                "y abre Ajustes WiFi (es la primera vez: hay que escribir la " +
                                "contraseña). Estando dentro, vuelve a pulsar y arranca el mirroring."
                        else -> "Conectar usa BLE ${connectMac.uppercase()} · WiFi $connectSsid"
                    },
                    fontSize = KoveSp.META.sp,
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
                Tile("Ajustes", "Enlace, telemetría, permisos, acceso y registro", { screen = Screen.Settings })

                // Next-turn strip: the rider glances at the phone, not the log.
                if (navRunning) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
                    ) {
                        // The SDK's own Google Maps arrow (BITMAP step images).
                        tbt.maneuverIcon?.let {
                            Image(
                                bitmap = it.asImageBitmap(),
                                contentDescription = "Maniobra",
                                modifier = Modifier.size(KoveSize.MANEUVER_ICON.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Navegando · $navStatus", fontWeight = FontWeight.Bold, fontSize = KoveSp.BODY.sp)
                            Text(tbtLine(tbt.distanceToStepMeters, tbt.road, tbt.remainingMeters, tbt.remainingSeconds))
                        }
                    }
                }
            }

            // ------------------------------------------------------------------ SEARCH
            Screen.Search -> {
                TopBar("Buscar destino", { screen = Screen.Main })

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

                    // The results as a **lazy** list, not as the `forEach` this screen used:
                    // inside the screen's `verticalScroll` every row is composed, so the ring
                    // walked rows below the fold the rider cannot see, and `●` added a stop
                    // nobody was looking at. Here the rows outside the card are not composed,
                    // and the door of `SECTION_RESULTS` brings them in.
                    //
                    // `●` on a row is the press the row gets with a thumb: **añadir al track**,
                    // the same press as its `Añadir`, so the row carries `res::<placeId>`.
                    val resultsState = rememberLazyListState()
                    RemoteUiLazyColumn(
                        RemoteUiKeys.SECTION_RESULTS,
                        "resultados",
                        resultsState,
                        // One key per row: this screen draws no `🏁` and no `★`, so the
                        // rows the door knows (`starRung = false`) are exactly the rows drawn.
                        rowsOf = {
                            RemoteUiKeys.rowsOfResults(
                                predictions,
                                starRung = false,
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = KoveScroll.PAGE_WIDE.dp),
                        verticalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
                    ) {
                        items(predictions) { p ->
                            val rowKey = RemoteUiKeys.resRow(p.placeId)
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
                                OutlinedButton(onClick = { onAddToRoute(p) }) { Text("Añadir") }
                            }
                        }
                    }
                    RemoteUiScrollHint(resultsState, night, "resultados")
                    if (query.isNotBlank() && predictions.isEmpty()) {
                        Text("Sin coincidencias…", fontSize = KoveSp.BODY.sp)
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

            // ------------------------------------------------------------------ TRACKS
            Screen.Tracks -> {
                TopBar("Gestión de tracks", { screen = Screen.Main })

                Section("Waypoints del track") {
                    if (route.isEmpty()) {
                        Text("Track vacío: usa la búsqueda para añadir lugares.")
                    }
                    // The same lazy rule as «Buscar destino»: inside the screen's
                    // `verticalScroll` a plain `forEach` composes **every** waypoint, so the ring
                    // walked rows below the fold the rider cannot see, and `●` quit a stop nobody
                    // was looking at. This screen draws only `Quitar` (the order of a saved track
                    // is edited in the search screen), so the door knows `rowsOfWayDel`.
                    val wayState = rememberLazyListState()
                    RemoteUiLazyColumn(
                        RemoteUiKeys.SECTION_WAYPOINTS,
                        "waypoints del track",
                        wayState,
                        rowsOf = { RemoteUiKeys.rowsOfWayDel(route) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = KoveScroll.PAGE.dp),
                        verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
                    ) {
                        itemsIndexed(route) { i, p ->
                            val delKey = RemoteUiKeys.wayDel(p.placeId)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("${i + 1}. ${p.primary}", modifier = Modifier.weight(1f))
                                OutlinedButton(
                                    onClick = { onRemoveFromRoute(p) },
                                    modifier = Modifier
                                        .remoteUiTarget(delKey, "Quitar ${p.primary}", { onRemoveFromRoute(p) })
                                        .remoteUiRing(delKey, KoveShape.FIELD.dp),
                                ) { Text("Quitar") }
                            }
                        }
                    }
                    RemoteUiScrollHint(wayState, night, "waypoints")
                }

                Section("Acciones del track") {
                    // Every button registers **only when it is enabled**: a ring sitting on a
                    // disabled button is a press that answers nothing, and the rider reads the
                    // ring, so the ring has to be on what can be pressed.
                    val canNav = route.isNotEmpty()
                    val navAction: () -> Unit = { onStartNav(simulate, speed) }
                    Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
                        Button(
                            onClick = navAction,
                            enabled = canNav,
                            // `Navegar` is the start of the guide, the same control as `Seguir
                            // ruta` in the card, so the same key (`card-start`).
                            modifier = Modifier.then(
                                if (canNav) {
                                    Modifier
                                        .remoteUiTarget(RemoteUiKeys.CARD_START, "Navegar", navAction)
                                        .remoteUiRing(RemoteUiKeys.CARD_START, KoveShape.FIELD.dp)
                                } else Modifier,
                            ),
                        ) {
                            Text("Navegar")
                        }
                        OutlinedButton(
                            onClick = onStopNav,
                            enabled = navRunning,
                            // `Parar` is the stop of the guide, the same key as the `■` tile.
                            modifier = Modifier.then(
                                if (navRunning) {
                                    Modifier
                                        .remoteUiTarget(RemoteUiKeys.TILE_STOP, "Parar la guía", onStopNav)
                                        .remoteUiRing(RemoteUiKeys.TILE_STOP, KoveShape.FIELD.dp)
                                } else Modifier,
                            ),
                        ) { Text("Parar") }
                        OutlinedButton(
                            onClick = onClearRoute,
                            modifier = Modifier
                                .remoteUiTarget(RemoteUiKeys.CARD_CLEAR, "Vaciar track", onClearRoute)
                                .remoteUiRing(RemoteUiKeys.CARD_CLEAR, KoveShape.FIELD.dp),
                        ) { Text("Vaciar") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
                        OutlinedButton(
                            onClick = onShowMap,
                            modifier = Modifier
                                .weight(1f)
                                .remoteUiTarget(RemoteUiKeys.MAIN_SHOW_MAP, "Ver mapa en el teléfono", onShowMap)
                                .remoteUiRing(RemoteUiKeys.MAIN_SHOW_MAP, KoveShape.FIELD.dp),
                        ) {
                            Text("Ver mapa en el teléfono", maxLines = 1)
                        }
                    }
                    // `Exportar GPX` + `Importar GPX/KML` eat ≈330 dp of the ≈304 dp the card
                    // leaves: on one line the last button was measured with the little width
                    // that remained and its letters went down the screen one by one (the same
                    // overflow of the log row). Two rows, each button in its own line.
                    Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
                        OutlinedButton(
                            onClick = onExportGpx,
                            enabled = canNav,
                            modifier = Modifier
                                .weight(1f)
                                .then(
                                    if (canNav) {
                                        Modifier
                                            .remoteUiTarget(RemoteUiKeys.MAIN_EXPORT_GPX, "Exportar GPX", onExportGpx)
                                            .remoteUiRing(RemoteUiKeys.MAIN_EXPORT_GPX, KoveShape.FIELD.dp)
                                    } else Modifier,
                                ),
                        ) {
                            Text("Exportar GPX", maxLines = 1)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
                        OutlinedButton(
                            onClick = onImportRoute,
                            modifier = Modifier
                                .weight(1f)
                                .remoteUiTarget(RemoteUiKeys.MAIN_IMPORT_GPX, "Importar GPX/KML", onImportRoute)
                                .remoteUiRing(RemoteUiKeys.MAIN_IMPORT_GPX, KoveShape.FIELD.dp),
                        ) { Text("Importar GPX/KML", maxLines = 1) }
                    }
                    // A switch is a **toggle**: `●` writes the opposite of the value being
                    // drawn, so the log line is the press the rider sees, not the value the
                    // lambda captured when the row was composed.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(
                            checked = simulate,
                            onCheckedChange = { simulate = it },
                            modifier = Modifier
                                .remoteUiTarget(RemoteUiKeys.MAIN_SIMULATE, "Simular", { simulate = !simulate })
                                .remoteUiRing(RemoteUiKeys.MAIN_SIMULATE, KoveShape.FIELD.dp),
                        )
                        Text("Simular (prueba sin mover la moto)", fontSize = KoveSp.BODY.sp)
                    }
                    if (simulate) {
                        // A `Slider` cannot be dragged with the remote, so the ring on it is a
                        // **step**: `●` sube 10 km/h and volta a empezar en el techo. The label
                        // names the value being set, so the log says the speed the rider chose.
                        Slider(
                            value = speed,
                            onValueChange = { speed = it },
                            valueRange = 10f..120f,
                            onValueChangeFinished = {},
                            modifier = Modifier
                                .remoteUiTarget(RemoteUiKeys.MAIN_SPEED, "Simular a ${speed.toInt()} km/h", {
                                    speed = if (speed + 10f > 120f) 10f else speed + 10f
                                })
                                .remoteUiRing(RemoteUiKeys.MAIN_SPEED, KoveShape.FIELD.dp),
                        )
                        Text(
                            "Velocidad simulada: ${speed.toInt()} km/h · ● sube 10 km/h y volta a empezar",
                            fontSize = KoveSp.BODY.sp,
                        )
                    }
                    OutlinedButton(
                        onClick = onAcceptTerms,
                        modifier = Modifier
                            .remoteUiTarget(RemoteUiKeys.MAIN_ACCEPT_TERMS, "Aceptar términos del SDK", onAcceptTerms)
                            .remoteUiRing(RemoteUiKeys.MAIN_ACCEPT_TERMS, KoveShape.FIELD.dp),
                    ) { Text("Aceptar términos Navigation SDK") }
                }

                Section("Indicaciones") {
                    Text(navStatus, fontWeight = FontWeight.Bold)
                    Text(tbtLine(tbt.distanceToStepMeters, tbt.road, tbt.remainingMeters, tbt.remainingSeconds))
                    if (stepsKeys.isNotEmpty()) {
                        Text("Claves del SDK: ${stepsKeys.joinToString()}", fontSize = KoveSp.META.sp)
                    }
                }
            }

            // ------------------------------------------------------------------ CONNECTION
            Screen.Connection -> {
                TopBar("Conexión con la moto", { screen = Screen.Main })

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
                                        .remoteUiTarget(RemoteUiKeys.MAIN_MIRROR_START, "Iniciar mirroring", startMirrorAction)
                                        .remoteUiRing(RemoteUiKeys.MAIN_MIRROR_START, KoveShape.FIELD.dp)
                                } else Modifier,
                            ),
                        ) {
                            Text("Iniciar mirroring", maxLines = 1)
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

            // ------------------------------------------------------------------ SETTINGS
            Screen.Settings -> {
                TopBar("Ajustes", { screen = Screen.Main })

                // Ajustes is organised as the info panel: the same card sections the other
                // screens use, starting with the link status card. The rider opens one
                // screen and reads everything (enlace, telemetría, permisos, registro) in
                // the same shapes, so diagnosing a ride needs no new learning.
                StatusCard(
                    ble = ble, control = control, video = video, heartbeat = heartbeat,
                    mirroring = mirroring, running = running, ip = ip, gateway = gateway,
                    bytes = bytes, frames = frames, tftWindow = tftWindow, tftDisplay = tftDisplay,
                )

                Section("Moto (telemetría del BLE de control)") {
                    if (bike.version.isNotEmpty() || bike.odometer >= 0 || bike.tirePressure >= 0) {
                        Text(
                            "Moto: odómetro ${bike.odometer} · viaje ${bike.trip} · presión " +
                                "${bike.tirePressure} · aceite ${bike.remainingOil} · " +
                                "autonomía ${bike.endurance} · firmware ${bike.version}",
                            fontSize = KoveSp.META.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    } else {
                        Text("Sin datos: el BLE de control no está conectado.", fontSize = KoveSp.BODY.sp)
                    }
                    if (media.isNotEmpty()) Text("Suena: $media", fontSize = KoveSp.META.sp)
                    if (call.isNotEmpty()) {
                        // The incoming call is the attention of the card: CartoDroid's yellow
                        // (`warn`), not a red that is not in the palette.
                        Text("Llamada entrante: $call", fontSize = KoveSp.META.sp, color = kovePalNow().warn)
                    }
                    if (handlebar.isNotEmpty()) {
                        Text(
                            "Manillar: $handlebar",
                            fontSize = KoveSp.META.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }

                Section("Radares (censo OSM)") {
                    // The state of the radar dataset: the count and the age of the census, the
                    // line that tells the rider whether the alerts of the ride are backed by
                    // today's data. It lives in **this form**, not in the panel de capas: the
                    // panel is the switchboard of the map (layers, mirrors, night), and the
                    // census is a local dataset that never appears painted on the map. The
                    // radars the rider can act on are the ones of the corridor, and those are
                    // listed in the planning card, where the same line answers that list.
                    //
                    // The door: the census ships in the APK and refreshes itself once a day on
                    // launch (a bbox query of Overpass, ~1 min for 3.100 nodes, one request a
                    // day is the polite form), so `Actualizar censo` is for wanting today's
                    // answer now. It runs in background and the line above the button changes
                    // when the download lands, so a press is not a wait.
                    Text(census, fontSize = KoveSp.META.sp, fontFamily = FontFamily.Monospace)
                    Button(
                        onUpdateCensus,
                        modifier = Modifier
                            .remoteUiTarget(RemoteUiKeys.MAIN_CENSUS, "Actualizar censo", onUpdateCensus)
                            .remoteUiRing(RemoteUiKeys.MAIN_CENSUS, KoveShape.FIELD.dp),
                    ) { Text("Actualizar censo", maxLines = 1) }
                }

                Section("Tipo de ruta") {
                    // El bloque de una sola opción: las 4 rutas excluyentes del SDK (ver [RouteType]),
                    // que sustituyen a los chips `Moto`, `Sin autovías`, `Sin peajes` y `Alternativas`
                    // de la carta de ruta. El tipo elegido va a las
                    // `RoutingOptions` de `setDestinations`, y el mapa recolecta el Flow y recompute
                    // la ruta guiada, así que una elección a pie de ruta se aplica en el primer
                    // segundo. `Moto` no está: el modo `TWO_WHEELER` del SDK responde
                    // `NO_ROUTE_FOUND` fuera de EE. UU., y esta app rueda en España.
                    //
                    // Es una `RemoteUiLazyColumn` con sus filas: la forma Ajustes es un `Column` con
                    // `verticalScroll`, y un `Column` compone filas fuera del pliegue que entrarían
                    // en el anillo sin estar dibujadas (el mismo hueco P2 que cerró `SECTION_LAYERS`).
                    // La clave de la fila es el `key` del tipo, no su label: el label es la frase que
                    // el rider lee, y una clave de frase se pierde cuando se escribe la frase.
                    val routeType by KoveState.routeType.collectAsState()
                    val showAltRoutes by KoveState.showAltRoutes.collectAsState()
                    val legalPaths by KoveState.legalPathsOnly.collectAsState()
                    // Las 4 opciones son mandos del SDK (`avoidHighways` / `avoidTolls`): con la familia
                    // OFFROAD el servidor público las ignora, así que la fila se pinta en tinta suave y
                    // `onRouteType` escribe la razón en el log. Una fila que se pinta activa y no pide
                    // nada es una mentira, y la tinta suave es la regla del repo: la letra se apaga, la
                    // clave sigue registrada.
                    val typesEnabled = RouteFamily.typesEnabled(legalPaths)
                    val typeState = rememberLazyListState()
                    RemoteUiLazyColumn(
                        RemoteUiKeys.SECTION_ROUTE_TYPE,
                        "tipo de ruta",
                        typeState,
                        rowsOf = { RemoteUiKeys.rowsOfRouteTypes() },
                        modifier = Modifier.heightIn(max = KoveScroll.WAYPOINTS.dp),
                        verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
                    ) {
                        items(RouteType.values()) { t ->
                            val key = RemoteUiKeys.settingsRouteType(t)
                            Row(
                                modifier = Modifier
                                    .remoteUiTarget(key, t.label, { onRouteType(t) })
                                    .fillMaxWidth()
                                    .remoteUiRing(key, KoveShape.ACTION.dp)
                                    .clickable { onRouteType(t) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    t.label,
                                    fontSize = KoveSp.BODY.sp,
                                    fontWeight = if (t == routeType) FontWeight.Bold else FontWeight.Normal,
                                    color = if (typesEnabled) Color.Unspecified else kovePalNow().soft,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                )
                                // `✓` es la opción que la forma tiene puesta; tocar otra la mueve, y
                                // la exclusión vive en el Flow, no en la fila (la TFT y el mapa leen
                                // la misma clave).
                                Text(if (t == routeType) "✓" else "", fontSize = KoveSp.BODY.sp)
                            }
                        }
                    }
                    RemoteUiScrollHint(typeState, night, "tipo de ruta")
                    // El interruptor del SDK, su propia fila dentro del bloque: pinta las líneas
                    // grises del mapa, no es un tipo de ruta, así que no es una de las cuatro.
                    val altKey = RemoteUiKeys.SETTINGS_ALT_ROUTES
                    Row(
                        modifier = Modifier
                            .remoteUiTarget(altKey, "Alternativas (líneas grises)", { onShowAlt(!showAltRoutes) })
                            .fillMaxWidth()
                            .remoteUiRing(altKey, KoveShape.ACTION.dp)
                            .clickable { onShowAlt(!showAltRoutes) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Alternativas (pintar líneas grises)",
                            fontSize = KoveSp.BODY.sp,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text(if (showAltRoutes) "✓" else "", fontSize = KoveSp.BODY.sp)
                    }
                    Text(
                        if (typesEnabled) "tocar una opción la pone, y la ruta se calcula con ella"
                        else "opciones desactivadas: ${RouteFamily.reasonDisabled(legalPaths)}",
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Section("Telemetría") {
                    // **La carta de telemetría** (A35, la petición del rider del 2026-11-27): `Bat`, `Aut`, `Comb`,
                    // pegada al **borde de abajo a la izquierda** del mapa, y la carta de ruta apilada encima. La
                    // regla de qué filas se pintan vive en `core/Telemetry.kt` (norma dura 3), y la pintan las dos
                    // superficies. La carta es **superficie de solo lectura**: no registra clave de anillo (norma
                    // dura 2, el precedente es la **línea de progreso**). La forma Ajustes no se espeja, así que la
                    // clave es de teléfono, y `tools/ring-keys.ps1` no escanea este archivo.
                    val flags = KoveState.telemetryFlags.collectAsState().value
                    Telemetry.ROWS.forEach { (flag, label) ->
                        val key = RemoteUiKeys.settingsTelemetry(flag)
                        val on = flag in flags
                        Row(
                            modifier = Modifier
                                .remoteUiTarget(key, label, { onTelemetry(flag, !on) })
                                .fillMaxWidth()
                                .remoteUiRing(key, KoveShape.ACTION.dp)
                                .clickable { onTelemetry(flag, !on) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                label,
                                fontSize = KoveSp.BODY.sp,
                                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            Text(if (on) "✓" else "", fontSize = KoveSp.BODY.sp)
                        }
                    }
                    Text(
                        Telemetry.stateLine(flags),
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "la batería la da Android sin permiso; autonomía y litros no tienen fuente en la cabecera " +
                            "hoy: la fila pinta sin dato hasta A35",
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Section("POI en la línea de ruta") {
                    // Las filas de la **línea de la izquierda** ([RouteLine], `ui/PhoneRouteLine.kt`): la
                    // línea se llena con la ruta y pinta las marcas que caen al lado de la carretera, con
                    // lo que **queda** hasta ellas. Tickar una categoría escribe `roadPoiCats`, el mismo
                    // Flow que manda la búsqueda del corredor (`RoadPois.refresh`, un `SearchNearby` por
                    // círculo) y lo que la línea pinta: no hay un segundo Flow ni una segunda clave de
                    // prefs. Las paradas y el destino **siempre** se pintan: son la ruta, no un tipo de
                    // POI. La línea es **read-only**: no registra clave, y la puerta del aviso de radar
                    // sigue siendo `📷` de las capas (`LAYERS_RADAR_WATCH`). La forma Ajustes no se espeja,
                    // así que la clave es de teléfono, y `tools/ring-keys.ps1` no escanea este archivo.
                    val poiKinds = KoveRuntime.roadPoiCats.collectAsState().value
                    val lineState = rememberLazyListState()
                    RemoteUiLazyColumn(
                        RemoteUiKeys.SECTION_LINE_POI,
                        "poi de la línea",
                        lineState,
                        rowsOf = { RemoteUiKeys.rowsOfLinePoi() },
                        modifier = Modifier.heightIn(max = KoveScroll.PAGE.dp),
                        verticalArrangement = Arrangement.spacedBy(KoveSpace.XS.dp),
                    ) {
                        items(RoadPois.CATS) { cat ->
                            val key = RemoteUiKeys.settingsLinePoi(cat.key)
                            val on = cat.key in poiKinds
                            Row(
                                modifier = Modifier
                                    .remoteUiTarget(key, cat.label, { onLinePoi(cat.key, !on) })
                                    .fillMaxWidth()
                                    .remoteUiRing(key, KoveShape.ACTION.dp)
                                    .clickable { onLinePoi(cat.key, !on) },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${cat.icon} ${cat.label}",
                                    fontSize = KoveSp.BODY.sp,
                                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(if (on) "✓" else "", fontSize = KoveSp.BODY.sp)
                            }
                        }
                    }
                    RemoteUiScrollHint(lineState, night, "poi de la línea")
                    Text(
                        RouteLine.kindsLabel(poiKinds),
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "la línea pinta lo que queda por delante, a ≤ ${"%.1f".format(RouteLine.MAX_OFF_KM)} km de la " +
                            "carretera: tope ${RouteLine.MAX_MARKS} en el móvil, ${RouteLine.MAX_PANEL_MARKS} en la TFT (no hay scroll)",
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "paradas ● y destino 🏁 se pintan siempre; 📷 sólo si la fila está on, y sólo cámaras que miran",
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "Radar no se busca en Places: lo contesta el censo de RadarStore en la misma carretera. " +
                            "El aviso de 1 Hz sigue en 📷 de las capas",
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }

                Section("Rutas solo por caminos legales") {
                    // La familia de rutas es la regla del rider: la carretera de carriles va a Google
                    // Maps, la carretera con caminos va al router. El interruptor es una sola fila, y
                    // la leyenda de la tabla de vías (`RouteFamily`) se escribe aquí, con la legalidad
                    // de cada vía para una moto, porque el tipo de vía es la puerta y el rider lleva la
                    // ley. La forma Ajustes no se espeja, así que la clave es de teléfono
                    // (`ring-keys.ps1` la lista como hueco de teléfono): el rider de la bici guía con la
                    // fila que el teléfono dejó, y la carta pintada lee la misma fila.
                    val legalPaths by KoveState.legalPathsOnly.collectAsState()
                    val osmHost by KoveState.osmRouterHost.collectAsState()
                    val legalKey = RemoteUiKeys.SETTINGS_LEGAL_PATHS
                    Row(
                        modifier = Modifier
                            .remoteUiTarget(legalKey, "Rutas solo por caminos legales", { onLegalPaths(!legalPaths) })
                            .fillMaxWidth()
                            .remoteUiRing(legalKey, KoveShape.ACTION.dp)
                            .clickable { onLegalPaths(!legalPaths) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Rutas solo por caminos legales",
                            fontSize = KoveSp.BODY.sp,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text(if (legalPaths) "✓" else "", fontSize = KoveSp.BODY.sp)
                    }
                    Text(
                        RouteFamily.labelOf(legalPaths),
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "set de siempre: autopista, autovía, nacional, comarcal, local, calle, " +
                            "servidumbre, camino público, track legal, ciclocalle, calzada compartida",
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "set de caminos (solo con la fila on): sendero, zona peatonal, senda, escaleras, " +
                            "camino de caballería, camino privado",
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "NO legales para moto: senda, escaleras, zona peatonal, camino de caballería, camino privado",
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "router: $osmHost",
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Section("Preview de la TFT") {
                    // El bolsillo no puede ver el frame que entra al encoder: con el móvil encendido la Kove
                    // espeja la pantalla del teléfono, así que la pantalla del teléfono **ya es** el preview
                    // de esa vía, y con el móvil apagado el pintado compone el frame en la sombra. El box
                    // pinta la **misma** fuente del encoder (el bitmap de `TftFrameSource.compose`), copiada
                    // a media resolución y cada 10 frames, nunca un segundo dibujado, y la línea de estado es
                    // la cadena que lee el log de campo, no un texto inventado. La fila es puerta sólo del
                    // móvil (el menú nunca se espeja), como la guía OSM.
                    val previewOn by KoveState.tftPreviewOn.collectAsState()
                    val previewBmp by KoveState.tftPreview.collectAsState()
                    val statusLine by KoveState.tftStatusLine.collectAsState()
                    val previewKey = RemoteUiKeys.SETTINGS_TFT_PREVIEW
                    Row(
                        modifier = Modifier
                            .remoteUiTarget(previewKey, "Preview de la TFT", { onTftPreview(!previewOn) })
                            .fillMaxWidth()
                            .remoteUiRing(previewKey, KoveShape.ACTION.dp)
                            .clickable { onTftPreview(!previewOn) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Ver en el teléfono el frame del pintado",
                            fontSize = KoveSp.BODY.sp,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text(if (previewOn) "✓" else "", fontSize = KoveSp.BODY.sp)
                    }
                    Box(
                        Modifier
                            .fillMaxWidth(0.42f)
                            .aspectRatio(TftPreview.ASPECT)
                            .koveCard(),
                        contentAlignment = Alignment.Center,
                    ) {
                        val bmp = previewBmp
                        if (bmp != null && !bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "el frame que entra al encoder",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(
                                "sin frame pintado",
                                fontSize = KoveSp.META.sp,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                    }
                    Text(
                        if (statusLine.isEmpty())
                            "el pintado no corre: con el móvil encendido la TFT espeja la pantalla del teléfono" else
                            statusLine,
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Section("Transparencia de las cartas") {
                    // Las superficies que van encima del mapa (la píldora, la carta de ruta, los tiles, los
                    // chips, la carta del radar, la tira de progreso) son **una** mesa: el alfa vive en
                    // `KovePanelAlpha` + `KoveState.panelTransparency`, leído por el móvil (`panelFill`) y por
                    // la TFT (`kovePalInt`), así que un control que solo moviera la carta del móvil sería una
                    // carta opaca para el rider que la lee en la moto. El percent es el **cuerpo que se quita**,
                    // no una escala sobre la translucencia de la mesa: **0 % es la carta opaca**, y las dos
                    // cartas de CartoDroid (el HUD `#7000` de día, el panel `#222222` al 80 % de noche) son
                    // **posiciones del slider** (56 % y 20 %), no el estado 0. El slider arrastra con el dedo
                    // del rider; el mando no arrastra, así que `●` es la puerta de **un paso**: sube 10 % y, al
                    // techo, vuelve a 0. Solo el **fill** de la carta se mueve: las letras, la hairline, el
                    // anillo y los acentos (cyan, yellow, red) no desvaneen, porque una carta que desvanece sus
                    // letras es una carta que el rider no puede leer a 60 km/h.
                    val alpha by KoveState.panelTransparency.collectAsState()
                    val alphaKey = RemoteUiKeys.SETTINGS_PANEL_ALPHA
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Transparencia de las cartas",
                            fontSize = KoveSp.BODY.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Text("$alpha %", fontSize = KoveSp.BODY.sp, color = kovePalNow().accent)
                    }
                    Slider(
                        value = alpha.toFloat(),
                        onValueChange = { onPanelAlpha(it.toInt()) },
                        valueRange = 0f..KovePanelAlpha.MAX.toFloat(),
                        steps = KovePanelAlpha.MAX / KovePanelAlpha.STEP - 1,
                        modifier = Modifier
                            .remoteUiTarget(
                                alphaKey,
                                "Transparencia $alpha %",
                                { onPanelAlpha(KovePanelAlpha.stepUp(alpha)) },
                            )
                            .remoteUiRing(alphaKey, KoveShape.FIELD.dp),
                    )
                    Text(
                        "0 % es la carta opaca; 80 % deja la carretera casi entera detrás de las cartas",
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    Text(
                        "la carta de CartoDroid está en 56 % de día y 20 % de noche",
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Section("Permisos") {
                    // La clave de cada fila es el id corto (`loc`, `ble`…), no el texto: el
                    // texto cambia con el estado (`✓ …` / `… — falta`), y el anillo tiene que
                    // seguir en la misma fila después de conceder el permiso. La fila completa
                    // es la que el rider lee, así que `●` es la puerta del permiso (Ajustes del
                    // sistema, el launcher, el recognizador: puertas de Activity, que sólo el
                    // teléfono puede abrir).
                    PermRow(
                        "loc",
                        "Ubicación (GPS para el SDK y el punto azul)",
                        permsLoc,
                        { onPerms(listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) },
                    )
                    PermRow(
                        "ble",
                        "Bluetooth (vínculo y escaneo BLE)",
                        permsBle,
                        { onPerms(listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)) },
                    )
                    PermRow(
                        "notif",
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
                        "overlay",
                        "Mostrar encima de otras apps (ventana del mapa en la TFT)",
                        overlayGranted,
                        { onRequestOverlay() },
                    )
                    PermRow(
                        "acc",
                        "Acceso de accesibilidad (música en la TFT)",
                        acc,
                        { onOpenAccessibility() },
                    )
                    // The remote is the ear of the phone: the key press only reaches the app when the
                    // phone is awake (a window with focus, or the accessibility ear with the permission).
                    // The field (2026-11-22, the phone in the pocket inside the hotspot) had 0 key lines
                    // while the rider was pressing, so the phone says which key it heard last.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
                    ) {
                        KoveStatusChip("Mando QXS-001", qxs.startsWith("última"))
                        Text(
                            qxs,
                            style = KoveType.meta,
                            color = kovePalNow().ink,
                            maxLines = 2,
                        )
                    }
                    PermRow(
                        "nacc",
                        "Acceso a notificaciones (llamadas en la TFT)",
                        nacc,
                        { onOpenNotificationAccess() },
                    )
                }

                Section("Registro") {
                    // Same overflow as the route card: `Compartir log` + `Ver todo` +
                    // `Vaciar pantalla` eat ≈350 dp of the ≈304 dp the card leaves, so the
                    // last button was measured with 0 px and wrapped one word per line
                    // (a tall vertical column). Two rows with `weight(1f)`: each button
                    // gets half the free width, so the words stay on one line.
                    Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
                        Button(
                            onShareLog,
                            modifier = Modifier
                                .weight(1f)
                                .remoteUiTarget(RemoteUiKeys.MAIN_SHARE_LOG, "Compartir log", onShareLog)
                                .remoteUiRing(RemoteUiKeys.MAIN_SHARE_LOG, KoveShape.FIELD.dp),
                        ) {
                            Text("Compartir log", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { showAll = !showAll },
                            modifier = Modifier
                                .weight(1f)
                                .remoteUiTarget(
                                    RemoteUiKeys.MAIN_LOG_EXPAND,
                                    if (showAll) "Ver menos" else "Ver todo",
                                    { showAll = !showAll },
                                )
                                .remoteUiRing(RemoteUiKeys.MAIN_LOG_EXPAND, KoveShape.FIELD.dp),
                        ) {
                            Text(if (showAll) "Ver menos" else "Ver todo", maxLines = 1)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp)) {
                        OutlinedButton(
                            onClearLog,
                            modifier = Modifier
                                .weight(1f)
                                .remoteUiTarget(RemoteUiKeys.MAIN_LOG_CLEAR, "Vaciar pantalla", onClearLog)
                                .remoteUiRing(RemoteUiKeys.MAIN_LOG_CLEAR, KoveShape.FIELD.dp),
                        ) {
                            Text("Vaciar pantalla", maxLines = 1)
                        }
                    }
                    Text(
                        "Fichero en el teléfono: ${KoveLog.filePath()}\n" +
                            "(rota a kovenav-fecha.log al llegar a 2 MB, se guardan 12 sesiones)",
                        fontSize = KoveSp.META.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                    val shown = (if (showAll) log.takeLast(200) else log.takeLast(24)).reversed()
                    Text(
                        "${log.size} líneas en memoria · de más nueva a más vieja (${shown.size} visibles)",
                        fontSize = KoveSp.META.sp,
                    )
                    shown.forEach { Text(it, fontSize = KoveSp.META.sp, fontFamily = FontFamily.Monospace) }
                }

                Section("Atribuciones") {
                    Text(
                        "Atribuciones: los componentes de Google Navigation SDK, Maps SDK y " +
                            "Places API incluidos en la app están bajo la licencia de Google " +
                            "(ver NOTICE.txt del SDK). El protocolo de la pantalla Kove se " +
                            "implementó a partir del proyecto open source KoveMirror " +
                            "(github.com/nakturk/kovemirror).",
                        fontSize = KoveSp.META.sp,
                    )
                }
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
        horizontalArrangement = Arrangement.spacedBy(KoveSpace.GAP.dp),
    ) {
        // The back arrow is a control of the ring, not just a touch target: with the phone in
        // the pocket, the ring has to be able to walk out of a sub-screen (`P4` in
        // `TODO-mando-ui.md`: the arrow was not in the ring, so the ring walked 5 tiles).
        // `● doble` is the same level (see the escape door above), and the rider reads the
        // arrow, so the arrow is what gets ringed.
        OutlinedButton(
            onClick = onBack,
            modifier = Modifier
                .remoteUiTarget(RemoteUiKeys.MAIN_BACK, "Volver al menú", onBack)
                .remoteUiRing(RemoteUiKeys.MAIN_BACK, KoveShape.FIELD.dp),
        ) { Text("← Main") }
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
    HorizontalDivider()
}

@Composable
private fun Tile(title: String, sub: String, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .remoteUiTarget(title, title, onClick)
            .fillMaxWidth()
            .remoteUiRing(title, KoveShape.ACTION.dp),
    ) {
        Column(modifier = Modifier.padding(KoveSpace.PAD.dp)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = KoveSp.SECTION.sp)
            Text(sub, fontSize = KoveSp.BODY.sp)
        }
    }
}

/**
 * One card section, the same shape in every screen: title on top, rows inside. The
 * Ajustes panel, the track lists, the WiFi rows and the permissions all use it, so the
 * rider reads the same layout everywhere. The card is the shared card surface (the same
 * radius, lift and hairline as the cards of the map), so the menu and the map are one family.
 */
@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    KoveSectionCard(title, modifier = Modifier.fillMaxWidth()) {
        content()
    }
}

@Composable
private fun WifiRow(
    n: WifiNetwork,
    savedSsid: String,
    onUseNetwork: (String) -> Unit,
    onJoinNetwork: (String) -> Unit,
) {
    // La regla de la fila es la misma regla de `WifiProbe.connectStepOf`: una red **guardada**
    // no se vuelve a elegir, se conecta; y la label del botón es la palabra que el rider ve y la
    // que el anillo nombra, así que `Conectar` (guardada) y `Unirse` (hay que escribir la
    // contraseña) son puertas distintas y la fila no miente.
    val saved = n.ssid == savedSsid
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = KoveSpace.XS.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                (if (n.bikeHotspot) "★ " else "") + n.ssid +
                    (if (n.bikeHotspot) "  (moto)" else "") +
                    (if (n.connected) "  · conectado" else "") +
                    (if (saved && !n.connected) "  · guardada" else ""),
                style = KoveType.cardTitle,
            )
            val detail = buildString {
                append(n.security)
                if (n.band.isNotEmpty()) append(" · ${n.band}")
                if (n.rssi != 0) append(" · ${n.rssi} dBm (${n.signal})")
                if (saved) append(" · guardada en el móvil")
                if (n.connected) append(" · IP ${n.phoneIp} · gw ${n.gateway}")
            }
            Text(detail, style = KoveType.mono, color = kovePalNow().soft)
        }
        if (n.connected) {
            val key = RemoteUiKeys.wifiUsar(n.ssid)
            OutlinedButton(
                onClick = { onUseNetwork(n.ssid) },
                modifier = Modifier
                    .remoteUiTarget(key, "Usar ${n.ssid}", { onUseNetwork(n.ssid) })
                    .remoteUiRing(key, KoveShape.FIELD.dp),
            ) { Text("Usar") }
        } else {
            val key = RemoteUiKeys.wifiJoin(n.ssid)
            val label = if (saved) "Conectar" else "Unirse"
            OutlinedButton(
                onClick = { onJoinNetwork(n.ssid) },
                modifier = Modifier
                    .remoteUiTarget(key, "$label ${n.ssid}", { onJoinNetwork(n.ssid) })
                    .remoteUiRing(key, KoveShape.FIELD.dp),
            ) { Text(label, maxLines = 1) }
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
    // Ajustes opens with this card, so the panel and the settings read the same.
    Section("Enlace con la moto · TFT y TCP") {
        // The five link chips must never share one line: a plain Row gives each
        // chip the width that is left, and the last one «Mirror» was squeezed to
        // five dp, so its letters went down the screen one by one. FlowRow puts
        // three on the first line and the rest below, each chip with the width it
        // needs, and `maxLines = 1` makes any overflow an ellipsis, not a column.
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(KoveSpace.SM.dp),
            maxItemsInEachRow = 3,
        ) {
            Chip("BLE", ble)
            Chip("Control", control)
            Chip("Vídeo", video)
            Chip("HB", heartbeat)
            Chip("Mirror", mirroring)
            Chip("Servicio", running)
        }
        Text(
            "IP ${ip} · gateway ${gateway} · ${bytes / 1024} KB · frames ${frames}",
            style = KoveType.body,
        )
        Text(
            "Pantalla TFT: display $tftDisplay · $tftWindow",
            style = KoveType.bodyBold,
        )
        // Field diagnosis: the rider reads the missing step in words, no PC needed.
        if (running && !video) {
            Text(
                "La moto no abre el puerto de vídeo (15456): el teléfono tiene que estar " +
                    "en el hotspot CQKY_… de la moto; la TFT arranca la pantalla al " +
                    "recibir la orden de mirroring.",
                style = KoveType.meta,
                color = kovePalNow().accent,
            )
        }
        if (running && tftWindow == "sin ventana") {
            Text(
                "La TFT está pintando teselas, no espejando el móvil: el espejo de la pantalla " +
                    "necesita que aceptes «capturar pantalla» al Iniciar mirroring. Sin esa aceptación " +
                    "el mapa del teléfono no se mueve en la Kove.",
                style = KoveType.meta,
                color = kovePalNow().accent,
            )
        }
    }
}

/**
 * One permission row: the state word and its grant door. The row carries the ring, keyed on
 * the short id (not on the label, which changes with `✓` / `— falta`), so the ring stays on the
 * permission after it is granted, and `●` opens the door of the permission (Ajustes, el launcher
 * de overlays, el recognizador: puertas de Activity, que sólo el teléfono puede abrir).
 */
@Composable
private fun PermRow(id: String, label: String, ok: Boolean, action: () -> Unit) {
    val key = RemoteUiKeys.perm(id)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (ok) "✓ $label" else "$label — falta",
            style = KoveType.body,
            modifier = Modifier.weight(1f),
            color = if (ok) kovePalNow().accent else kovePalNow().accent,
        )
        OutlinedButton(
            onClick = action,
            modifier = Modifier
                .remoteUiTarget(key, (if (ok) "Revisar " else "Conceder ") + label, action)
                .remoteUiRing(key, KoveShape.FIELD.dp),
        ) { Text(if (ok) "Revisar" else "Conceder", maxLines = 1) }
    }
}

/**
 * The link chips of the status card: the state is the colour of the chip and its outline, so
 * `BLE ✓` is the cyan chip (`accent`) of a live link and `Vídeo —` is the yellow chip (`warn`) of
 * a link that is not there. The chip is the shared stadium of the app (see [KoveStatusChip]), so
 * the menu and the map read the same sign.
 */
@Composable
private fun Chip(label: String, on: Boolean) {
    KoveStatusChip(label, on)
}
