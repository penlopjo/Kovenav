package es.penlopjo.kovenav.mirror

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import com.google.android.gms.location.LocationListener
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import es.penlopjo.kovenav.MainActivity
import es.penlopjo.kovenav.BuildConfig
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapLayers
import es.penlopjo.kovenav.core.MirrorPathGate
import es.penlopjo.kovenav.core.OtherPlaybackTracker
import es.penlopjo.kovenav.core.TftBitFactor
import androidx.preference.PreferenceManager
import es.penlopjo.kovenav.kove.AudioPlaybackMonitor
import es.penlopjo.kovenav.kove.BleAutoConnect
import es.penlopjo.kovenav.kove.BleClient
import es.penlopjo.kovenav.kove.KoveTcpServer
import es.penlopjo.kovenav.kove.MediaClaimState
import es.penlopjo.kovenav.kove.NetworkBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Orchestrates the link with the Kove 800X: BLE handshake (control + buttons),
 * the three TCP servers the TFT dials in (control 17818, video 15456, heartbeat
 * 15457), the virtual display that mirrors the navigation to the TFT, and the
 * wakelock that lets the phone screen go off while mirroring continues.
 *
 * It runs as a foreground service (connectedDevice + location) so Android keeps
 * the BLE/WiFi links alive while the screen is off and the app is in background.
 */
class MirrorService : Service() {

    companion object {
        const val ACTION_START = "es.penlopjo.kovenav.action.START_MIRROR"
        const val ACTION_STOP = "es.penlopjo.kovenav.action.STOP_MIRROR"
        const val ACTION_APP_PANEL = "es.penlopjo.kovenav.action.APP_PANEL"
        /** Notification action: open the app and share the log. */
        const val ACTION_SHARE = "es.penlopjo.kovenav.action.SHARE_LOG"
        /** El rider mudó la densidad de AA con la sesión en marcha: suelta el enlace y diala ya. */
        const val ACTION_AA_REDIAL = "es.penlopjo.kovenav.action.AA_REDIAL"
        const val EXTRA_BLE_MAC = "ble_mac"
        const val EXTRA_SSID = "ssid"
        const val EXTRA_BENCH_PAINT = "bench_paint"
        /** The consent of the system screen capture: the activity launches
         *  `createScreenCaptureIntent`, and the result (code + data) travels to the service, which is
         *  the only one that can build the `MediaProjection` after it has gone foreground. */
        const val EXTRA_PROJECTION_CODE = "projection_code"
        const val EXTRA_PROJECTION_DATA = "projection_data"

        /** Kove 800X TFT panel: 600x1024 portrait. */
        const val TFT_WIDTH = 600
        const val TFT_HEIGHT = 1024
        const val TFT_DPI = 320
        const val TFT_FPS = 30

        /** Beats to wait for DHCP on the bike hotspot, and the beat to re-bind ports. */
        internal const val MAX_IP_WAITS = 15
        internal const val REBIND_DELAY_MS = 1200L

        /** The paint beat: 30 Hz, with a frame only when the picture changed. The measured cost of the
         *  first paint loop was a full panel layout + draw + a full bitmap upload on every tick, which
         *  put the loop at 8–17 fps, and the rider read the handlebar pan as steps. The panel layer is
         *  cached and a tick that changes nothing paints nothing, so the beat can be 33 ms: a press at
         *  the handlebar auto-repeat (~6/s) is answered inside 33 ms, and the wire carries only the
         *  frames the road actually moved. */
        internal const val PAINT_INTERVAL_MS = 33L

        internal const val CHANNEL_ID = "kovenav_mirror"
        internal const val NOTIFICATION_ID = 1001
    }

    internal val handler = Handler(Looper.getMainLooper())
    internal var tcp: KoveTcpServer? = null
    internal var encoder: PresentationEncoder? = null
    internal var ble: BleClient? = null
    internal var wakeLock: CpuWakeLock? = null
    internal var wifiLock: WifiManager.WifiLock? = null

    // Media-claim state and playback monitor (commit 3b). The controller (3c) is the only writer
    // of claimState; the tracker is the pure detector; the monitor is the Android callback that
    // feeds it. Their lifecycle follows this service (see MirrorPlaybackDoors).
    internal val claimState = MediaClaimState()
    internal val playbackTracker = OtherPlaybackTracker(now = { SystemClock.elapsedRealtime() })
    internal var playbackMonitor: AudioPlaybackMonitor? = null

    /** The picture the app paints ([TftFrameSource]) and the map image it asks for. In this mode
     *  there is **no** virtual display and no window: the app draws the frame, so the phone can be
     *  in the pocket with the screen off (the display path was measured black, see [TftFrameSource]). */
    internal var frameSource: TftFrameSource? = null
    internal var mapSource: TftMapSource? = null

    /** The view tree of the paint path ([TftPaintPanel]), kept to close it on the switch. */
    internal var paintPanel: TftPaintPanel? = null
    internal var windowPanel: TftWindow? = null
    internal var windowScope: CoroutineScope? = null
    internal var paintScope: CoroutineScope? = null
    internal var appPanelSelected = true
    internal var benchPaint = false
    /** `ACTION_SCREEN_ON` / `ACTION_SCREEN_OFF`: the two doors that change the path live. */
    internal var screenReceiver: BroadcastReceiver? = null
    /** The consent of the capture (code + data of the system dialog) and the projection built from it.
     *  Awake, the mirror needs it; asleep, the projection is released so the paint path owns the
     *  encoder and the phone battery. */
    internal var projCode = 0
    internal var projData: Intent? = null
    internal var projection: MediaProjection? = null
    /** The token of the capture is **one-shot**: `MediaProjection.createVirtualDisplay` can be called
     *  once per projection instance, and `releaseProjection()` kills the instance. After the first sleep
     *  the mirror cannot be rebuilt with the saved consent (the field crash of 2026-11-22: `SecurityException:
     *  Don't re-use the resultData` in `PresentationEncoder.startScreenMirror` at `ACTION_SCREEN_ON`). The
     *  flag says the consent is spent, so `startEspejo` takes the no-consent branch, paints with tiles, and
     *  the log names the door: the rider re-accepts the capture window in the app (`Iniciar mirroring`). */
    internal var projSpent = false

    /** The path the encoder is fed by right now: `"espejo"` (la pantalla del móvil, con
     *  `MediaProjection`) or `"pintado"` (la app pinta el frame, el móvil puede dormir). Written once per
     *  switch, so the field log and the status line say which picture the bike screen is getting. */
    internal var mode = MirrorPathGate.NONE

    /** **Android Auto** (opcion opt-in por rider): el enlace a la segunda pantalla de Open Headunit
     *  (puerto 5000), su frame decodeado y el cooldown tras un fallo. El pintado lo usa en el
     *  latido; la opcion esta apagada salvo que el rider la encienda en Ajustes. */
    internal var androidAutoLink: AutoVideoSource? = null
    internal var androidAutoCooldownUntil = 0L
    /** La opción que el latido atendió por última vez ("autónoma"/"Open Headunit"/null): al cambiar
     *  de origen la puerta limpia el cooldown, porque la falla de una opción no debe bloquear el dial
     *  de la que el rider acaba de encender (campo 2026-12-06). */
    internal var lastAutoOption: String? = null
    internal var androidAutoFramesSeen = 0L
    internal var androidAutoDisplayed = false

    /** The GPS feed of the paint mode. With the phone asleep the activity's road-snapped listener is
     *  paused, so the service feeds the panel's own follow camera ([CameraMirror.panelLocation]). */
    internal var gpsListener: LocationListener? = null

    /**
     * The scope the TFT panel collectors run in. It belongs to the **service**, not to
     * the shell activity: the field log showed the overlay text, the route line and the
     * camera dying the moment the rider touched the phone UI, because every collector
     * lived in the shell's `lifecycleScope` and the system destroyed that shell seconds
     * after it went to the background.
     */
    internal val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

    /** Guards a double start while the servers are waiting for the hotspot to give an IP. */
    internal var starting = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
        watchTftSdkScale()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                KoveLog.add("svc", "STOP requested")
                stopMirror()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_AA_REDIAL -> {
                // Las capabilities (densidad incluida) se anuncian al dialar, así que con la sesión
                // en marcha hay que soltar el enlace y dejar que la puerta diala ya con la nueva
                // densidad (campo 2026-12-08: el selector de dpi sólo se aplicaba al reconectar).
                val auto = androidAutoLink
                if (auto != null) {
                    KoveLog.add("android-auto", "densidad de AA cambiada en marcha: se reinicia la sesión autónoma")
                    auto.stop()
                    androidAutoLink = null
                    androidAutoFramesSeen = 0L
                    androidAutoDisplayed = false
                    androidAutoGate()
                }
                return START_STICKY
            }
            ACTION_APP_PANEL -> {
                if (KoveState.serviceRunning.value && encoder != null) {
                    appPanelSelected = true
                    KoveLog.add("TFT", "mapa KoveNav seleccionado para la pantalla de la moto")
                    // Con la opcion Android Auto on el panel es pintado en los dos estados de la
                    // pantalla (MirrorPathGate.panelPathForScreen).
                    val target = MirrorPathGate.panelPathForScreen(
                        phoneIsAwake(), KoveState.androidAuto.value || KoveState.androidAutoStandalone.value,
                    )
                    if (target == MirrorPathGate.VENTANA) startAppWindow() else startPintado()
                } else {
                    KoveLog.add("TFT", "el mapa KoveNav necesita iniciar antes la pantalla TFT")
                }
                return START_NOT_STICKY
            }
            else -> {
                // The consent travels with the start: on API 34 the projection can only be built after
                // the service is foreground with the mediaProjection type, and the dialog was answered
                // in the activity, which is the only surface that can launch it.
                val code = intent?.getIntExtra(EXTRA_PROJECTION_CODE, 0) ?: 0
                @Suppress("DEPRECATION")
                val d = intent?.getParcelableExtra<Intent>(EXTRA_PROJECTION_DATA)
                if (!KoveState.serviceRunning.value) {
                    benchPaint = BuildConfig.DEBUG && intent?.getBooleanExtra(EXTRA_BENCH_PAINT, false) == true
                    // New session: the video diagnosis (fallen vs never opened) starts from zero.
                    KoveState.videoEverConnected.value = false
                }
                if (!KoveState.serviceRunning.value && d == null) appPanelSelected = true
                if (d != null) {
                    appPanelSelected = false
                    projCode = code
                    projData = d
                    projSpent = false
                    KoveLog.add("espejo", "la captura del móvil está aceptada: encendido, la TFT espeja la pantalla")
                }
                // **El tipo del primer plano es el consentimiento, no la lista del manifest.** Con
                // `connectedDevice|location|mediaProjection` escrito en el servicio, `startForeground` sin
                // extras (el auto-mirroring del hotspot, la app con el bolsillo del rider) pide un
                // foreground de mediaProjection, y Android 14 contesta `SecurityException: Starting FGS
                // with type mediaProjection`: el crash de la calle. mediaProjection solo es legal cuando el
                // rider contestó la ventana de captura, así que el tipo sale de los extras:
                // connectedDevice + location son la vía pintada, la del bolsillo, y no necesitan proyección.
                val type = fgsType(projData != null)
                val started = runCatching { startForeground(NOTIFICATION_ID, buildNotification(), type) }
                if (started.isFailure) {
                    val e = started.exceptionOrNull()
                    KoveLog.add(
                        "svc",
                        "el servicio no pudo entrar en primer plano con tipo ${fgsTypeName(type)}: " +
                            "${e?.javaClass?.simpleName} · ${e?.message} · la TFT necesita que el rider pulse " +
                            "Iniciar mirroring con la pantalla del móvil encendida",
                    )
                    KoveState.serviceRunning.value = false
                    stopSelf()
                    return START_NOT_STICKY
                }
                KoveState.serviceRunning.value = true
                KoveLog.add("svc", "servicio en primer plano con tipo ${fgsTypeName(type)}")
                startMirror(
                    intent?.getStringExtra(EXTRA_BLE_MAC).orEmpty(),
                    intent?.getStringExtra(EXTRA_SSID).orEmpty(),
                )
                // The rider can accept the capture window **after** auto-mirroring already had the
                // service running (measured 2026-11-24: the hotspot landed, the service started without
                // consent, the dialog was answered seconds later). `startMirror` answers at its own door
                // because the sockets are open, so the mirror path has to be opened from this start.
                if (MirrorPathGate.openMirrorOnConsent(d != null, encoder != null)) {
                    KoveLog.add(
                        "espejo",
                        "la aceptación llegó con el mirroring ya en marcha: el pintado suelta el encoder " +
                            "y la display del espejo se crea ahora, con los puertos TFT abiertos",
                    )
                    handler.post { startEspejo() }
                }
                return START_STICKY
            }
        }
    }


    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        KoveLog.add("svc", "Service destroyed")
        stopMirror()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * El rider cierra la aplicación desde recientes: la guía para, el pintado se para y el
     * servicio sale de memoria (rider 2026-12-30: navegación sí con la pantalla apagada,
     * navegación no con la aplicación cerrada). La regla completa vive en `docs/tft-feed.md`.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val guiding = KoveState.navRunning.value
        KoveLog.add(
            "svc",
            if (guiding) "la aplicacion se cerro desde recientes: la navegacion termina y el pintado se para"
            else "la aplicacion se cerro desde recientes: el pintado se para",
        )
        if (guiding) KoveRuntime.nav?.stopNavigation()
        stopMirror()
        stopSelf()
    }

    // ---------------- Mirror lifecycle ----------------

    internal fun startMirror(bleMac: String, ssid: String) {
        if (tcp != null || starting) return
        starting = true
        KoveState.bleMac.value = bleMac

        // The TFT sockets stay on the bike hotspot; the **process is not bound** to it.
        // `bindProcessToNetwork` on the hotspot routed the whole app through a network
        // with no internet, and the field log shows the damage: `nav: Route status:
        // NETWORK_ERROR` (the Navigation SDK cannot compute a route), and Places /
        // Overpass / the traffic layer are blind for the whole mirroring session. The
        // server sockets are bound to the hotspot IP, which is what keeps the TFT reply on the
        // bike interface while Google keeps its normal route (mobile data / home WiFi); accepted
        // sockets are **not** re-bound (`Network#bindSocket` rejects a connected socket, see
        // [KoveTcpServer.acceptSocket], where the rule and the log line are documented).
        val network = NetworkBinding.findWifiNetwork(this)
        KoveRuntime.wifiNetwork = network
        val ip = NetworkBinding.wifiIpAddress(this, network)
        KoveState.wifiIp.value = ip
        KoveState.gateway.value = NetworkBinding.gatewayAddress(this, network)
        KoveState.ssid.value = NetworkBinding.wifiSsid(this)
        hotspotSsid = KoveState.ssid.value
        offHotspotLogged = false
        KoveLog.add(
            "svc",
            "Hotspot: ssid=${KoveState.ssid.value} network=$network ip=$ip " +
                "gw=${KoveState.gateway.value} (sólo los puertos TFT van a esta red; " +
                "el proceso mantiene internet)",
        )
        // The battery diagnosis in the rider's words (hard rule 5): the mirror service is foreground,
        // but with optimization on, MIUI/Doze can take it down with the screen off. One line per
        // session: the log then tells the story of "the TFT died mid-ride" without a PC.
        val batteryFree = getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(packageName) == true
        KoveLog.add(
            "svc",
            if (batteryFree) "batería sin restricciones: el espejo y el manillar siguen con la pantalla apagada" else
                "batería con optimización activa: el sistema puede parar el espejo con la pantalla " +
                    "apagada (Ajustes → Batería sin restricciones)",
        )

        wakeLock = CpuWakeLock(this).apply { acquire() }
        // The bike hotspot has no internet, so Android drops it when the screen sleeps
        // (field 2026-12-08: screen off -> the phone roams to the internet WiFi and the
        // TFT goes black). A high-performance WiFi lock keeps the radio on the hotspot
        // through the sleep -- the door this app has to stay inside CQKY.
        wifiLock = (getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "KoveNav::Mirror")
            .apply { acquire() }

        // El panel propio usa el SDK despierto y el pintado dormido; el espejo explícito es independiente.
        // El panel conserva los parámetros del pintado al cambiar de superficie.
        val phone = phoneMetrics()
        val awake = phoneIsAwake()
        val startPath = if (appPanelSelected) {
            if (benchPaint) MirrorPathGate.PINTADO else MirrorPathGate.panelPathForScreen(
                awake, KoveState.androidAuto.value || KoveState.androidAutoStandalone.value,
            )
        } else {
            if (awake) MirrorPathGate.ESPEJO else MirrorPathGate.PINTADO
        }
        val codecPath = if (appPanelSelected) MirrorPathGate.PINTADO else startPath
        mode = startPath
        KoveState.tftPath.value = startPath
        val enc = PresentationEncoder(
            context = this,
            width = TFT_WIDTH,
            height = TFT_HEIGHT,
            dpi = TFT_DPI,
            fps = TFT_FPS,
            bitFactor = TftBitFactor.ofPath(codecPath, KoveState.mapType.value),
            keyframes = TftBitFactor.keyframesOfPath(codecPath),
            phoneW = phone.first,
            phoneH = phone.second,
            sink = { bytes -> server()?.writeVideo(bytes) ?: false },
        )
        encoder = enc
        KoveRuntime.display = enc
        registerScreenReceiver()
        registerPlaybackMonitor()
        KoveLog.add(
            "svc",
            "camino $startPath: el móvil está ${if (phoneIsAwake()) "encendido" else "apagado"} · teléfono " +
                "${phone.first}x${phone.second} a ${phone.third} dpi · panel $TFT_WIDTH" + "x$TFT_HEIGHT · bits/píxel " +
                "${enc.currentBitFactor} · clave cada ${enc.currentKeyframes} s",
        )
        if (!appPanelSelected && projData != null) startEspejo()
        else if (startPath == MirrorPathGate.VENTANA && !benchPaint) startAppWindow()
        else startPintado()

        // The servers sit on the interface the TFT can reach. Right after joining the
        // hotspot DHCP hands no IP yet (the log showed `ip=0.0.0.0` and the ports
        // bound to 0.0.0.0), so the listeners are opened when a real IP arrives.
        if (ip.isEmpty() || ip == "0.0.0.0") {
            KoveLog.add("svc", "el hotspot aún no da IP: los puertos esperan a que llegue")
            handler.postDelayed(::openServersWhenIp, 2000L)
        } else {
            openServersNow(ip, network)
        }

        // The awake mirror is the screen of the phone, and Android only lets a service project after the
        // user answered the capture dialog in the activity. Without the consent, the awake path paints
        // with tiles, and the rider reads in the log why the TFT does not follow the phone.

        KoveState.mirroring.value = true
        scheduleFieldCheck()
        handler.postDelayed(ticker, 1000L)

        // BLE is the control link: handshake, mirroring flags, handlebar buttons.
        // El cliente vive con contexto de aplicación y se reutiliza entre espejos: así el keeper
        // puede dejarlo vivo tras parar el espejo sin colgar del contexto de un servicio muerto.
        val client = KoveRuntime.ble ?: BleClient(applicationContext).also { KoveRuntime.ble = it }
        client.onMirrorRequested = {
            KoveLog.add("svc", "Pair confirmed by TFT — mirroring flags sent")
            handler.post { KoveRuntime.requestSyncFrame() }
        }
        ble = client
        KoveRuntime.ble = client
        if (bleMac.isNotEmpty()) {
            client.connect(bleMac)
        } else {
            KoveLog.add("svc", "No BLE MAC provided — starting the TCP side only")
        }
        starting = false
    }


    /**
     * The paint loop: ~10 Hz on the **main** thread. The view tree is touched on one thread (the panel
     * renders its state changes there too), and the map request runs inside [TftMapSource]'s fetcher
     * thread, so this loop never touches the network. The frame the app composed goes to the encoder
     * surface, and the pump writes it to the TFT socket.
     *
     * **El latido se pinta en [MirrorPaintLoop.paintTick]** (regla dura 9). El bucle queda en el servicio
     * porque el `handler` es la puerta del beat: 33 ms, y un frame sólo cuando algo cambió.
     */
    internal val paintLoop = object : Runnable {
        override fun run() {
            paintTick()
            handler.postDelayed(this, MirrorService.PAINT_INTERVAL_MS)
        }
    }
    internal var lastDump = 0L

    /** El congelador del espejo: los cuadros que el productor tenía en el latido anterior, y los latidos que
     *  lleva sin moverse. La mesa del 2026-11-28 midió `cuadros 1527` quieto mientras la pantalla cambiaba, y
     *  sin línea no se podía saber en el campo. */
    internal var mirrorFramesSeen = -1
    internal var mirrorStallBeats = 0

    /**
     * Keeps the stream flowing: the encoder only emits output when the virtual
     * display renders new content, so a static map (nav not running, no animation)
     * leaves the TFT on "connecting" with nothing on screen. A keyframe is forced
     * every second, and every 5 s the counters go to the log for field diagnosis.
     */
    internal var ticks = 0
    internal val frameDiagnostics = TftFrameDiagnostics()
    private val ticker = object : Runnable {
        override fun run() {
            KoveRuntime.requestSyncFrame()
            ticks += 1
            if (ticks % 5 == 0) ensureServers()
            // La puerta de Android Auto late aqui, no en el latido del pintado: el campo del 2026-12-05
            // midio que una puerta que solo vive en `paintTick` huérfana el re-dial (el camino ventana
            // cierra el bucle de pintura y nadie vuelve a dialar). Ver `MirrorAndroidAuto.kt`.
            if (ticks % 5 == 0) androidAutoGate()
            if (ticks % 5 == 0) {
                // The lag the rider feels is measured here, in the two numbers the phone owns: the ms
                // from publishing a camera to the frame leaving on the wire, and the ms the TCP write
                // is blocked. `frames=` alone says the encoder runs, not when a frame got to the bike.
                KoveLog.add(
                    "svc",
                    "frames=${KoveState.frames.value} bytes=${KoveState.bytesSent.value / 1024}KB " +
                        "vídeo=${KoveState.videoConnected.value} " +
                        "${CameraMirror.ownerLine()} espejo=${KoveState.mirrorOn.value} " +
                        "${encoder?.glStatus().orEmpty()} ${frameSource?.statusLine().orEmpty()} " +
                        (encoder?.lagLine() ?: "sin encoder"),
                )
                logFrameDiagnostics()
                paintPanel?.let { KoveLog.add("mapa", "movimiento TFT: ${it.motionDiagnostics()}") }
            }
            handler.postDelayed(this, 1000L)
        }
    }

    /**
     * The TCP servers bound to the hotspot IP. The TFT dials the phone, so the
     * listeners must sit on the interface the TFT can reach (never 0.0.0.0, which
     * Android routes through mobile data).
     */
    internal var tcpHost = ""


    /**
     * Opening the ports the moment DHCP has not answered: the field log bound to
     * `0.0.0.0` (`ip=0.0.0.0`), the TFT dialled the wrong interface, and 6 s later the
     * re-open failed with `EADDRINUSE` on the three ports. This waits for a real IP.
     */
    internal var ipWaits = 0

    /** The SSID the mirroring started on (the bike hotspot `CQKY_…`). Android roams the
     *  phone back to the home router a minute after joining the hotspot, and the ports
     *  must not be re-opened there (the TFT cannot reach the home LAN). */
    internal var hotspotSsid = ""

    /** Logs the «the phone left the hotspot» line once, not every 5 s tick. */
    internal var offHotspotLogged = false

    /** The thread that binds the ports off the main thread (`openServerAsync`). */
    internal var openThread: Thread? = null
    internal var pendingServer: KoveTcpServer? = null


    internal fun stopMirror() {
        handler.removeCallbacks(ticker)
        frameDiagnostics.reset()
        KoveState.mirroring.value = false
        KoveState.serviceRunning.value = false
        KoveState.bleConnected.value = false
        KoveState.videoConnected.value = false
        KoveState.controlConnected.value = false
        KoveRuntime.tbtSender = null
        starting = false
        ipWaits = 0
        hotspotSsid = ""
        offHotspotLogged = false
        handler.removeCallbacks(::openServersWhenIp)
        openThread?.interrupt()
        openThread = null
        pendingServer?.stop()
        pendingServer = null
        // The panel is closed here, the service that owns it. There is no shell
        // activity: the field log showed it as a blank page on the phone screen when
        // the phone joined the hotspot, and it took the TFT window down with it when
        // the system trimmed it (the «Desconectar» used to finish it through an intent,
        // a background activity launch that showed the shell on the phone).
        stopAppWindow()
        KoveRuntime.panel?.close()
        KoveRuntime.panel = null
        KoveRuntime.frameRoute = null
        releaseProjection()
        projData = null
        projSpent = false
        unregisterScreenReceiver()
        unregisterPlaybackMonitor()
        stopGpsFeed()
        handler.removeCallbacks(paintLoop)
        frameSource?.disposeOsm()
        frameSource = null
        paintPanel = null
        paintScope?.cancel()
        paintScope = null
        // The workers leave their loops and each closes its own connection, so a stopped mirror
        // leaves no tile socket open in the phone.
        mapSource?.stopFetching()
        mapSource = null
        androidAutoLink?.stop()
        androidAutoLink = null
        androidAutoCooldownUntil = 0L
        androidAutoFramesSeen = 0L
        val keepBle = PreferenceManager.getDefaultSharedPreferences(this)
            .getBoolean(BleAutoConnect.KEY_BLE_KEEPER, true)
        if (keepBle && KoveState.bleConnected.value) {
            // Keeper: el enlace se queda vivo (con su scheduler de reconexión) para que el
            // manillar siga respondiendo con el espejo parado; sólo se suelta el espejo. El
            // callback de espejo apunta al handler de este servicio, así que se suelta con él.
            ble?.onMirrorRequested = null
            KoveLog.add("svc", "keeper BLE: el manillar sigue vivo tras parar el espejo")
        } else {
            ble?.disconnect()
            KoveRuntime.ble = null
        }
        ble = null
        encoder?.stop()
        encoder = null
        KoveRuntime.display = null
        KoveRuntime.tftDisplay = null
        tcp?.stop()
        tcp = null
        KoveRuntime.tcp = null
        wakeLock?.release()
        wakeLock = null
        wifiLock?.release()
        wifiLock = null
        KoveLog.add("svc", "Mirror stopped")
    }

}
