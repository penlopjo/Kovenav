package es.penlopjo.kovenav.mirror

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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

    /** The panel window on the virtual display (the SDK map of [TftWindow]): the **awake** path.
     *  The display is composited by the system only while the phone screen is on, so with the phone
     *  awake the picture the encoder streams is the map window, and the app asks **no** tiles. */
    private var panelWindow: TftWindow? = null
    /** The view tree of the paint path ([TftPaintPanel]), kept to close it on the switch. */
    private var paintPanel: TftPaintPanel? = null
    /** `ACTION_SCREEN_ON` / `ACTION_SCREEN_OFF`: the two doors that change the path live. */
    private var screenReceiver: BroadcastReceiver? = null

    /** The path the encoder is fed by right now: `"espejo"` (display + ventana del SDK, el móvil
     *  encendido) or `"pintado"` (la app pinta el frame, el móvil puede dormir). Written once per
     *  switch, so the field log and the status line say which picture the bike screen is getting. */
    private var mode = ""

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
                startForeground(NOTIFICATION_ID, buildNotification())
                KoveState.serviceRunning.value = true
                startMirror(
                    intent?.getStringExtra(EXTRA_BLE_MAC).orEmpty(),
                    intent?.getStringExtra(EXTRA_SSID).orEmpty(),
                )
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

        // No activity is launched at connect: the field log showed what the shell did
        // to the rider. `TftActivity` was launched as the TFT shell, so joining the
        // hotspot threw a blank page on the phone screen, and the panel window died with
        // it when the system trimmed the shell. The service owns the window and drives
        // the NavView transitions itself (see [TftWindow]), so the phone stays on the
        // UI the rider was using.
        if (!Settings.canDrawOverlays(this)) {
            KoveLog.add("svc", "falta el permiso de superposición: la TFT no tendrá ventana")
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

    /** **El espejo (el móvil encendido)**: la display virtual y la ventana del SDK sobre ella. El
     *  compositor pinta la ventana mientras la pantalla del teléfono está encendida, así el encoder
     *  manda el mapa que el rider ve en el teléfono, y la app **no** pide teselas. La ventana requiere el
     *  permiso de superposición; sin él el log lo dice y la pantalla queda negra.
     *
     *  Al pasar se cierra la vía pintada (panel, cola de teselas, GPS del panel, loop de pintura) y se
     *  suelta el encoder, que se configura de nuevo para la display. */
    private fun startEspejo() {
        if (mode == "espejo") return
        mode = "espejo"
        stopPintadoPath()
        val enc = encoder ?: return
        enc.start()
        KoveRuntime.tftDisplay = enc.display
        openPanel(enc)
        enc.requestSyncFrame()
        KoveLog.add(
            "svc",
            "modo espejo: display ${enc.displayId} + ventana del SDK · la pantalla del móvil encendida " +
                "compone el cuadro · la app no pide teselas · ${KoveState.tftWindow.value}",
        )
    }

    /** **El pintado (el móvil apagado)**: sin display, sin ventana. La app compone el frame (teselas +
     *  panel + anillo) y lo entrega al GL; es el único camino que sigue pintando con el teléfono en el
     *  bolsillo. La cola de teselas y la prefetch (`A`/`P2`) viven aquí: con la pantalla apagada, el
     *  centro de una pantalla nueva se contesta en paralelo por los datos del teléfono. */
    private fun startPintado() {
        if (mode == "pintado") return
        mode = "pintado"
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
        handler.postDelayed(paintLoop, PAINT_INTERVAL_MS)
        startGpsFeed()
        KoveLog.add(
            "svc",
            "modo pintado: la app pinta el frame · ${enc.glStatus()} · panel ${p.describe()} · " +
                "pintando a ${1000 / PAINT_INTERVAL_MS} fps",
        )
    }

    /** Close the mirror path: the window first (the NavView transitions belong to it), then the
     *  display and the codec, so the next path configures its own encoder. */
    private fun stopEspejoPath() {
        panelWindow?.close()
        panelWindow = null
        encoder?.stop()
        KoveRuntime.tftDisplay = null
        KoveState.tftDisplayId.value = -1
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
            "el servicio escucha la pantalla del móvil: encendida → espejo (la ventana del SDK compone " +
                "el cuadro, la app no pide teselas), apagada → pintado (la app pinta el frame con las " +
                "teselas en paralelo)",
        )
    }

    private fun unregisterScreenReceiver() {
        screenReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenReceiver = null
    }

    /**
     * The map window on the TFT display, owned here. Created, started and resumed by the
     * service, so the panel is live even with the shell activity gone, and it is closed
     * only when mirroring stops.
     */
    private fun openPanel(enc: PresentationEncoder) {
        val display = enc.display ?: run {
            KoveLog.add("svc", "sin display TFT: el panel no se crea")
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            KoveLog.add("svc", "sin permiso de superposición: no se añade la ventana del mapa")
            return
        }
        val p = TftWindow(this, display, scope)
        try {
            p.show()
            p.start()
            p.resume()
            KoveRuntime.panel = p
            panelWindow = p
            KoveRuntime.tftDisplay = display
            KoveLog.add("svc", "panel del servicio: ${p.describe()}")
        } catch (e: Exception) {
            // A rejected window is the field case for a black TFT: the log says which
            // exception, instead of the process dying in the SDK.
            KoveLog.add(
                "svc",
                "la ventana del panel fue rechazada (${e.javaClass.simpleName}): ${e.message} " +
                    "(revisa el permiso de superposición)",
            )
        }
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
                if (mode == "espejo")
                    "espejo: display ${encoder?.displayId} · ${encoder?.displayStateLine()} · ventana=${KoveState.tftWindow.value} · ${panelWindow?.describe().orEmpty()}"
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
            // A frame is made only when something changed (the camera moved, the panel invalidated, tiles
            // arrived). Nothing changed costs no bitmap, no upload, no encoder frame: the head unit keeps
            // the last picture, and the phone keeps the cycles it was spending on an unchanged screen.
            if (src.needsPaint()) {
                runCatching { enc.paintFrame(src.compose()) }
                    .onFailure { e ->
                        KoveLog.add(
                            "TFT",
                            "el frame pintado no llegó al encoder: ${e.javaClass.simpleName}: ${e.message}",
                        )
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
        KoveLog.add("svc", "IP del hotspot: $ip, se abren los puertos")
        openServersNow(ip, network)
    }

    private fun openServersNow(hostIp: String, network: android.net.Network?) {
        val server = openServers(hostIp, network)
        tcp = server
        KoveRuntime.tcp = server
        server.start()
    }

    private fun openServers(hostIp: String, network: android.net.Network?): KoveTcpServer {
        tcpHost = hostIp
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
        if (ip.isEmpty() || ip == "0.0.0.0" || ip == tcpHost) return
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
        // The panel is closed here, the service that owns it. There is no shell
        // activity: the field log showed it as a blank page on the phone screen when
        // the phone joined the hotspot, and it took the TFT window down with it when
        // the system trimmed it (the «Desconectar» used to finish it through an intent,
        // a background activity launch that showed the shell on the phone).
        KoveRuntime.panel?.close()
        KoveRuntime.panel = null
        KoveRuntime.frameRoute = null
        panelWindow = null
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
