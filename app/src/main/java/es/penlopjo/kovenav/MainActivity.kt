package es.penlopjo.kovenav

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.BatteryReader
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.SosMessage
import es.penlopjo.kovenav.core.NightPreference
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.nav.OsmRouter
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.kove.BleBonds
import es.penlopjo.kovenav.kove.QxsMediaBrowserService
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.mirror.MirrorService
import es.penlopjo.kovenav.ride.SosSender
import es.penlopjo.kovenav.ui.PhoneUi
import es.penlopjo.kovenav.ui.RemoteUiScreen
import es.penlopjo.kovenav.ui.isManualPin
import es.penlopjo.kovenav.ui.theme.KoveNavTheme
import es.penlopjo.kovenav.ui.theme.KovePanelAlpha
import es.penlopjo.kovenav.wifi.WifiProbe
import es.penlopjo.kovenav.wifi.clearJoinLanded
import es.penlopjo.kovenav.wifi.openWifiSettings
import es.penlopjo.kovenav.wifi.setAutoMirror

/**
 * Phone UI: find the bike hotspot, search destinations, build the route, start /
 * stop mirroring to the Kove TFT and watch the link status. The heavy work lives in
 * [es.penlopjo.kovenav.mirror.MirrorService] and the Navigation SDK controller;
 * this activity only drives them.
 */
class MainActivity : ComponentActivity() {

    internal lateinit var prefs: SharedPreferences
    internal var lastLocation: LatLng? = null

    internal val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        grants.forEach { (perm, granted) ->
            KoveLog.add("perm", "$perm ${if (granted) "granted" else "DENIED"}")
        }
        refreshPerms()
        if (grants[Manifest.permission.ACCESS_FINE_LOCATION] == true) fetchLastLocation()
    }

    /** Dictated destination: the system voice UI returns the phrase, which the phone
     *  UI picks up through KoveState.voiceSearch (one-shot channel). */
    internal val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        val q = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!q.isNullOrBlank()) {
            KoveState.voiceSearch.value = q
            KoveLog.add("voz", "dictado: $q")
        }
    }

    /** The rider grants "display over other apps" in the system page; re-check on return. */
    internal val overlayLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { _ ->
        val ok = Settings.canDrawOverlays(this)
        KoveState.overlayGranted.value = ok
        KoveLog.add("perm", "overlay ${if (ok) "granted" else "DENIED"}")
    }

    /** **La aceptación de la pantalla del móvil para el espejo.** With the phone awake, the TFT shows
     *  the phone screen, and Android only lets the service project once the rider answered this dialog.
     *  The result (code + data) travels with the start of the mirroring, so the service builds the
     *  `MediaProjection` after it is foreground. Refusing the dialog is a legal answer: the log says the
     *  TFT keeps painting tiles, and the phone screen is not mirrored.
     *
     *  Only an activity can launch the capture dialog, so the button `Iniciar mirroring` goes through
     *  here once, before the service starts. */
    internal var pendingMac = ""
    internal var pendingSsid = ""
    internal val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        if (res.resultCode == Activity.RESULT_OK && res.data != null) {
            KoveRuntime.startMirror(this, pendingMac, pendingSsid, res.resultCode, res.data)
        } else {
            KoveLog.add(
                "espejo",
                "el móvil no aceptó capturar la pantalla: el mirroring pinta con teselas y la TFT no " +
                    "espeja el teléfono (Iniciar mirroring vuelve a preguntar)",
            )
        }
    }

    /** El selector del sistema de contactos del SOS (Todo T2.2): el rider escoge un
     *  contacto, se lee su número y nombre, y se guarda (como mucho [SosSender.MAX_CONTACTS],
     *  sin duplicados). Sin `READ_CONTACTS` concedido no se puede leer el número y se registra. */
    internal val sosContactLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        val current = SosSender.loadContacts(this)
        val uri = res.data?.data
        val picked = if (res.resultCode == Activity.RESULT_OK && uri != null) {
            runCatching {
                contentResolver.query(
                    uri,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.NUMBER,
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ),
                    null, null, null,
                )?.use { c ->
                    if (c.moveToFirst()) {
                        SosSender.Contact(c.getString(0).orEmpty(), c.getString(1).orEmpty())
                    } else {
                        null
                    }
                }
            }.getOrNull()
        } else {
            null
        }
        when {
            res.resultCode != Activity.RESULT_OK -> KoveLog.add("sos", "selector de contactos cancelado")
            picked == null || picked.phone.isBlank() ->
                KoveLog.add("sos", "no se pudo leer el número del contacto (¿READ_CONTACTS concedido?)")
            current.any { it.phone == picked.phone } ->
                KoveLog.add("sos", "ese contacto ya está en la lista")
            else -> {
                val updated = current.toMutableList()
                updated.add(picked)
                SosSender.saveContacts(this, updated)
                KoveLog.add("sos", "contacto SOS añadido: ${SosMessage.maskPhone(picked.phone)}")
            }
        }
    }

    internal val importLauncher = registerRouteImport()
    internal val autoIdentityInstaller = registerAutoIdentityInstaller()

    override fun onDestroy() {
        super.onDestroy()
        if (KoveRuntime.activity === this) KoveRuntime.activity = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // La puerta de banco del espejo lanza el diálogo de capturar por la misma ruta que el dedo del rider
        // (`projectionLauncher`), y ese launcher es de la actividad.
        KoveRuntime.activity = this
        prefs = PreferenceManager.getDefaultSharedPreferences(this)
        // The session that hears the QXS-001 must live in a MediaBrowserService, and the
        // service can only be started from the foreground: starting it from the Application
        // threw BackgroundServiceStartNotAllowedException and killed the launch.
        runCatching { startService(Intent(this, QxsMediaBrowserService::class.java)) }
            .onFailure { e -> KoveLog.add("mando", "el servicio de media no arrancó: ${e.message}") }
        requestPermissions()
        fetchLastLocation()
        // The route and the map style survive the MIUI process kill, which is what
        // happens to a background app on this phone.
        val restored = RouteStore.load(this)
        KoveRuntime.route.value = restored
        // The saved JSON only has coordinates for the waypoints FetchPlace answered
        // before the kill. A waypoint without coordinates cannot be drawn: the map
        // overlay and the GPX are keyed by them, so the phone map shows nothing. Every
        // one missing is fetched again at startup and persisted when it lands.
        restored.filter { !it.isManualPin() && RouteStore.coords.value[it.placeId] == null }.forEach { p ->
            KoveRuntime.search?.placeCoord(p.placeId) { _, _ ->
                RouteStore.save(this, KoveRuntime.route.value)
            }
        }
        // El modo de paleta (Todo T1.5): `KEY_NIGHT_MODE` si existe; si no, las instalaciones
        // viejas solo tienen el boleano `KEY_NIGHT` y se migra conservando su elección manual
        // (true = Noche, false = Día). El valor efectivo lo deriva `NightWatcher` del modo.
        val nightModeOrdinal = if (prefs.contains(KEY_NIGHT_MODE)) {
            prefs.getInt(KEY_NIGHT_MODE, NightPreference.DIA.ordinal)
        } else {
            if (prefs.getBoolean(KEY_NIGHT, false)) NightPreference.NOCHE.ordinal else NightPreference.DIA.ordinal
        }
        KoveState.nightPreference.value = NightPreference.entries.getOrElse(nightModeOrdinal) { NightPreference.DIA }
        KoveState.mapType.value = prefs.getInt(KEY_MAP_TYPE, GoogleMap.MAP_TYPE_NORMAL)
        // The traffic layer and the voice guidance survive a process kill: a ride is
        // planned before the rider gets on the bike, and the app is often killed.
        KoveState.trafficEnabled.value = prefs.getBoolean(KEY_TRAFFIC, false)
        KoveState.voiceGuidance.value = prefs.getBoolean(KEY_VOICE, true)
        // How the route is computed also survives the kill: the route type is chosen before the
        // ride, in the same session the traffic layer is. It is one option of the Ajustes block, so
        // the key of the type is stored, not the two avoid flags (the 4 combinations of the two
        // booleans son las 4 opciones, y un tipo perdido de clave cae a la ruta más rápida).
        KoveState.routeType.value = RouteType.fromKey(prefs.getString(KEY_ROUTE_TYPE, RouteType.Fastest.key) ?: RouteType.Fastest.key)
        // The alternate lines survive the kill: a rider who cleared the extra lines from
        // the map (the route is read cleaner without them) gets the map clean after a
        // restart, not a map that came back with four gray lines.
        KoveState.showAltRoutes.value = prefs.getBoolean(KEY_SHOW_ALT, true)
        // La familia de rutas sobrevive al kill del proceso: el rider que abrió `Rutas solo por caminos
        // legales` (la familia OFFROAD) la vuelve a tener tras el arranque, y el servidor se lee de prefs,
        // así que un router propio es la misma puerta que el público.
        KoveState.legalPathsOnly.value = prefs.getBoolean(KEY_LEGAL_PATHS, false)
        KoveState.osmRouterHost.value =
            prefs.getString(KEY_OSM_HOST, OsmRouter.DEFAULT_HOST) ?: OsmRouter.DEFAULT_HOST
        // La transparencia de las cartas sobrevive al kill del proceso MIUI: el rider que puso el
        // panel al 40 % para ver la carretera bajo las cartas (la carta de ruta en la TFT a mediodía)
        // recibe el mismo panel tras el arranque, no una carta opaca que volvió sola.
        KoveState.panelTransparency.value =
            prefs.getInt(KEY_PANEL_ALPHA, KovePanelAlpha.DEFAULT).coerceIn(0, KovePanelAlpha.MAX)
        // The radar watch survives the kill: a rider who silences the radar alerts on a
        // ride expects them to stay silent when the app is restarted mid-ride.
        KoveState.radarWatchOn.value = prefs.getBoolean(KEY_RADAR_WATCH, true)
        // The camera mirror survives the kill: the rider who turned it off in the middle of
        // a ride (the escape hatch when the mirror misbehaves) gets the two maps
        // independent after the restart, not a mirror that came back by itself.
        KoveState.mirrorOn.value = prefs.getBoolean(KEY_MIRROR, true)
        // The UI mirror survives the kill: a rider who turned it off to save battery (the
        // panel window drawing costs a Compose composition at 600x1024) gets it off after
        // a restart, not back on by itself.
        KoveState.tftUiMirror.value = prefs.getBoolean(KEY_TFT_UI, true)
        // **El encaje del espejo y los dos pads sobreviven al kill del proceso MIUI** (A36): la lectura vive en
        // `MainActivityTft.kt`, y la regla del encaje es `core/MirrorFrame.kt`.
        loadMirrorFit()
        // **Las banderas de telemetría sobreviven al kill** (A35): la carta que el rider parametriza en Ajustes
        // es la misma tras el arranque, y la misma en las dos superficies (la regla vive en `core/Telemetry.kt`).
        KoveState.telemetryFlags.value = prefs.getString(KEY_TELEMETRY, "battery range fuel")
            .orEmpty().split(" ").filter { it.isNotEmpty() }.toSet()
        // Which POIs the rider wants along the route also survives the kill: the corridor
        // is re-searched at startup with the restored route, so the list comes back.
        KoveRuntime.roadPoiCats.value = prefs.getString(KEY_POI_CATS, "").orEmpty()
            .split(",")
            .filter { it.isNotEmpty() }
            .toSet()
        WifiProbe.setAutoMirror(prefs.getBoolean(KEY_AUTO, false))
        loadAutoConnect()
        // **La batería del teléfono** (A35): Android la publica sin permiso en el sticky `ACTION_BATTERY_CHANGED`.
        // La lectura alimenta `KoveState.batteryPct`, y las dos superficies la pintan en la fila `Bat`.
        BatteryReader.start(this)
        // La red guardada entra en el Flow al arrancar: el proceso se mata en el bolsillo, y la
        // respuesta de «está guardada» tiene que ser la misma tras el arranque que antes.
        WifiProbe.loadSavedSsid(this)
        // The notification's "Compartir registro" action lands here.
        if (intent.action == MirrorService.ACTION_SHARE) KoveLog.share(this)

        setContent {
            KoveNavTheme {
                RemoteUiScreen("main") {
                PhoneUi(
                savedMac = prefs.getString(KEY_MAC, "").orEmpty(),
                savedSsid = prefs.getString(KEY_SSID, "").orEmpty(),
                onLocateWifi = { WifiProbe.refresh(this) },
                onOpenWifiSettings = { WifiProbe.openWifiSettings(this) },
                onUseNetwork = { ssid -> WifiProbe.saveBikeSsid(this, ssid) },
                onJoinNetwork = { ssid -> joinNetworkDoor(ssid) },
                onJoinLanded = { ssid ->
                    KoveRuntime.startMirror(this, prefs.getString(KEY_MAC, "").orEmpty(), ssid)
                    WifiProbe.clearJoinLanded()
                },
                // One press for the whole link, in the order Android allows: first the
                // phone joins the bike hotspot (the system shows the confirmation, the
                // app cannot join silently), and only once inside, mirroring starts.
                // Starting the TCP servers outside the hotspot is useless: the ports
                // sit on mobile data and the TFT can never reach the phone.
                onConnectBike = { mac, ssid -> connectBike(mac, ssid) },
                onScanBle = { BleBonds.refresh(this) },
                onRequestOverlay = { requestOverlayDoor() },
                onUseBondedMac = { mac ->
                    prefs.edit { putString(KEY_MAC, mac) }
                    KoveLog.add("ble", "MAC guardado: $mac")
                },
                onShareLog = { KoveLog.share(this) },
                onClearLog = { KoveLog.clear() },
                onRouteType = { t -> routeTypeDoor(t) },
                onShowAlt = { on -> showAltDoor(on) },
                onLegalPaths = { on -> legalPathsDoor(on) },
                onLinePoi = { key, on -> linePoiDoor(key, on) },
                onTelemetry = { key, on -> telemetryDoor(key, on) },
                onPanelAlpha = { t -> panelAlphaDoor(t) },
                onMirrorMode = { m -> mirrorModeDoor(m) },
                onMirrorMargins = { margins -> mirrorMarginsDoor(margins) },
                onAndroidAutoMargins = { margins -> androidAutoMarginsDoor(margins) },
                onAndroidAutoStretch = { on -> androidAutoStretchDoor(on) },
                onAndroidAutoDpi = { dpi -> androidAutoDpiDoor(dpi) },
                onAndroidAuto = { on -> androidAutoDoor(on) },
                onAndroidAutoStandalone = { on -> androidAutoStandaloneDoor(on) },
                onInstallAutoIdentity = { installAutoIdentity() },
                onSelectAutoIdentity = { selectAutoIdentity() },
                // The radar census and its refresh live in this form now, not in the
                // layers panel: this menu is a form, and the census is a dataset the map
                // never paints (see the panel comment). Same daily cache the map uses, so
                // the first press asks Overpass and the rest read the file on the APK.
                onUpdateCensus = { RadarStore.refreshDaily(this, force = true) },
                onSearch = { query, result ->
                    KoveRuntime.search?.predictions(query, lastLocation, result)
                },
                onAddToRoute = { p -> addToRouteDoor(p) },
                onRemoveFromRoute = { p -> RouteOps.removeWp(this, p) },
                onMoveWp = { p, d -> RouteOps.moveWp(this, p, d) },
                onAddGpsStop = {
                    val loc = lastLocation
                    if (loc == null) {
                        KoveLog.add("ruta", "sin posición: no hay fix GPS todavía (la puerta lo dice, no se inventa)")
                    } else {
                        RouteOps.addGpsStop(this, loc.latitude, loc.longitude)
                    }
                },
                onCloseLoop = { RouteOps.closeLoop(this, "Rutas y tracks") },
                onClearRoute = { RouteOps.clearRoute(this, "Ajustes") },
                onInvertRoute = { RouteOps.invertWp(this, "Ajustes") },
                onExportGpx = { exportGpxDoor() },
                onImportRoute = { importRouteDoor() },
                // La gasolinera en ruta (Todo T1.3): su puerta vive en MainActivityRouteDoors.kt.
                onAddFuelStop = { addFuelStopDoor() },
                // La biblioteca de rutas y favoritos (Todo T1.2): sus puertas viven en
                // MainActivityLibraryDoors.kt y las reglas en RouteLibraryStore (core).
                onSaveRoute = { name -> saveRouteDoor(name) },
                onLoadRoute = { id -> loadRouteDoor(id) },
                onDeleteRoute = { id -> deleteRouteDoor(id) },
                onRenameRoute = { id, name -> renameRouteDoor(id, name) },
                onExportEntryGpx = { id -> exportEntryGpxDoor(id) },
                onToggleFavorite = { p -> toggleFavoriteDoor(p) },
                onUseFavorite = { name -> useFavoriteDoor(name) },
                onRemoveFavorite = { name -> removeFavoriteDoor(name) },
                // Las tracks del mapa (Todo Fase D, D5): sus puertas viven en
                // MainActivityTrackDoors.kt y las reglas en MapTrackStore (core).
                onImportTrackUri = { uri -> importTrackUriDoor(uri) },
                // El roadbook OpenRally (Todo T4.2): sus puertas viven en
                // MainActivityRoadbookDoors.kt y la mesa en RoadbookStore (core).
                onImportRoadbookUri = { uri -> importRoadbookUriDoor(uri) },
                onClearRoadbook = { clearRoadbookDoor() },
                onShiftRoadbookRow = { delta -> shiftRoadbookRowDoor(delta) },
                onPdfShift = { delta -> pdfShiftDoor(delta) },
                onGenerateRoadbook = { generateRoadbookFromRouteDoor() },
                onToggleTrackVisible = { id, v -> toggleTrackVisibleDoor(id, v) },
                onToggleTrackInverted = { id, v -> toggleTrackInvertedDoor(id, v) },
                onCycleTrackStyle = { id, axis -> cycleTrackStyleDoor(id, axis) },
                onRemoveTrack = { id -> removeTrackDoor(id) },
                onFollowTrack = { id -> followTrackDoor(id) },
                onSimulate = { on, speed -> simulateDoor(on, speed) },
                // Special access pages the rider grants once (media reader, caller reader).
                onOpenAccessibility = { openAccessibilityDoor() },
                onOpenNotificationAccess = { openNotificationAccessDoor() },
                onShowMap = { startActivity(Intent(this, MapPreviewActivity::class.java)) },
                onStartNav = { simulate, speed ->
                    // Pedida del rider 2026-12-26: «Navegar» sigue la ruta seleccionada. Sin fila
                    // tocada y con tanda contestada, sigue laMás rápida (la fila 0, la misma puerta
                    // que tocar la fila), para no navegar otra ruta de la que el rider ve.
                    if (KoveState.routeVariants.value.isNotEmpty() && KoveState.selectedRow.value < 0) {
                        // La PRIMERA fila que se pinta: con sondas sin carretera fuera, la fila 0
                        // de la tanda puede no estar en la carta.
                        val first = RouteFamily.rowsOf(
                            KoveState.legalPathsOnly.value,
                            KoveState.routeVariants.value,
                            KoveState.osmPlan.value,
                            KoveState.selectedRow.value,
                        ).firstOrNull()
                        if (first != null) RouteOps.pickRow(first.index, "Rutas y tracks")
                    }
                    startNavDoor(simulate, speed)
                    // `Navegar` se va al mapa: la guía arranca y el mapa es lo que el rider ve.
                    startActivity(Intent(this, MapPreviewActivity::class.java))
                },
                onCalcRoute = {
                    // Pedida del rider el 2026-12-26: calcular no se va al mapa; las filas llegan
                    // a la sección «Rutas calculadas» de «Rutas y tracks» y se eligen ahí.
                    RouteOps.calcVariants("Rutas y tracks")
                },
                onPickRoute = { n -> RouteOps.pickRow(n, "Rutas y tracks") },
                onStopNav = { KoveRuntime.nav?.stopNavigation() },
                onAcceptTerms = { KoveRuntime.nav?.ensureTerms(this) },
                onStartMirror = { mac, ssid -> connectBike(mac, ssid) },
                onCapturePhone = { mac, ssid -> capturePhoneDoor(mac, ssid) },
                onUseAppPanel = { KoveRuntime.useAppPanel(this) },
                onStopMirror = { KoveRuntime.stopMirror(this) },
                onToggleNight = { toggleNightDoor() },
                onToggleAuto = { toggleAutoDoor() },
                onToggleAutoConnect = { toggleAutoConnect() },
                onToggleSos = { toggleSosDoor() },
                onToggleMessageSender = { toggleMessageSenderDoor() },
                onToggleCurveAlert = { toggleCurveAlertDoor() },
                onToggleSpeedAlert = { toggleSpeedAlertDoor() },
                onToggleTrackGuard = { toggleTrackGuardDoor() },
                onToggleAemetAlerts = { toggleAemetAlertsDoor() },
                onPickSosContact = { pickSosContactDoor() },
                onTestSos = { testSosDoor() },
                onVoiceSearch = { voiceSearchDoor() },
                onPerms = { perms -> grantMissing(perms) },
                onRequestBattery = { requestBatteryUnrestricted() }, onOpenAppSettings = { openAppSettings() },
                // `● doble` at the root of the menu and the Android arrow atrás are the same door
                // (see `RemoteUiFocus.registerEscape` in `ui/PhoneUi.kt` and the `BackHandler` of
                // `ui/RemoteUiCompose.kt`): this is the root case. **The app is not turned off**: the
                // menu goes back to the launcher with the activity alive, so the mirroring service,
                // the navigation and the log survive the press, and the rider gets the same form back
                // from recents. `finish()` killed the activity and the projection launcher with it, so
                // the next `Iniciar mirroring` had to be asked from a new activity.
                onBack = {
                    KoveLog.add("mando", "atrás: el menú se minimiza al launcher (la app sigue encendida, el espejo sigue vivo)")
                    moveTaskToBack(true)
                },
            )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        KoveState.overlayGranted.value = Settings.canDrawOverlays(this)
        refreshPerms()
        startBikeWatch()
        // The menu screen is in front: its tiles are the ring.
        RemoteUiFocus.activeOwner.value = "main"
    }

    /**
     * ◀ ▶ ● of the QXS-001, measured on the phone: the phone policy sends the media keys to
     * the **focused window**, so the KoveNav window gets `KEYCODE_MEDIA_PLAY_PAUSE`,
     * `KEYCODE_MEDIA_PREVIOUS` and `KEYCODE_MEDIA_NEXT` from the HID device (`deviceId=17`),
     * and `dispatchKeyEvent` is the only door a foreground app has for them. Returning true
     * consumes the press, so a `●` of the remote does not pause the music app behind KoveNav.
     *
     * ▲▼ never come here: the volume keys are answered by the phone's own volume policy, and
     * KoveNav receives them through the remote volume provider of [QxsMediaRemote].
     *
     * This is the foreground path. With the phone asleep in the pocket there is no focused
     * window, so the media session of [QxsMediaRemote] and [QxsButtonReceiver] are the
     * background path.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (RemoteControlManager.windowKey(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        stopBikeWatch()
        // The ring leaves only when the screen is on; asleep it stays (remote + its memory).
        releaseMenuRing()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == MirrorService.ACTION_SHARE) KoveLog.share(this)
    }


    companion object {
        const val KEY_MAC = "ble_mac"
        const val KEY_SSID = "hotspot_ssid"
        const val KEY_NIGHT = "night_style"
        /** El modo de paleta (Todo T1.5): `0` = Día, `1` = Noche, `2` = Auto (ordinales de
         *  `NightPreference`). Sustituye al boleano `KEY_NIGHT`; las instalaciones viejas se
         *  migran leyéndolo como respaldo (quien ya tenía elección manual, la conserva). */
        const val KEY_NIGHT_MODE = "night_mode"
        const val KEY_AUTO = "auto_mirror"
        const val KEY_MAP_TYPE = "map_type"
        const val KEY_TRAFFIC = "traffic_layer"
        const val KEY_VOICE = "voice_guidance"
        /** The POI categories ticked in the map's route card (`gas,radar,...`). */
        const val KEY_POI_CATS = "road_poi_cats"
        /** The radar watch switch of the layers panel (approach alerts on the 1 Hz feed). */
        const val KEY_RADAR_WATCH = "radar_watch"
        /** La caída y el SOS (Todo T2.2): apagado por defecto; el interruptor de Ajustes lo persiste. */
        const val KEY_SOS_ENABLED = "sos_enabled"
        /** El remitente de mensajes en la TFT (Todo T2.5): apagado por defecto; el interruptor de
         *  Ajustes lo persiste. */
        const val KEY_MESSAGE_SENDER = "message_sender_enabled"
        /** Las curvas peligrosas (Todo T2.6): apagadas por defecto; el interruptor de Ajustes lo persiste. */
        const val KEY_CURVE_ALERT = "curve_alert_enabled"
        /** El aviso de velocidad (Todo T2.6): apagado por defecto; el interruptor de Ajustes lo persiste. */
        const val KEY_SPEED_ALERT = "speed_alert_enabled"
        /** El guarda de la ruta sin guía (Todo Fase D, D1): apagado por defecto; el interruptor de Ajustes lo persiste. */
        const val KEY_TRACK_GUARD = "track_guard_enabled"
        /** Los avisos AEMET en ruta (Todo Fase D, D2): apagado por defecto; el interruptor de Ajustes lo persiste. */
        const val KEY_AEMET_ALERTS = "aemet_alerts_enabled"
        /** The camera mirror switch: one camera for the phone map and the TFT panel. */
        const val KEY_MIRROR = "mirror_camera"
        /** El modo de encajar el teléfono en la TFT ([MirrorFrame.FIT] / [MirrorFrame.STRETCH]). */
        const val KEY_MIRROR_MODE = "mirror_mode"
        const val KEY_MIRROR_TOP = "mirror_margin_top"
        const val KEY_MIRROR_BOTTOM = "mirror_margin_bottom"
        const val KEY_AUTO_TOP = "android_auto_margin_top"
        const val KEY_AUTO_BOTTOM = "android_auto_margin_bottom"
        const val KEY_AUTO_STRETCH = "android_auto_stretch"
        /** Densidad que Android Auto anuncia a la unidad principal; defecto el dpi del panel. */
        const val KEY_AUTO_DPI = "android_auto_dpi"
        /** The mode of the handlebar remote (`RemoteControlManager.Mode`): `UI`, `MAP_ZOOM` or
         *  `MAP_PAN` (modo mapa zoom / modo mapa paneo, entered by `● long`). Written by
         *  the door `RemoteControlManager.modePersist` at the press of `● long`, and read at launch
         *  by `KoveNavApplication` (the manager is a singleton
         *  with no context), so a rider who left the camera in modo mapa(paneo) mid-ride gets the
         *  paneo back after the process kill, not the ring. A name that is not a mode of the enum
         *  (an old pref, a renamed mode) is modo UI. The two map modes **only exist on the
         *  screens that show a map** (the mapa of the phone, the panel with the phone asleep):
         *  on this menu the remote always works the ring, and `● long` does not change the
         *  mode there (see `RemoteControlManager.switchMode`). */
        const val KEY_MODE = "remote_mode"
        /** The UI mirror: the planning UI painted on the Kove panel window. */
        const val KEY_TFT_UI = "tft_ui_mirror"
        /** **Telemetría** (A35, la petición del rider del 2026-11-27): las tres banderas del grupo nuevo de
         *  Ajustes, una por fila de la carta (`Bat`, `Aut`, `Comb`). sobreviven al kill, como el espejo de UI. */
        const val KEY_TELEMETRY = "telemetry_flags"
        /** The SDK's alternate-lines switch (`AlternateRoutesStrategy.SHOW_ALL`): the gray
         *  Google Maps lines of the other routes of the same destination. */
        const val KEY_SHOW_ALT = "show_alt_routes"
        /** El alfa de las cartas que el rider pone en Ajustes (`Transparencia de las cartas`),
         *  en porcentaje: la mesa de diseño (`KovePanelAlpha`) lo multiplica sobre el fill base. */
        const val KEY_PANEL_ALPHA = "panel_alpha"
        /** El bloque **Tipo de ruta** de la forma Ajustes: la clave del [RouteType] elegido (las 4
         *  opciones excluyentes), no los dos boleanos de avoids, que se derivan del tipo. */
        const val KEY_ROUTE_TYPE = "route_type"
        /** El interruptor **Rutas solo por caminos legales** de la forma Ajustes: la familia de rutas
         *  (`RouteFamily`), apagado por defecto = Google Maps (ONROAD). */
        const val KEY_LEGAL_PATHS = RouteFamily.KEY_LEGAL_PATHS
        /** El servidor del router (Valhalla / OSRM). La default es la instancia pública de Valhalla. */
        const val KEY_OSM_HOST = "osm_host"
    }
}
