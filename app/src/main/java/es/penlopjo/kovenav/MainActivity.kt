package es.penlopjo.kovenav

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.core.BatteryReader
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.nav.OsmRouter
import es.penlopjo.kovenav.core.TftPreview
import es.penlopjo.kovenav.kove.BleBonds
import es.penlopjo.kovenav.kove.QxsMediaBrowserService
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.nav.navigate
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.GpxKml
import es.penlopjo.kovenav.mirror.MirrorService
import es.penlopjo.kovenav.ui.PhoneUi
import es.penlopjo.kovenav.ui.RemoteUiScreen
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.coordPin
import es.penlopjo.kovenav.ui.isManualPin
import es.penlopjo.kovenav.ui.theme.KoveNavTheme
import es.penlopjo.kovenav.ui.theme.KovePanelAlpha
import es.penlopjo.kovenav.wifi.WifiProbe
import es.penlopjo.kovenav.wifi.armBikeConnect
import es.penlopjo.kovenav.wifi.clearJoinLanded
import es.penlopjo.kovenav.wifi.isAutoMirror
import es.penlopjo.kovenav.wifi.openWifiSettings
import es.penlopjo.kovenav.wifi.selectSavedBike
import es.penlopjo.kovenav.wifi.setAutoMirror
import es.penlopjo.kovenav.wifi.start
import es.penlopjo.kovenav.wifi.stop
import es.penlopjo.kovenav.wifi.suggestJoin

/**
 * Phone UI: find the bike hotspot, search destinations, build the route, start /
 * stop mirroring to the Kove TFT and watch the link status. The heavy work lives in
 * [es.penlopjo.kovenav.mirror.MirrorService] and the Navigation SDK controller;
 * this activity only drives them.
 */
class MainActivity : ComponentActivity() {

    private lateinit var prefs: SharedPreferences
    private var lastLocation: LatLng? = null

    private val permissionLauncher = registerForActivityResult(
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
    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { res ->
        val q = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!q.isNullOrBlank()) {
            KoveState.voiceSearch.value = q
            KoveLog.add("voz", "dictado: $q")
        }
    }

    /** The rider grants "display over other apps" in the system page; re-check on return. */
    private val overlayLauncher = registerForActivityResult(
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
    private var pendingMac = ""
    private var pendingSsid = ""
    private val projectionLauncher = registerForActivityResult(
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

    /** Importing a touring route: the picker returns a content uri (GPX / KML). */
    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val next = GpxKml.importToRoute(this, uri, KoveRuntime.route.value)
        KoveRuntime.route.value = next
        RouteStore.save(this, next)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        KoveState.nightMode.value = prefs.getBoolean(KEY_NIGHT, false)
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
        // El preview de la TFT en el teléfono es un ajuste de banco: el rider que lo abrió para ver el
        // frame del pintado lo vuelve a tener tras el arranque, y la bandera manda la publicación en el
        // latido de pintado (`TftPreview.publish`), así que cerrada el bolsillo no paga copia.
        KoveState.tftPreviewOn.value = prefs.getBoolean(KEY_TFT_PREVIEW, false)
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
                onJoinNetwork = { ssid ->
                    // La fila usa la misma puerta de `Conectar`: la red **guardada** la selecciona la app
                    // (sugerencia sin preguntar + red actual soltada, y el mirroring arranca al entrar), y
                    // la red sin guardar es la que tiene que pedir la contraseña al sistema.
                    val saved = ssid == WifiProbe.savedSsid.value
                    if (saved) {
                        WifiProbe.armBikeConnect(prefs.getString(KEY_MAC, "").orEmpty(), ssid)
                        WifiProbe.selectSavedBike(this, ssid)
                    } else {
                        WifiProbe.suggestJoin(this, ssid, autoJoin = false)
                        WifiProbe.openWifiSettings(this)
                    }
                    WifiProbe.refresh(this)
                },
                onJoinLanded = { ssid ->
                    // The armed press landed inside the hotspot: only an activity can launch the
                    // capture consent, so the arm hands the door here and the service starts with
                    // the accepted projection (the same door as «Conectar moto» estando dentro).
                    pendingMac = prefs.getString(KEY_MAC, "").orEmpty()
                    pendingSsid = ssid
                    val mgr = getSystemService(MediaProjectionManager::class.java)
                    projectionLauncher.launch(mgr.createScreenCaptureIntent())
                    WifiProbe.clearJoinLanded()
                },
                // One press for the whole link, in the order Android allows: first the
                // phone joins the bike hotspot (the system shows the confirmation, the
                // app cannot join silently), and only once inside, mirroring starts.
                // Starting the TCP servers outside the hotspot is useless: the ports
                // sit on mobile data and the TFT can never reach the phone.
                onConnectBike = { mac, ssid -> connectBike(mac, ssid) },
                onScanBle = { BleBonds.refresh(this) },
                onRequestOverlay = {
                    val intent = Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName"),
                    )
                    overlayLauncher.launch(intent)
                },
                onUseBondedMac = { mac ->
                    prefs.edit().putString(KEY_MAC, mac).apply()
                    KoveLog.add("ble", "MAC guardado: $mac")
                },
                onShareLog = { KoveLog.share(this) },
                onClearLog = { KoveLog.clear() },
                // El bloque **Tipo de ruta** y el interruptor `Alternativas` de la forma Ajustes: el
                // tipo se aplica a las `RoutingOptions` del SDK, y el mapa recolecta el Flow y
                // recompute la ruta guiada (ver MapPreviewActivity). El bloque es de una sola
                // opción, así que se guarda la clave del tipo, no dos boleanos.
                onRouteType = { t ->
                    if (RouteFamily.typesEnabled(KoveState.legalPathsOnly.value)) {
                        KoveState.setRouteType(t)
                        prefs.edit().putString(KEY_ROUTE_TYPE, t.key).apply()
                    } else {
                        // OFFROAD: las dos esclusas son mandos del SDK, y el servidor público medido las
                        // ignora, así que la fila no escribe la preferencia: la razón se escribe en el log.
                        KoveLog.add("ruta", "tipo ${t.label} desactivado: ${RouteFamily.reasonDisabled(true)}")
                    }
                },
                onShowAlt = { on ->
                    KoveState.showAltRoutes.value = on
                    prefs.edit().putBoolean(KEY_SHOW_ALT, on).apply()
                    KoveLog.add("ruta", "líneas alternativas ${if (on) "encendidas" else "apagadas"}")
                },
                // El interruptor **Rutas solo por caminos legales**: la elección se persiste, y es la
                // familia entera (`RouteFamily.engineOf`): off = el SDK de Google, on = el router OSM, la
                // única puerta que mete un `track` y un camino legal en la carretera.
                onLegalPaths = { on ->
                    KoveState.setLegalPathsOnly(on, "Ajustes")
                    prefs.edit().putBoolean(KEY_LEGAL_PATHS, on).apply()
                },
                // Las filas **POI en la línea de ruta** de Ajustes: el tick escribe el único Flow de las
                // categorías (`roadPoiCats`), que manda la búsqueda del corredor (`MapPreviewActivity` lo
                // recolecta con `combine(route, roadPoiCats)`, así que no hay que refrescar aquí) y lo que
                // la línea de la izquierda pinta. Una línea de log por cambio, en las palabras que el
                // rider lee, y la misma clave de prefs que el tick del panel (`TftUiOps.poiCat`).
                onLinePoi = { key, on ->
                    val next = if (on) KoveRuntime.roadPoiCats.value + key else KoveRuntime.roadPoiCats.value - key
                    KoveRuntime.roadPoiCats.value = next
                    prefs.edit().putString(KEY_POI_CATS, next.joinToString(",")).apply()
                    val cat = RoadPois.CATS.firstOrNull { it.key == key }
                    KoveLog.add(
                        "pois",
                        "línea de ruta ${if (on) "activada" else "apagada"}: ${cat?.label ?: key} · " +
                            RouteLine.kindsLabel(next),
                    )
                },
                // **El grupo Telemetría de Ajustes** (A35, la petición del rider del 2026-11-27): una bandera
                // por fila de la carta (`Bat`, `Aut`, `Comb`). Las dos superficies leen el mismo Flow, y la regla
                // de qué filas se pintan vive en `core/Telemetry.kt` (norma dura 3). La carta es **superficie de
                // solo lectura**: no registra clave de anillo (norma dura 2).
                onTelemetry = { key, on ->
                    val next = if (on) KoveState.telemetryFlags.value + key else KoveState.telemetryFlags.value - key
                    KoveState.telemetryFlags.value = next
                    prefs.edit().putString(KEY_TELEMETRY, next.joinToString(" ")).apply()
                    KoveLog.add("ajustes", Telemetry.stateLine(next))
                },
                // El preview de la TFT: la bandera manda la publicación del frame del pintado, y al cerrar
                // el preview el bitmap se borra (la caja no muestra un frame de una guía que ya no se está
                // mirando, y el bitmap de 300x512 no se queda vivo en el proceso).
                onTftPreview = { on ->
                    KoveState.tftPreviewOn.value = on
                    prefs.edit().putBoolean(KEY_TFT_PREVIEW, on).apply()
                    if (!on) {
                        KoveState.tftPreview.value = null
                        KoveState.tftStatusLine.value = ""
                    }
                    KoveLog.add(
                        "tft-preview",
                        "preview del pintado ${if (on) "on (cada ${TftPreview.BEATS} frames, media resolución)" else "off"}",
                    )
                },
                // El slider **Transparencia de las cartas** de Ajustes: el alfa lo escribe la mesa de
                // diseño, y el móvil (`kovePal`) y la TFT pintada (`kovePalInt`) leen el mismo Flow, así
                // que aquí solo se persiste lo que la mesa ya escribió.
                onPanelAlpha = { t ->
                    val v = t.coerceIn(0, KovePanelAlpha.MAX)
                    if (v != KoveState.panelTransparency.value) {
                        KoveState.panelTransparency.value = v
                        KoveLog.add(
                            "carta",
                            "la transparencia de las cartas queda en $v % (0 es la carta opaca; 80 deja la carretera casi entera detrás)",
                        )
                    }
                    prefs.edit().putInt(KEY_PANEL_ALPHA, v).apply()
                },
                // The radar census and its refresh live in this form now, not in the
                // layers panel: this menu is a form, and the census is a dataset the map
                // never paints (see the panel comment). Same daily cache the map uses, so
                // the first press asks Overpass and the rest read the file on the APK.
                onUpdateCensus = { RadarStore.refreshDaily(this, force = true) },
                onSearch = { query, result ->
                    KoveRuntime.search?.predictions(query, lastLocation, result)
                },
                onAddToRoute = { p ->
                    // La misma puerta del `＋` de la carta (`RouteOps.appendWp`): el par repetido se niega
                    // y la escritura se loga. `route.value = next` a secas era un escritor silencioso, y
                    // el log de campo 2026-11-21 (`carta-no-abre`) midió la carta que se vaciaba stop a
                    // stop sin que ninguna línea escribiera quién la vació.
                    RouteOps.appendWp(this, p)
                    // Coordinates are needed for the map line, the TFT overlay and the
                    // GPX export: the autocomplete gives place ids, so FindPlace fills
                    // them in the background; when one lands, persist it.
                    KoveRuntime.search?.placeCoord(p.placeId) { _, _ ->
                        RouteStore.save(this, KoveRuntime.route.value)
                    }
                },
                onRemoveFromRoute = { p -> RouteOps.removeWp(this, p) },
                onClearRoute = { RouteOps.clearRoute(this, "Ajustes") },
                onMoveUp = { p -> RouteOps.moveWp(this, p, -1) },
                onMoveDown = { p -> RouteOps.moveWp(this, p, 1) },
                onInvertRoute = { RouteOps.invertWp(this, "Ajustes") },
                onExportGpx = {
                    val file = RouteStore.exportGpx(this, KoveRuntime.route.value)
                    if (file != null) KoveLog.shareFile(this, file, "application/gpx+xml", "ruta KoveNav")
                },
                onImportRoute = {
                    importLauncher.launch(
                        arrayOf(
                            "application/gpx+xml",
                            "application/vnd.google-earth.kml+xml",
                            "text/xml",
                            "text/plain",
                            // Un router OSM (OSRM, Valhalla, GraphHopper) responde GeoJSON o
                            // polyline: el rider guarda la respuesta y la importa por esta puerta.
                            "application/geo+json",
                            "application/json",
                        ),
                    )
                },
                // Special access pages the rider grants once (media reader, caller reader).
                onOpenAccessibility = {
                    try {
                        startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } catch (e: Exception) {
                        KoveLog.add("perm", "abrir ajustes de accesibilidad falló: ${e.message}")
                    }
                },
                onOpenNotificationAccess = {
                    try {
                        startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } catch (e: Exception) {
                        KoveLog.add("perm", "abrir acceso a notificaciones falló: ${e.message}")
                    }
                },
                onShowMap = { startActivity(Intent(this, MapPreviewActivity::class.java)) },
                onStartNav = { simulate, speed ->
                    KoveRuntime.nav?.navigate(
                        // A pin dropped on the map has no Places place id: its own
                        // coordinates are the destination, so the route keeps them.
                        KoveRuntime.route.value.map {
                            NavDestination(
                                title = it.primary,
                                placeId = if (it.isManualPin()) null else it.placeId,
                                latLng = it.coordPin(),
                            )
                        },
                        simulate,
                        speed,
                    )
                },
                onStopNav = { KoveRuntime.nav?.stopNavigation() },
                onAcceptTerms = { KoveRuntime.nav?.ensureTerms(this) },
                onStartMirror = { mac, ssid -> connectBike(mac, ssid) },
                onStopMirror = { KoveRuntime.stopMirror(this) },
                onToggleNight = {
                    val on = !KoveState.nightMode.value
                    KoveState.nightMode.value = on
                    prefs.edit().putBoolean(KEY_NIGHT, on).apply()
                    KoveLog.add("TFT", "estilo de mapa ${if (on) "nocturno" else "diurno"}")
                },
                onToggleAuto = {
                    val on = !WifiProbe.isAutoMirror()
                    WifiProbe.setAutoMirror(on)
                    prefs.edit().putBoolean(KEY_AUTO, on).apply()
                },
                onVoiceSearch = {
                    try {
                        voiceLauncher.launch(
                            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                .putExtra(
                                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                                )
                                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES"),
                        )
                    } catch (e: Exception) {
                        KoveLog.add("voz", "el teléfono no tiene reconocimiento de voz: ${e.message}")
                    }
                },
                onPerms = { perms -> grantMissing(perms) },
                // `● doble` at the root of the menu is the arrow atrás of the system, and the
                // door lives in the composition of the menu (see `RemoteUiFocus.registerEscape`
                // in `ui/PhoneUi.kt`): this is the root case, the activity goes back.
                onBack = { finish() },
            )
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        KoveState.overlayGranted.value = Settings.canDrawOverlays(this)
        refreshPerms()
        WifiProbe.start(this)
        BleBonds.refresh(this)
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
        WifiProbe.stop(this)
        // The screen the rider was looking at is covered: its controls leave the ring, so
        // `●` cannot press a tile that is behind the map.
        RemoteUiFocus.dropOwner("main")
        super.onStop()
    }

    /**
     * The «Conectar moto» / «Iniciar mirroring» action, shared by both screens so
     * they cannot drift: the bike hotspot first, because Android only joins a network
     * through a suggestion the rider has approved, then the mirroring service, which needs
     * the phone inside `CQKY_…` for the TFT to reach the TCP ports. Starting the service
     * outside the hotspot only produces a log line saying the TFT never opened port 17818.
     *
     * The four steps are the rule of `WifiProbe.connectStepOf`, written in core. The rider's
     * point is the middle one: with the bike WiFi **saved** and in range, the **app selects the
     * network itself** (`WifiProbe.selectSavedBike`) and connects, so the rider never goes back
     * to the WiFi picker, which asks for a password the phone already has. The press arms the
     * mirroring, so landing inside starts the service and the rider presses **once**, not twice.
     */
    private fun connectBike(mac: String, ssid: String) {
        val m = mac.trim()
        val s = ssid.trim()
        prefs.edit().putString(KEY_MAC, m).apply()
        // The SSID has one writer (`WifiProbe.saveBikeSsid`), so the Flow, the prefs and the
        // log line cannot drift.
        if (s.isNotEmpty()) WifiProbe.saveBikeSsid(this, s)
        val bike = WifiProbe.networks.value.firstOrNull { it.connected && it.bikeHotspot }
        val saved = WifiProbe.savedSsid.value
        val target = s.ifEmpty { saved }
        // The cache of this phone is often empty (`El sistema no deja escanear desde la app`), y eso
        // **no** es "la moto está fuera de rango": `UNKNOWN` deja que la app pida la red guardada.
        val scan = WifiProbe.scanStateOf(target, WifiProbe.networks.value)
        when (WifiProbe.connectStepOf(bike?.ssid.orEmpty(), saved, s, scan)) {
            WifiProbe.ConnectStep.MIRROR -> {
                KoveLog.add("conectar", "dentro del hotspot ${bike?.ssid} · IP ${bike?.phoneIp}: mirroring")
                // The mirror of the phone screen needs the rider's acceptance of the capture, asked in the
                // activity; the service builds the projection with the result it gets back.
                pendingMac = m
                pendingSsid = bike?.ssid.orEmpty()
                val mgr = getSystemService(MediaProjectionManager::class.java)
                projectionLauncher.launch(mgr.createScreenCaptureIntent())
            }
            WifiProbe.ConnectStep.JOIN_SAVED -> {
                // The press may type nothing (the root button uses what the app knows): the SSID to join is
                // the saved one, and the app **picks it itself** (`selectSavedBike`): suggestion without
                // asking + the current network dropped, so Android associates to the bike. Ajustes WiFi is
                // never opened for a network the phone has the password of.
                KoveLog.add(
                    "conectar",
                    "$target está guardada y a la vista: la app la selecciona desde la propia app y conecta, " +
                        "sin abrir Ajustes WiFi, y el mirroring arranca al entrar (una sola pulsación)",
                )
                WifiProbe.armBikeConnect(m, target)
                WifiProbe.selectSavedBike(this, target)
                WifiProbe.refresh(this)
            }
            WifiProbe.ConnectStep.NOT_IN_RANGE -> {
                // Saved, not seen: the app does not drop the current WiFi, because nothing to join means
                // the phone offline in the middle of a route. The door is the TBox on, then the same press.
                KoveLog.add(
                    "conectar",
                    "$target está guardada pero no está al alcance: la app no cambia de WiFi, enciende la " +
                        "TBox y pulsa Conectar; Ajustes WiFi es la última puerta",
                )
                WifiProbe.openWifiSettings(this)
                WifiProbe.refresh(this)
            }
            WifiProbe.ConnectStep.PICK_NETWORK -> {
                KoveLog.add(
                    "conectar",
                    "no hay WiFi guardado para $s: se manda la sugerencia y se abre Ajustes WiFi " +
                        "(elige la red y escribe la contraseña), y al estar dentro vuelve a pulsar",
                )
                if (s.isNotEmpty()) WifiProbe.suggestJoin(this, s, autoJoin = false)
                WifiProbe.openWifiSettings(this)
                WifiProbe.refresh(this)
            }
        }
    }

    private fun fetchLastLocation() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        LocationServices.getFusedLocationProviderClient(this)
            .lastLocation
            .addOnSuccessListener { loc ->
                if (loc != null) {
                    lastLocation = LatLng(loc.latitude, loc.longitude)
                    KoveLog.add("loc", "Last location ${loc.latitude} ${loc.longitude}")
                }
            }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == MirrorService.ACTION_SHARE) KoveLog.share(this)
    }

    private fun requestPermissions() {
        val wanted = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            wanted += Manifest.permission.POST_NOTIFICATIONS
            wanted += Manifest.permission.NEARBY_WIFI_DEVICES
        }
        grantMissing(wanted)
    }

    /** Settings screen rows call this with the permission list of each row. */
    private fun grantMissing(perms: List<String>) {
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        refreshPerms()
        if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
    }

    /** Snapshot of the runtime permissions the settings screen shows. */
    private fun refreshPerms() {
        KoveState.permsLoc.value = isGranted(Manifest.permission.ACCESS_FINE_LOCATION)
        KoveState.permsBle.value =
            isGranted(Manifest.permission.BLUETOOTH_CONNECT) && isGranted(Manifest.permission.BLUETOOTH_SCAN)
        KoveState.permsNotif.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            isGranted(Manifest.permission.POST_NOTIFICATIONS) &&
                isGranted(Manifest.permission.NEARBY_WIFI_DEVICES)
        } else {
            true
        }
    }

    private fun isGranted(perm: String) =
        ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED

    companion object {
        const val KEY_MAC = "ble_mac"
        const val KEY_SSID = "hotspot_ssid"
        const val KEY_NIGHT = "night_style"
        const val KEY_AUTO = "auto_mirror"
        const val KEY_MAP_TYPE = "map_type"
        const val KEY_TRAFFIC = "traffic_layer"
        const val KEY_VOICE = "voice_guidance"
        /** The POI categories ticked in the map's route card (`gas,radar,...`). */
        const val KEY_POI_CATS = "road_poi_cats"
        /** The radar watch switch of the layers panel (approach alerts on the 1 Hz feed). */
        const val KEY_RADAR_WATCH = "radar_watch"
        /** The camera mirror switch: one camera for the phone map and the TFT panel. */
        const val KEY_MIRROR = "mirror_camera"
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
        const val KEY_TFT_PREVIEW = "tft_preview"
        /** El servidor del router (Valhalla / OSRM). La default es la instancia pública de Valhalla. */
        const val KEY_OSM_HOST = "osm_host"
    }
}
