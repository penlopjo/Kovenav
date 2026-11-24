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
import es.penlopjo.kovenav.core.TftBitFactor
import es.penlopjo.kovenav.core.TftPreview
import es.penlopjo.kovenav.kove.BleClient
import es.penlopjo.kovenav.kove.KoveTcpServer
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
        /** Notification action: open the app and share the log. */
        const val ACTION_SHARE = "es.penlopjo.kovenav.action.SHARE_LOG"
        const val EXTRA_BLE_MAC = "ble_mac"
        const val EXTRA_SSID = "ssid"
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
        private const val MAX_IP_WAITS = 15
        private const val REBIND_DELAY_MS = 1200L

        /** The paint beat: 30 Hz, with a frame only when the picture changed. The measured cost of the
         *  first paint loop was a full panel layout + draw + a full bitmap upload on every tick, which
         *  put the loop at 8–17 fps, and the rider read the handlebar pan as steps. The panel layer is
         *  cached and a tick that changes nothing paints nothing, so the beat can be 33 ms: a press at
         *  the handlebar auto-repeat (~6/s) is answered inside 33 ms, and the wire carries only the
         *  frames the road actually moved. */
        private const val PAINT_INTERVAL_MS = 33L

        private const val CHANNEL_ID = "kovenav_mirror"
        private const val NOTIFICATION_ID = 1001
    }

    private val handler = Handler(Looper.getMainLooper())
    private var tcp: KoveTcpServer? = null
    private var encoder: PresentationEncoder? = null
    private var ble: BleClient? = null
    private var wakeLock: CpuWakeLock? = null

    /** The picture the app paints ([TftFrameSource]) and the map image it asks for. In this mode
     *  there is **no** virtual display and no window: the app draws the frame, so the phone can be
     *  in the pocket with the screen off (the display path was measured black, see [TftFrameSource]). */
    private var frameSource: TftFrameSource? = null
    private var mapSource: TftMapSource? = null

    /** The view tree of the paint path ([TftPaintPanel]), kept to close it on the switch. */
    private var paintPanel: TftPaintPanel? = null
    /** `ACTION_SCREEN_ON` / `ACTION_SCREEN_OFF`: the two doors that change the path live. */
    private var screenReceiver: BroadcastReceiver? = null
    /** The consent of the capture (code + data of the system dialog) and the projection built from it.
     *  Awake, the mirror needs it; asleep, the projection is released so the paint path owns the
     *  encoder and the phone battery. */
    private var projCode = 0
    private var projData: Intent? = null
    private var projection: MediaProjection? = null
    /** The token of the capture is **one-shot**: `MediaProjection.createVirtualDisplay` can be called
     *  once per projection instance, and `releaseProjection()` kills the instance. After the first sleep
     *  the mirror cannot be rebuilt with the saved consent (the field crash of 2026-11-22: `SecurityException:
     *  Don't re-use the resultData` in `PresentationEncoder.startScreenMirror` at `ACTION_SCREEN_ON`). The
     *  flag says the consent is spent, so `startEspejo` takes the no-consent branch, paints with tiles, and
     *  the log names the door: the rider re-accepts the capture window in the app (`Iniciar mirroring`). */
    private var projSpent = false

    /** The path the encoder is fed by right now: `"espejo"` (la pantalla del móvil, con
     *  `MediaProjection`) or `"pintado"` (la app pinta el frame, el móvil puede dormir). Written once per
     *  switch, so the field log and the status line say which picture the bike screen is getting. */
    private var mode = MirrorPathGate.NONE

    /** The GPS feed of the paint mode. With the phone asleep the activity's road-snapped listener is
     *  paused, so the service feeds the panel's own follow camera ([CameraMirror.panelLocation]). */
    private var gpsListener: LocationListener? = null

    /**
     * The scope the TFT panel collectors run in. It belongs to the **service**, not to
     * the shell activity: the field log showed the overlay text, the route line and the
     * camera dying the moment the rider touched the phone UI, because every collector
     * lived in the shell's `lifecycleScope` and the system destroyed that shell seconds
     * after it went to the background.
     */
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())

    /** Guards a double start while the servers are waiting for the hotspot to give an IP. */
    private var starting = false

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                KoveLog.add("svc", "STOP requested")
                stopMirror()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                // The consent travels with the start: on API 34 the projection can only be built after
                // the service is foreground with the mediaProjection type, and the dialog was answered
                // in the activity, which is the only surface that can launch it.
                val code = intent?.getIntExtra(EXTRA_PROJECTION_CODE, 0) ?: 0
                @Suppress("DEPRECATION")
                val d = intent?.getParcelableExtra<Intent>(EXTRA_PROJECTION_DATA)
                if (d != null) {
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
                if (MirrorPathGate.openMirrorOnConsent(d != null, tcp != null)) {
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

    /** The FGS types the service asks the system for: **the paint path is connectedDevice + location**
     *  (the pocket path, no projection), and `mediaProjection` enters only with the rider's capture
     *  consent. The manifest keeps the three types declared; the runtime type is the subset the start
     *  really has, so a start without consent never asks for a projection it cannot back. */
    private fun fgsType(withConsent: Boolean): Int {
        var t = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        if (withConsent) t = t or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        return t
    }

    private fun fgsTypeName(type: Int): String {
        val names = mutableListOf<String>()
        if (type and ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE != 0) names += "connectedDevice"
        if (type and ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION != 0) names += "location"
        if (type and ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION != 0) names += "mediaProjection"
        return if (names.isEmpty()) "none" else names.joinToString("+")
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        KoveLog.add("svc", "Service destroyed")
        stopMirror()
        scope.cancel()
        super.onDestroy()
    }

    // ---------------- Mirror lifecycle ----------------

    private fun startMirror(bleMac: String, ssid: String) {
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

        wakeLock = CpuWakeLock(this).apply { acquire() }

        // The encoder, fed by the app's **own** picture. No virtual display: the measured
        // `screencap` of `KoveNavTft` was 100 % black pixels 12 s after `POWER` while the log kept
        // Two paths, chosen by the state of the phone screen, and switched live by SCREEN_ON/OFF.
        // **Encendido (modo espejo)**: the virtual display + the SDK map window ([TftWindow]). The
        // compositor paints the window while the phone screen is on, so the encoder streams the map the
        // rider sees on the phone, and the app asks no tiles (the tile path is what the rider complained
        // about awake: `las teselas tardan`).
        // **Apagado (modo pintado)**: no display, no window. The app draws the frame with its own hands
        // ([TftFrameSource] + [GlFrameWriter]), because the measured `screencap` of `KoveNavTft` is 100 %
        // black pixels from the moment the phone screen goes off, and `lockCanvas` on the encoder input
        // surface answers `null`.
        val enc = PresentationEncoder(
            context = this,
            width = TFT_WIDTH,
            height = TFT_HEIGHT,
            dpi = TFT_DPI,
            fps = TFT_FPS,
            // Satellite/hybrid is a photograph in the encoder: the roads bitrate makes it blocky, so the
            // factor comes from the layer the rider picked (`MapLayers.isSatellite`).
            bitFactor = if (MapLayers.isSatellite(KoveState.mapType.value)) 3 else 2,
            sink = { bytes -> server()?.writeVideo(bytes) ?: false },
        )
        encoder = enc
        KoveRuntime.display = enc
        registerScreenReceiver()
        if (phoneIsAwake()) startEspejo() else startPintado()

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
        if (projData == null) {
            KoveLog.add(
                "svc",
                "falta la aceptación de capturar pantalla: encendido la app pinta con teselas y la TFT no " +
                    "espeja el móvil (el botón Iniciar mirroring abre la ventana del sistema la primera vez)",
            )
        }

        KoveState.mirroring.value = true
        scheduleFieldCheck()
        handler.postDelayed(ticker, 1000L)

        // BLE is the control link: handshake, mirroring flags, handlebar buttons.
        val client = BleClient(this)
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

    /** The state of the phone screen, read by the service (the same `isInteractive` the wake
     *  receiver stamps in [KoveState.phoneAwake]). */
    private fun phoneIsAwake(): Boolean =
        (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    /** **El espejo (el móvil encendido)**: `MediaProjection` + una display virtual con
     *  `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`, que es **la pantalla del teléfono** volcada en la superficie
     *  del encoder. No hay ventana de la app: al mover el mapa del teléfono, la TFT se mueve, y la app
     *  **no** pide teselas. Requiere la aceptación del usuario (la ventana del sistema al Iniciar
     *  mirroring); sin esa aceptación el log lo dice y la app sigue pintando con teselas.
     *
     *  Al pasar se cierra la vía pintada (panel, cola de teselas, GPS del panel, loop de pintura) y se
     *  suelta el encoder, que se configura de nuevo para la display del espejo. */
    private fun startEspejo() {
        if (mode == MirrorPathGate.ESPEJO) return
        // **The guard goes before the teardown.** Without the consent the mirror cannot exist, and
        // `stopPintadoPath()` + `startPintado()` means `encoder.stop()` + `startAppPaint()` on every
        // `ACTION_SCREEN_ON`: the reconfigure closes the video socket of the TFT, the decoder loses the
        // stream, and the bike screen flashes the panel and goes black. The field measured the wake/sleep
        // churn of the pocket (the screen wakes on notifications), and `Mirror: encoder stopped` + `modo
        // pintado` appeared in the log with the phone in the pocket. With no consent, the paint path
        // stays alive; the log line is the door, written once.
        // **Sin consentimiento el pintado tiene que arrancar de verdad.** The field measured twice
        // (2026-11-24) that this branch wrote `mode = "pintado"` as its log marker and returned: the
        // paint path opens with `if (mode == "pintado") return`, so the marker closed the very door the
        // log promised, and the beat stayed at `frames=0 … sin escritor GL · estado:sin ventana
        // display=-1` while the head unit sat on `Starting full screen nav...`. The marker is the mode
        // string, the path is the frame source: the mode cannot block a start, only a living path can.
        if (projData == null) {
            if (mode != MirrorPathGate.PINTADO) {
                mode = MirrorPathGate.PINTADO
                KoveLog.add(
                    "espejo",
                    "el espejo necesita la aceptación del móvil (la ventana de capturar pantalla al Iniciar " +
                        "mirroring): sin ella la app pinta con teselas y la pantalla del móvil no se espeja",
                )
            }
            startPintado()
            return
        }
        // The token of the capture is spent (the projection was released with the last sleep), so the
        // mirror cannot come back: the paint path stays, and the log says the door the rider has to open.
        if (projSpent) {
            if (mode != MirrorPathGate.PINTADO) {
                mode = MirrorPathGate.PINTADO
                KoveLog.add(
                    "espejo",
                    "el token de la captura está gastado (el espejo crea una sola display por token): al " +
                        "despertar el móvil sigue el pintado con teselas, y la pantalla del móvil se espeja " +
                        "volviendo a Iniciar mirroring con la ventana de capturar pantalla",
                )
            }
            startPintado()
            return
        }
        stopPintadoPath()
        val enc = encoder ?: return
        val p = ensureProjection()
        if (p == null) {
            mode = MirrorPathGate.PINTADO
            KoveLog.add(
                "espejo",
                "el espejo no se pudo construir con la aceptación guardada: la app sigue pintando con teselas",
            )
            startPintado()
            return
        }
        // **The display is guarded in the service.** `createVirtualDisplay` throws `SecurityException` on
        // a projection that already made a display, and that crash killed the service on the field (the
        // uncaught throw in main). The throw is caught, the consent is marked spent, and the paint path
        // takes the encoder back with a log line the rider reads.
        val line = runCatching { enc.startScreenMirror(p) }.getOrElse {
            projSpent = true
            KoveLog.add(
                "espejo",
                "la display del espejo no se pudo crear (${it::class.java.simpleName}: el token de la captura " +
                    "sólo sirve una vez): el pintado sigue con teselas, y la pantalla del móvil se espeja " +
                    "volviendo a Iniciar mirroring",
            )
            null
        }
        if (line == null) {
            mode = MirrorPathGate.PINTADO
            startPintado()
            return
        }
        mode = MirrorPathGate.ESPEJO
        KoveRuntime.tftDisplay = enc.display
        KoveState.tftDisplayId.value = enc.displayId
        KoveState.tftWindow.value = "espejo de la pantalla del móvil"
        enc.requestSyncFrame()
        KoveLog.add("svc", "modo espejo: $line · la app no pide teselas · ${enc.displayStateLine()}")
    }

    /** The projection, built once from the accepted consent. The service is already foreground with the
     *  `mediaProjection` type (Android 14 asks that order), so the call is legal here. The callback is
     *  the field signal of the mirror dying: the system stops the projection when the user cancels the
     *  capture, and the paint path takes the encoder back. */
    private fun ensureProjection(): MediaProjection? {
        projection?.let { return it }
        val d = projData ?: return null
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val p = runCatching { mgr.getMediaProjection(projCode, d) }.getOrNull() ?: return null
        projection = p
        val cb = object : MediaProjection.Callback() {
            override fun onStop() {
                runCatching { p.unregisterCallback(this) }
                if (projection === p) projection = null
                KoveLog.add("espejo", "la captura la paró el sistema: el espejo se apaga y entra el pintado")
                handler.post { if (mode == MirrorPathGate.ESPEJO) startPintado() }
            }
        }
        p.registerCallback(cb, handler)
        return p
    }

    private fun releaseProjection() {
        // **Only a projection that existed spends the token.** `stopEspejoPath()` runs on the switch to
        // the paint path, and the paint path is the path the service takes when the rider never answered
        // the capture dialog: marking the token spent here closed `Iniciar mirroring` for the whole
        // session, so the mirror could never be built after a late acceptance.
        if (!MirrorPathGate.tokenSpentOnRelease(projection != null)) return
        projection?.let { runCatching { it.stop() } }
        projection = null
        // The token goes with the projection: after the release the system refuses a second display built
        // from the same consent, so the mirror path is spent until the rider re-accepts the window.
        projSpent = true
    }

    /** **El pintado (el móvil apagado)**: sin display, sin ventana. La app compone el frame (teselas +
     *  panel + anillo) y lo entrega al GL; es el único camino que sigue pintando con el teléfono en el
     *  bolsillo. La cola de teselas y la prefetch (`A`/`P2`) viven aquí: con la pantalla apagada, el
     *  centro de una pantalla nueva se contesta en paralelo por los datos del teléfono. */
    private fun startPintado() {
        // The guard is the **path**, not the mode string: `mode` can be `pintado` as the no-consent log
        // marker with no frame source, and the path has to be built (the field bug of 2026-11-24).
        if (!MirrorPathGate.paintStartAllowed(mode, frameSource != null)) return
        mode = MirrorPathGate.PINTADO
        stopEspejoPath()
        val enc = encoder ?: return
        enc.startAppPaint()
        KoveRuntime.tftDisplay = null
        KoveState.tftDisplayId.value = -1
        val p = TftPaintPanel(this, scope)
        KoveRuntime.panel = p
        CameraMirror.attachPanel(p)
        paintPanel = p
        val ms = TftMapSource(this, TFT_WIDTH, TFT_HEIGHT)
        mapSource = ms
        frameSource = TftFrameSource(p.panel, ms, TFT_WIDTH, TFT_HEIGHT)
        // A handlebar press must not wait for the next tick: the step kicks the paint loop, so the
        // camera that the press produced is painted on the spot.
        p.onCamera = {
            frameSource?.markStep()
            handler.removeCallbacks(paintLoop)
            handler.post(paintLoop)
        }
        // The framing the paint path needs: seed it from the rider, so the tile engine has a camera to
        // ask from the first frame (the field read `pantalla 0 · z 0 · conexiones 0` with no camera).
        p.seedCamera()
        handler.postDelayed(paintLoop, PAINT_INTERVAL_MS)
        startGpsFeed()
        KoveLog.add(
            "svc",
            "modo pintado: la app pinta el frame · ${enc.glStatus()} · panel ${p.describe()} · " +
                "pintando a ${1000 / PAINT_INTERVAL_MS} fps",
        )
    }

    /** Close the mirror path: the projection first (the system capture belongs to the service), then
     *  the display and the codec, so the next path configures its own encoder. */
    private fun stopEspejoPath() {
        releaseProjection()
        encoder?.stop()
        KoveRuntime.tftDisplay = null
        KoveState.tftDisplayId.value = -1
        KoveState.tftWindow.value = "sin ventana"
    }

    /** Close the paint path: the loop, the tile workers (each closes its own socket), the GPS feed of
     *  the panel, the view tree, and the encoder with its GL writer. */
    private fun stopPintadoPath() {
        handler.removeCallbacks(paintLoop)
        stopGpsFeed()
        mapSource?.stopFetching()
        mapSource = null
        frameSource = null
        paintPanel?.close()
        paintPanel = null
        encoder?.stop()
    }

    /** The two doors of the switch: `ACTION_SCREEN_ON` gives the mirror, `ACTION_SCREEN_OFF` gives the
     *  paint. The broadcasts are protected system broadcasts, so API 33 does not demand an export flag;
     *  the flag is written on 33+ to be explicit. The service owns the receiver: the field case is the
     *  phone in the pocket, where no activity is alive to hear the screen. */
    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val on = intent?.action == Intent.ACTION_SCREEN_ON
                KoveState.phoneAwake.value = on
                handler.post {
                    if (on) startEspejo() else startPintado()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(r, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(r, filter)
        }
        screenReceiver = r
        KoveLog.add(
            "espejo",
            "el servicio escucha la pantalla del móvil: encendida → espejo (la pantalla del teléfono se " +
                "volca a la TFT, la app no pide teselas), apagada → pintado (la app pinta el frame con " +
                "las teselas en paralelo)",
        )
    }

    private fun unregisterScreenReceiver() {
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
    }

    /**
     * Field diagnosis without a PC: what has to happen for the TFT to show the map.
     * The TFT opens the control port (17818), the phone sends the mirroring flags,
     * and the TFT then opens the video port (15456). If a step is missing, the log
     * says which one, in words the rider can read on the phone.
     */
    private fun scheduleFieldCheck() {
        handler.postDelayed({
            KoveLog.add(
                "svc",
                "estado:${KoveState.tftWindow.value} display=${KoveState.tftDisplayId.value} " +
                    "control=${KoveState.controlConnected.value} " +
                    "vídeo=${KoveState.videoConnected.value} frames=${KoveState.frames.value}",
            )
            if (!KoveState.controlConnected.value) {
                KoveLog.add(
                    "svc",
                    "la TFT no abrió el puerto de control (17818): el teléfono debe estar " +
                        "conectado al hotspot CQKY_… con la moto encendida",
                )
            } else if (!KoveState.videoConnected.value) {
                KoveLog.add(
                    "svc",
                    "la TFT abrió control pero no el puerto de vídeo (15456): la pantalla " +
                        "de la moto quedará negra",
                )
            }
            // In the paint mode there is no window and no display by design; in the mirror mode the
            // picture is the window on the display, so the line the rider reads is the path the encoder
            // is being fed by right now.
            KoveLog.add(
                "svc",
                if (mode == MirrorPathGate.ESPEJO)
                    "espejo: display ${encoder?.displayId} · ${encoder?.displayStateLine()} · la pantalla " +
                        "del móvil manda el cuadro · frames=${KoveState.frames.value}"
                else
                    "pintado: ${frameSource?.statusLine().orEmpty()} · ${encoder?.glStatus().orEmpty()}",
            )
        }, 12_000L)
    }

    /**
     * The paint loop: ~10 Hz on the **main** thread. The view tree is touched on one thread (the panel
     * renders its state changes there too), and the map request runs inside [TftMapSource]'s fetcher
     * thread, so this loop never touches the network. The frame the app composed goes to the encoder
     * surface, and the pump writes it to the TFT socket.
     */
    private val paintLoop = object : Runnable {
        override fun run() {
            val enc = encoder
            val src = frameSource
            if (enc == null || src == null) return
            // La capa que el rider cambió (chip `Foto` / `Híbrida` / `Carretera` en el panel de la moto, o
            // la carta del teléfono) manda los bits por píxel: la foto paga 3, la carretera paga 2, y el
            // factor se lee al configurar el codec. Aquí se decide el reinicio en el **mismo hilo del
            // pintado**, antes de pintar, así ningún frame se pinta mientras el codec se reconfigura.
            val wantBits = TftBitFactor.of(KoveState.mapType.value)
            if (TftBitFactor.needsRestart(enc.currentBitFactor, wantBits)) {
                enc.restartForBitFactor(wantBits)
            }
            // A frame is made only when something changed (the camera moved, the panel invalidated, tiles
            // arrived). Nothing changed costs no bitmap, no upload, no encoder frame: the head unit keeps
            // the last picture, and the phone keeps the cycles it was spending on an unchanged screen.
            if (src.needsPaint()) {
                // **Una** composición por latido: la copia del preview es el frame que entra al encoder,
                // no una segunda pintura. La preview nunca paga dos dibujados de panel y teselas.
                val bmp = runCatching { src.compose() }.getOrNull()
                if (bmp != null) {
                    runCatching { enc.paintFrame(bmp) }
                        .onFailure { e ->
                            KoveLog.add(
                                "TFT",
                                "el frame pintado no llegó al encoder: ${e.javaClass.simpleName}: ${e.message}",
                            )
                        }
                    // El preview del teléfono: con la preview cerrada el bolsillo no paga copia, y con la
                    // preview abierta la copia es a media resolución y cada 10 frames (`TftPreview.publish`
                    // es la regla, y la regla es el coste). Se publica **después** de pintar.
                    if (TftPreview.publish(KoveState.tftPreviewOn.value, KoveState.frames.value)) {
                        runCatching {
                            KoveState.tftPreview.value = TftPreview.copyForUi(bmp)
                            KoveState.tftStatusLine.value = src.statusLine()
                        }
                    }
                }
            }
            if (BuildConfig.DEBUG && SystemClock.elapsedRealtime() - lastDump > 30_000L) {
                // The bench check: the composed frame is dumped to PNG so `tools/png-probe.py` can
                // measure the bands of the painted picture, not just the state flags of the ticker.
                // The path is the app's **external** files dir: the internal `filesDir` is not pullable
                // with adb, and the field bench is a pull.
                lastDump = SystemClock.elapsedRealtime()
                val out = getExternalFilesDir(null)?.resolve("tft_service.png")
                if (out != null) KoveLog.add("pintado", src.dumpPng(out.absolutePath))
            }
            handler.postDelayed(this, PAINT_INTERVAL_MS)
        }
    }

    private var lastDump = 0L

    /** The panel's GPS feed with the phone in the pocket: the activity's road-snapped listener is
     *  paused with the activity, so the follow camera of the paint mode needs the service's own. */
    private fun startGpsFeed() {
        val l = LocationListener { loc -> CameraMirror.panelLocation(loc) }
        gpsListener = l
        runCatching {
            val req = LocationRequest.create().apply {
                setPriority(Priority.PRIORITY_HIGH_ACCURACY)
                // 1 Hz was the measure the rider reads as steps: at 60 km/h one second is 16 m of road,
                // so the follow map jumped once per second. 300 ms keeps the rider on the line, and the
                // paint loop only answers when the camera really moved.
                setInterval(300L)
                setFastestInterval(150L)
            }
            LocationServices.getFusedLocationProviderClient(this).requestLocationUpdates(req, l, handler.looper)
            KoveLog.add("svc", "la TFT pide posición cada 300 ms (el seguidor de la pintura necesita el rider)")
        }.onFailure { e ->
            KoveLog.add(
                "svc",
                "la TFT no pudo pedir posición en segundo plano: ${e.javaClass.simpleName}: ${e.message} " +
                    "(revisa el permiso de ubicación con la app en segundo plano)",
            )
        }
    }

    private fun stopGpsFeed() {
        gpsListener?.let { l ->
            runCatching { LocationServices.getFusedLocationProviderClient(this).removeLocationUpdates(l) }
        }
        gpsListener = null
    }

    /**
     * Keeps the stream flowing: the encoder only emits output when the virtual
     * display renders new content, so a static map (nav not running, no animation)
     * leaves the TFT on "connecting" with nothing on screen. A keyframe is forced
     * every second, and every 5 s the counters go to the log for field diagnosis.
     */
    private var ticks = 0
    private val ticker = object : Runnable {
        override fun run() {
            KoveRuntime.requestSyncFrame()
            ticks += 1
            if (ticks % 5 == 0) ensureServers()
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
            }
            handler.postDelayed(this, 1000L)
        }
    }

    /**
     * The TCP servers bound to the hotspot IP. The TFT dials the phone, so the
     * listeners must sit on the interface the TFT can reach (never 0.0.0.0, which
     * Android routes through mobile data).
     */
    private var tcpHost = ""

    /** The current server, for the encoder sink (the ports are re-opened when the IP of
     *  the hotspot changes, so the sink must not close over a dead server). */
    private fun server(): KoveTcpServer? = tcp

    /**
     * Opening the ports the moment DHCP has not answered: the field log bound to
     * `0.0.0.0` (`ip=0.0.0.0`), the TFT dialled the wrong interface, and 6 s later the
     * re-open failed with `EADDRINUSE` on the three ports. This waits for a real IP.
     */
    private var ipWaits = 0

    /** The SSID the mirroring started on (the bike hotspot `CQKY_…`). Android roams the
     *  phone back to the home router a minute after joining the hotspot, and the ports
     *  must not be re-opened there (the TFT cannot reach the home LAN). */
    private var hotspotSsid = ""

    /** Logs the «the phone left the hotspot» line once, not every 5 s tick. */
    private var offHotspotLogged = false

    /** The thread that binds the ports off the main thread (`openServerAsync`). */
    private var openThread: Thread? = null

    private fun openServersWhenIp() {
        if (!KoveState.serviceRunning.value) return
        val network = NetworkBinding.findWifiNetwork(this) ?: return
        val ip = NetworkBinding.wifiIpAddress(this, network)
        if (ip.isEmpty() || ip == "0.0.0.0") {
            ipWaits += 1
            if (ipWaits > MAX_IP_WAITS) {
                KoveLog.add(
                    "svc",
                    "el hotspot no da IP tras ${MAX_IP_WAITS * 2} s: unióte al CQKY_… en " +
                        "Ajustes WiFi y pulsa Conectar otra vez",
                )
                return
            }
            KoveLog.add("svc", "sigue sin IP del hotspot, reintento $ipWaits")
            handler.postDelayed(::openServersWhenIp, 2000L)
            return
        }
        ipWaits = 0
        KoveState.wifiIp.value = ip
        KoveRuntime.wifiNetwork = network
        // The other door (`ensureServers`) may have opened the ports on this IP already: opening
        // them twice is the EADDRINUSE that left the sink on a server with no listeners.
        if (tcpHost == ip && (tcp?.listeningPorts() ?: 0) > 0) return
        KoveLog.add("svc", "IP del hotspot: $ip, se abren los puertos")
        openServersNow(ip, network)
    }

    private fun openServersNow(hostIp: String, network: android.net.Network?) {
        // The two doors of the ports (the startup IP poll `openServersWhenIp` and the hotspot IP
        // rebind in `ensureServers`) can arrive one second apart. The field log of 2026-11-22
        // (19:42:56 → 19:43:08) shows exactly that: `la IP … cambió a 192.168.10.2: los puertos
        // se reabren` posted the rebind 1,2 s after the startup poll, the poll opened the three
        // ports, the rebind failed with `EADDRINUSE` ×3, and `tcp` was assigned to the server
        // that bound nothing. Every encoder write went to that dead server (`sink` = `server()`),
        // `bytes` stayed 0 KB for 27 min, and the TFT kept the frame it already had.
        // So: stop whoever holds the ports **before** binding, bind synchronously off the main
        // thread, and keep the new server only when it opened at least one port. A server with
        // no listeners never becomes `tcp`.
        tcp?.stop()
        tcp = null
        KoveRuntime.tcp = null
        tcpHost = hostIp
        openServerAsync(hostIp, network)
    }

    /** `bindWithRetry` sleeps 1,5 s per failed attempt (the field rebind burned 7), so the bind
     *  runs off the main thread and the result lands back on the handler. */
    private fun openServerAsync(hostIp: String, network: android.net.Network?) {
        openThread?.interrupt()
        openThread = Thread {
            val server = openServers(hostIp, network)
            val bound = runCatching { server.openPorts() }.getOrDefault(0)
            handler.post { bindServerResult(hostIp, server, bound) }
        }.apply { isDaemon = true; start() }
    }

    private fun bindServerResult(hostIp: String, server: KoveTcpServer, bound: Int) {
        if (!KoveState.serviceRunning.value) {
            server.stop()
            return
        }
        if (bound == 0) {
            server.stop()
            tcp = null
            KoveRuntime.tcp = null
            tcpHost = ""
            KoveLog.add(
                "svc",
                "ningún puerto TFT escucha en $hostIp: la TFT no tiene a quién llamar, los puertos " +
                    "se reabren en ${REBIND_DELAY_MS / 1000} s",
            )
            handler.postDelayed(::openServersWhenIp, REBIND_DELAY_MS)
            return
        }
        tcp = server
        KoveRuntime.tcp = server
        KoveLog.add("svc", "$bound puertos TFT listening en $hostIp")
        server.startAccept()
    }

    private fun openServers(hostIp: String, network: android.net.Network?): KoveTcpServer {
        return KoveTcpServer(
            hostIp = hostIp,
            wifiNetwork = network,
            width = TFT_WIDTH,
            height = TFT_HEIGHT,
            videoEnabled = true,
            onVideoConnected = { _ ->
                KoveLog.add("svc", "TFT opened the video port")
                handler.post { KoveRuntime.requestSyncFrame() }
            },
            onVideoDisconnected = { KoveLog.add("svc", "TFT video closed") },
            onControlJson = { text -> KoveLog.add("TFT>", text) },
        )
    }

    /**
     * Reopening ports after a hotspot rejoin: when the phone re-joins `CQKY_…`, DHCP
     * can hand a different IP, and the old listeners (bound to the old IP) are dead.
     * Without this, the TFT never connects again and the mirroring looks frozen.
     *
     * **The check is the SSID, not the IP.** The field log shows what happens in every
     * session: a minute after joining `CQKY_…`, Android roams the phone back to the home
     * router (`la IP del hotspot cambió a 192.168.1.36`), and the ports were being
     * re-opened **on the home WiFi**, where the TFT cannot dial them. The log then read as
     * a normal re-bind, the TFT went black, and the rider had no idea the phone had left
     * the bike. So: leaving the hotspot closes the ports and says it plainly; the ports are
     * re-opened when the phone is back inside the hotspot with a new IP.
     */
    private fun ensureServers() {
        val ssid = NetworkBinding.wifiSsid(this)
        if (hotspotSsid.isNotEmpty() && ssid != hotspotSsid && ssid != "?") {
            if (tcp != null) {
                tcp?.stop()
                tcp = null
                KoveRuntime.tcp = null
                tcpHost = ""
                KoveState.videoConnected.value = false
                KoveState.controlConnected.value = false
            }
            if (!offHotspotLogged) {
                offHotspotLogged = true
                KoveLog.add(
                    "svc",
                    "el móvil se ha ido del hotspot: está en $ssid (la moto es $hotspotSsid) · " +
                        "los puertos TFT quedan fuera de la red de la moto, la pantalla quedará " +
                        "negra hasta volver a unirse a $hotspotSsid",
                )
            }
            return
        }
        if (ssid == hotspotSsid) offHotspotLogged = false
        val network = NetworkBinding.findWifiNetwork(this) ?: return
        val ip = NetworkBinding.wifiIpAddress(this, network)
        if (ip.isEmpty() || ip == "0.0.0.0") return
        // The safety net for the field case: a server with no listening ports cannot be the sink.
        // `openServersNow` refuses one, so this should never run; if the OS steals the ports, the
        // 5 s tick re-opens them on the hotspot interface.
        if (tcp?.listeningPorts() == 0) {
            KoveLog.add("svc", "el servidor TFT no tiene puertos listening: se reabren en $ip")
            tcp?.stop()
            tcp = null
            KoveRuntime.tcp = null
            tcpHost = ""
            KoveRuntime.wifiNetwork = network
            handler.postDelayed({ openServersNow(ip, network) }, REBIND_DELAY_MS)
            return
        }
        if (ip == tcpHost) return
        KoveLog.add("svc", "la IP dentro del hotspot cambió a $ip: los puertos se reabren")
        // `stop()` closes the listening sockets now (it used to leave them for the accept
        // loop to notice, up to 5 s), and the re-bind waits a beat + retries, so
        // `cannot bind port 15456: EADDRINUSE` does not kill the link for the ride.
        tcp?.stop()
        tcp = null
        KoveRuntime.tcp = null
        KoveRuntime.wifiNetwork = network
        KoveState.wifiIp.value = ip
        handler.postDelayed({ openServersNow(ip, network) }, REBIND_DELAY_MS)
    }

    private fun stopMirror() {
        handler.removeCallbacks(ticker)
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
        // The panel is closed here, the service that owns it. There is no shell
        // activity: the field log showed it as a blank page on the phone screen when
        // the phone joined the hotspot, and it took the TFT window down with it when
        // the system trimmed it (the «Desconectar» used to finish it through an intent,
        // a background activity launch that showed the shell on the phone).
        KoveRuntime.panel?.close()
        KoveRuntime.panel = null
        KoveRuntime.frameRoute = null
        releaseProjection()
        unregisterScreenReceiver()
        stopGpsFeed()
        handler.removeCallbacks(paintLoop)
        frameSource = null
        paintPanel = null
        // The workers leave their loops and each closes its own connection, so a stopped mirror
        // leaves no tile socket open in the phone.
        mapSource?.stopFetching()
        mapSource = null
        ble?.disconnect()
        ble = null
        KoveRuntime.ble = null
        encoder?.stop()
        encoder = null
        KoveRuntime.display = null
        KoveRuntime.tftDisplay = null
        tcp?.stop()
        tcp = null
        KoveRuntime.tcp = null
        wakeLock?.release()
        wakeLock = null
        KoveLog.add("svc", "Mirror stopped")
    }

    // ---------------- Notification ----------------

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "KoveNav mirroring",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Mirroring to the Kove 800X TFT"
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pending = android.app.PendingIntent.getActivity(
            this, 0, intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        // Field actions: stop mirroring from the shade, and share the log for diagnosis
        // without plugging the phone into a PC.
        val stop = android.app.PendingIntent.getService(
            this, 1, Intent(this, MirrorService::class.java).apply { action = ACTION_STOP },
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        val share = android.app.PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java).apply { action = ACTION_SHARE },
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                android.app.PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("KoveNav")
            .setContentText("Conectado a la Kove 800X")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(pending)
            .addAction(android.R.drawable.ic_media_pause, "Parar mirroring", stop)
            .addAction(android.R.drawable.ic_menu_share, "Compartir registro", share)
            .setOngoing(true)
            .build()
    }
}
