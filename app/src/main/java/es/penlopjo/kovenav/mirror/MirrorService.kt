package es.penlopjo.kovenav.mirror

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import es.penlopjo.kovenav.MainActivity
import es.penlopjo.kovenav.TftActivity
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.TrackRecorder
import es.penlopjo.kovenav.kove.BleClient
import es.penlopjo.kovenav.kove.KoveTcpServer
import es.penlopjo.kovenav.kove.NetworkBinding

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

        private const val CHANNEL_ID = "kovenav_mirror"
        private const val NOTIFICATION_ID = 1001
    }

    private val handler = Handler(Looper.getMainLooper())
    private var tcp: KoveTcpServer? = null
    private var encoder: PresentationEncoder? = null
    private var ble: BleClient? = null
    private var wakeLock: CpuWakeLock? = null
    private var recorder: TrackRecorder? = null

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
        super.onDestroy()
    }

    // ---------------- Mirror lifecycle ----------------

    private fun startMirror(bleMac: String, ssid: String) {
        if (tcp != null) return
        KoveState.bleMac.value = bleMac

        // Bind every socket to the bike's hotspot, otherwise Android sends them
        // through mobile data and the TFT can't reach the phone.
        val network = NetworkBinding.findWifiNetwork(this)
        KoveRuntime.wifiNetwork = network
        val bound = NetworkBinding.bindProcessToNetwork(this, network)
        KoveState.wifiIp.value = NetworkBinding.wifiIpAddress(this, network)
        KoveState.gateway.value = NetworkBinding.gatewayAddress(this, network)
        KoveState.ssid.value = NetworkBinding.wifiSsid(this)
        KoveLog.add(
            "svc",
            "Hotspot: ssid=${KoveState.ssid.value} network=$network bound=$bound " +
                "ip=${KoveState.wifiIp.value} gw=${KoveState.gateway.value}",
        )

        wakeLock = CpuWakeLock(this).apply { acquire() }

        // The ride is recorded while mirroring runs: the GPX is shared when mirroring
        // stops, so the rider keeps the day's track without touching the phone.
        val rec = TrackRecorder(this)
        recorder = rec
        rec.start()

        val server = openServers(KoveState.wifiIp.value, network)
        tcp = server
        KoveRuntime.tcp = server

        val enc = PresentationEncoder(
            context = this,
            width = TFT_WIDTH,
            height = TFT_HEIGHT,
            dpi = TFT_DPI,
            fps = TFT_FPS,
            sink = { bytes -> server.writeVideo(bytes) },
        )
        encoder = enc
        KoveRuntime.display = enc
        enc.start()
        KoveRuntime.tftDisplay = enc.display
        KoveLog.add("svc", "Virtual display id=${enc.displayId} running=${enc.isRunning()}")

        // The panel is a Presentation on that display, hosted by this shell activity.
        if (!Settings.canDrawOverlays(this)) {
            KoveLog.add("svc", "falta el permiso de superposición: la TFT no tendrá ventana")
        }
        TftDisplayLauncher.launch(this, TftActivity::class.java)

        server.start()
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
            if (KoveState.tftWindow.value == "sin ventana") {
                KoveLog.add("svc", "no hay ventana del mapa en el display de la TFT")
            }
        }, 12_000L)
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
                KoveLog.add(
                    "svc",
                    "frames=${KoveState.frames.value} bytes=${KoveState.bytesSent.value / 1024}KB " +
                        "vídeo=${KoveState.videoConnected.value} ventana=${KoveState.tftWindow.value}",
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
     */
    private fun ensureServers() {
        val network = NetworkBinding.findWifiNetwork(this) ?: return
        val ip = NetworkBinding.wifiIpAddress(this, network)
        if (ip.isEmpty() || ip == tcpHost) return
        KoveLog.add("svc", "la IP del hotspot cambió a $ip: los puertos se reabren")
        tcp?.stop()
        tcp = null
        KoveRuntime.wifiNetwork = network
        KoveState.wifiIp.value = ip
        val server = openServers(ip, network)
        tcp = server
        KoveRuntime.tcp = server
        server.start()
    }

    private fun stopMirror() {
        handler.removeCallbacks(ticker)
        KoveState.mirroring.value = false
        KoveState.serviceRunning.value = false
        KoveState.bleConnected.value = false
        KoveState.videoConnected.value = false
        KoveState.controlConnected.value = false
        KoveRuntime.tbtSender = null
        // The shell closes itself by watching `serviceRunning` (see TftActivity).
        // Launching an activity from here pulled the TFT shell to the front on every
        // «Desconectar»: the phone jumped to the map screen with no rider action.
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

        // The ride stays in the app's own folder; no share sheet is opened, so the
        // chooser (which in MIUI lands on Google Maps) never appears on disconnect.
        // The rider exports it on demand from «Gestión de tracks».
        val ride = recorder?.stop()
        recorder = null
        if (ride != null) KoveLog.add("track", "rodada guardada en ${ride.absolutePath}")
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
