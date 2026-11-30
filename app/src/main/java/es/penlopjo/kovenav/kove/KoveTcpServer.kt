package es.penlopjo.kovenav.kove

import android.net.Network
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.BindException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * TCP servers that the Kove TFT connects to. All sockets are bound to the phone IP
 * of the bike hotspot, otherwise Android routes them through mobile data (which has
 * no route to the TFT).
 *
 *  - 17818 control: framed JSON + binary handshake, TBT HUD, echoes TFT heartbeats
 *  - 15456 video: 69 byte header + H.264 NAL stream + 2 s heartbeat
 *  - 15457 heartbeat: 6 byte keep-alive every 450 ms
 */
class KoveTcpServer(
    private val hostIp: String,
    /** The hotspot [Network] the ports were opened on. It is **not** used to bind accepted sockets
     *  (see [acceptSocket], where the bind fails with `Socket is connected`); it stays because
     *  [MirrorService] keeps the same network alive for re-opening the ports when the hotspot IP moves. */
    @Suppress("unused") private val wifiNetwork: Network?,
    private val width: Int,
    private val height: Int,
    private val videoEnabled: Boolean = true,
    private val onVideoConnected: (OutputStream) -> Unit,
    private val onVideoDisconnected: () -> Unit,
    private val onControlJson: (String) -> Unit = { },
) {
    private val running = AtomicBoolean(false)
    private val videoConnected = AtomicBoolean(false)
    private val controlConnected = AtomicBoolean(false)
    private val handshakeDone = AtomicBoolean(false)
    val bytesSent = AtomicLong(0)

    private var videoSocket: Socket? = null
    private var controlSocket: Socket? = null
    private var heartbeatSocket: Socket? = null
    private var videoOut: OutputStream? = null
    private var controlOut: OutputStream? = null
    private val videoLock = Any()
    private val controlLock = Any()
    private val controlExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "kove-control-tx").apply { isDaemon = true }
    }

    private val threads = mutableListOf<Thread>()

    /**
     * The listening sockets. They are closed **in `stop()`**: the accept loop only
     * notices `running == false` when its `soTimeout` expires (up to 5 s), and the
     * field check `la IP del hotspot cambió … los puertos se reabren` proved the
     * re-bind ran while the old listeners were still open → `EADDRINUSE` on 15456,
     * 15457 and 17818, i.e. from that moment the TFT had no port to dial and the
     * panel screen was black for the rest of the ride.
     */
    private val servers = mutableListOf<ServerSocket>()

    /**
     * Binds the listening ports **synchronously** and answers how many of them ended
     * up listening. The bind used to run inside each accept thread, so the caller
     * (see `MirrorService.openServersNow`) could not know whether a server had opened
     * any port. The field log of 2026-11-22 shows the two doors of the ports (the
     * startup IP poll and the hotspot IP rebind) reaching `openServersNow` one second
     * apart: the first server bound the three ports, the second failed `EADDRINUSE` ×3,
     * `tcp` was assigned to that server **with no listeners**, the encoder sink wrote
     * against it (`bytes=0KB` for 27 min, `900 frames descartados`), and the TFT kept
     * the last frame it had. Binding here lets the caller refuse a server that did not
     * open a single port.
     */
    fun openPorts(): Int {
        if (running.get()) return 0
        running.set(true)
        val ports = if (videoEnabled)
            intArrayOf(KoveProtocol.PORT_VIDEO, KoveProtocol.PORT_CONTROL, KoveProtocol.PORT_HEARTBEAT)
        else
            intArrayOf(KoveProtocol.PORT_CONTROL, KoveProtocol.PORT_HEARTBEAT)
        var bound = 0
        for (port in ports) {
            val s = bindWithRetry(port) ?: continue
            servers.add(s)
            bound++
            KoveLog.add("TCP: listening on $hostIp:$port")
        }
        return bound
    }

    /** The accept loops, started only **after** `openPorts()` answered listening ports. */
    fun startAccept() {
        for (s in servers) {
            val handler = when (s.localPort) {
                KoveProtocol.PORT_VIDEO -> ::acceptVideo
                KoveProtocol.PORT_HEARTBEAT -> ::acceptHeartbeat
                else -> ::acceptControl
            }
            spawn("kove-server-${s.localPort}") { acceptLoop(s, handler) }
        }
    }

    /** How many ports this server is listening on. 0 = the TFT has no port to dial. */
    fun listeningPorts(): Int = servers.size

    fun stop() {
        running.set(false)
        videoConnected.set(false)
        controlConnected.set(false)
        handshakeDone.set(false)
        threads.forEach { it.interrupt() }
        threads.clear()
        // Release the ports synchronously: the caller re-binds right after `stop()`
        // (see `MirrorService.ensureServers`), so closing here is what makes the
        // re-bind succeed.
        servers.forEach { closeQuietly(it) }
        servers.clear()
        closeQuietly(videoSocket); closeQuietly(controlSocket); closeQuietly(heartbeatSocket)
        synchronized(videoLock) { videoOut = null }
        synchronized(controlLock) { controlOut = null }
        controlExecutor.shutdownNow()
        KoveLog.add("TCP: all servers closed")
    }

    fun isVideoConnected(): Boolean = videoConnected.get()

    /** H.264 NAL stream to the TFT (port 15456). */
    fun writeVideo(data: ByteArray): Boolean {
        synchronized(videoLock) {
            val os = videoOut ?: return false
            try {
                os.write(data)
                os.flush()
                bytesSent.addAndGet(data.size.toLong())
                KoveState.bytesSent.value = bytesSent.get()
                return true
            } catch (e: IOException) {
                KoveLog.add("TCP: video write failed: ${e.message}")
                videoConnected.set(false)
                closeQuietly(videoSocket)
                return false
            }
        }
    }

    /** Framed JSON on the control port (TBT HUD, media, flags). Offloaded off the caller thread
     *  because TBT/media listeners run on main and socket writes throw NetworkOnMainThreadException. */
    fun sendControlJson(json: org.json.JSONObject) {
        if (!running.get() || !controlConnected.get()) return
        val framed = KoveProtocol.frameJson(json)
        runCatching {
            controlExecutor.execute {
                synchronized(controlLock) {
                    val os = controlOut ?: return@execute
                    try {
                        os.write(framed)
                        os.flush()
                    } catch (e: Exception) {
                        KoveLog.add("TCP: control write failed: ${e.javaClass.simpleName}: ${e.message}")
                        controlConnected.set(false)
                    }
                }
            }
        }
    }

    private fun spawn(name: String, body: () -> Unit): Thread =
        Thread(body, name).also { it.isDaemon = true; threads.add(it); it.start() }

    /**
     * The accepted TFT socket. `Network#bindSocket` **cannot** be applied here: it is for sockets
     * that are not connected yet, and an accepted socket is already connected, so the bind threw
     * `Socket is connected` three times in the field log (once per port) and the line read as a
     * failure the rider could not act on. Routing is decided by the interface the listen socket
     * sits on, and `createBoundServerSocket` binds the listeners to the hotspot IP, so the reply
     * to the TFT leaves on the bike interface by construction.
     *
     * `TCP_NODELAY` and the send buffer are set here because the video socket writes **one write per
     * frame** (~5 KB): Nagle would hold the tail of each frame until the TFT's ACK comes back through
     * the bike AP, so every frame pays a round trip, and the field complaint is exactly "the TFT
     * copies late". Nagle stays off, and 256 KB of send buffer absorbs a burst of keyframes without
     * blocking the pump right away.
     */
    private fun acceptSocket(server: ServerSocket): Socket? = try {
        server.soTimeout = ACCEPT_TIMEOUT_MS
        val socket = server.accept()
        runCatching {
            socket.tcpNoDelay = true
            socket.sendBufferSize = SEND_BUFFER_BYTES
        }
        socket
    } catch (e: SocketTimeoutException) {
        null
    }

    private fun acceptLoop(server: ServerSocket, handler: (Socket) -> Unit) {
        while (running.get()) {
            try {
                val socket = acceptSocket(server)
                if (socket == null) continue
                handler(socket)
            } catch (e: IOException) {
                if (!running.get()) break
                if (!sleep(1000L)) break
            } catch (_: InterruptedException) {
                break
            }
        }
        closeQuietly(server)
    }

    /**
     * Binding is retried because the previous session may still be releasing the port
     * (a socket only leaves the listen state when its thread notices the stop). One
     * attempt was the field failure: `cannot bind port 15456: EADDRINUSE` and the
     * TFT never got a video port again.
     */
    private fun bindWithRetry(port: Int): ServerSocket? {
        var attempt = 0
        while (running.get()) {
            attempt++
            try {
                return createBoundServerSocket(port)
            } catch (e: IOException) {
                if (!running.get()) return null
                if (attempt >= BIND_ATTEMPTS) {
                    KoveLog.add(
                        "TCP",
                        "no se puede ligar el puerto $port en $hostIp: ${e.message} " +
                            "(el hotspot aún no da IP o el puerto sigue ocupado)",
                    )
                    return null
                }
                KoveLog.add("TCP", "puerto $port ocupado, reintento $attempt")
                if (!sleep(BIND_RETRY_MS)) return null
            }
        }
        return null
    }

    private fun createBoundServerSocket(port: Int): ServerSocket {
        val server = ServerSocket()
        server.reuseAddress = true
        server.bind(InetSocketAddress(hostIp, port))
        return server
    }

    /** A sleep that survives the interrupt `stop()` sends: the crash handler must not
     *  see `InterruptedException` as a field crash (the log was full of them). */
    private fun sleep(ms: Long): Boolean = try {
        Thread.sleep(ms)
        true
    } catch (_: InterruptedException) {
        false
    }

    // ─── Video (15456) ──────────────────────────────────────────────

    private fun acceptVideo(socket: Socket) {
        val os = socket.getOutputStream()
        synchronized(videoLock) { videoOut = os }
        videoConnected.set(true)
        KoveState.videoConnected.value = true
        KoveLog.add("TCP: TFT video connected from ${socket.inetAddress?.hostAddress}")

        os.write(KoveProtocol.videoSizeHeader(width, height))
        os.flush()

        spawn("kove-video-reader") { readVideo(socket) }
        spawn("kove-video-heartbeat") {
            while (running.get() && videoConnected.get()) {
                if (!sleep(2000L)) break
                writeVideo(KoveProtocol.HEARTBEAT_PACKET)
            }
        }

        onVideoConnected(os)

        while (running.get() && videoConnected.get()) {
            if (!sleep(200L)) break
        }
        synchronized(videoLock) { videoOut = null }
        videoConnected.set(false)
        KoveState.videoConnected.value = false
        closeQuietly(socket)
        KoveLog.add("TCP: TFT video disconnected")
        onVideoDisconnected()
    }

    private fun readVideo(socket: Socket) {
        val input = try { socket.getInputStream() } catch (_: Exception) { return }
        val buffer = ByteArray(8192)
        while (running.get() && videoConnected.get()) {
            val n = try { input.read(buffer) } catch (_: Exception) { -1 }
            if (n == -1) break
        }
    }

    // ─── Control (17818) ────────────────────────────────────────────

    private fun acceptControl(socket: Socket) {
        val os = socket.getOutputStream()
        synchronized(controlLock) { controlOut = os }
        controlConnected.set(true)
        KoveState.controlConnected.value = true
        KoveLog.add("TCP: TFT control connected from ${socket.inetAddress?.hostAddress}")

        // The phone is the server, so the handshake starts with the TUC query.
        synchronized(controlLock) { sendFrame(os, KoveProtocol.tucGet()) }

        spawn("kove-control-reader") { readControl(socket, os) }
        spawn("kove-control-heartbeat") {
            while (running.get() && controlConnected.get()) {
                if (!sleep(HEARTBEAT_MS)) break
                try {
                    synchronized(controlLock) {
                        os.write(KoveProtocol.HEARTBEAT_PACKET)
                        os.flush()
                    }
                } catch (_: Exception) {
                    controlConnected.set(false)
                }
            }
        }
        while (running.get() && controlConnected.get()) {
            if (!sleep(200L)) break
        }

        synchronized(controlLock) { controlOut = null }
        KoveState.controlConnected.value = false
        closeQuietly(socket)
        KoveLog.add("TCP: TFT control disconnected")
    }

    private fun readControl(socket: Socket, os: OutputStream) {
        val input: InputStream = try { socket.getInputStream() } catch (_: Exception) { return }
        val readBuf = ByteArray(4096)
        val buffer = ByteArrayOutputStream()

        while (running.get() && controlConnected.get()) {
            val n = try { input.read(readBuf) } catch (e: Exception) { -1 }
            if (n == -1) break
            buffer.write(readBuf, 0, n)
            drainControl(buffer, os)
        }
    }

    /** Deframing loop: heartbeat echo, framed JSON, raw JSON, resync on garbage. */
    private fun drainControl(buffer: ByteArrayOutputStream, os: OutputStream) {
        while (buffer.size() > 0) {
            val bytes = buffer.toByteArray()

            if (bytes.size >= 6 && bytes.startsWith(KoveProtocol.HEARTBEAT_PACKET)) {
                // The TFT (2026 models) pings on the control port and expects the
                // exact same bytes back, otherwise it refuses to open video.
                try {
                    os.write(KoveProtocol.HEARTBEAT_PACKET)
                    os.flush()
                } catch (_: Exception) {
                    controlConnected.set(false)
                    return
                }
                reset(buffer, bytes, 6)
                completeHandshake(os)
                continue
            }

            if (bytes.size >= 2 && bytes[0] == KoveProtocol.FRAME_HEAD_HIGH &&
                bytes[1] == KoveProtocol.FRAME_HEAD_LOW
            ) {
                if (bytes.size < 6) return // wait for the length header
                val len = ((bytes[2].toInt() and 0xFF) shl 24) or
                    ((bytes[3].toInt() and 0xFF) shl 16) or
                    ((bytes[4].toInt() and 0xFF) shl 8) or
                    (bytes[5].toInt() and 0xFF)
                if (len < 0 || len > 65536) {
                    KoveLog.add("TCP: bad control frame length $len, resyncing")
                    reset(buffer, bytes, 2)
                    continue
                }
                val frameLen = 2 + 4 + len + 1
                if (bytes.size < frameLen) return
                val payload = String(bytes, 6, len, Charsets.UTF_8)
                KoveLog.add("TCP <- control: ${payload.take(120)}")
                onControlJson(payload)
                reset(buffer, bytes, frameLen)
                completeHandshake(os)
                continue
            }

            if (bytes[0] == '{'.code.toByte()) {
                var depth = 0
                var end = -1
                for (i in bytes.indices) {
                    when (bytes[i]) {
                        '{'.code.toByte() -> depth++
                        '}'.code.toByte() -> {
                            depth--
                            if (depth == 0) { end = i; break }
                        }
                    }
                }
                if (end == -1) return
                val payload = String(bytes, 0, end + 1, Charsets.UTF_8)
                KoveLog.add("TCP <- control: ${payload.take(120)}")
                onControlJson(payload)
                reset(buffer, bytes, end + 1)
                completeHandshake(os)
                continue
            }

            // Unrecognised byte: skip forward to the next known header.
            val sync = (1 until bytes.size).firstOrNull {
                bytes[it] == KoveProtocol.FRAME_HEAD_HIGH ||
                    bytes[it] == KoveProtocol.HEARTBEAT_PACKET[0] ||
                    bytes[it] == '{'.code.toByte()
            }
            if (sync == null) {
                buffer.reset()
                return
            }
            reset(buffer, bytes, sync)
        }
    }

    private fun reset(buffer: ByteArrayOutputStream, bytes: ByteArray, consumed: Int) {
        buffer.reset()
        if (bytes.size > consumed) buffer.write(bytes, consumed, bytes.size - consumed)
    }

    /** Binary handshake, sent once the TFT is talking to us. */
    private fun completeHandshake(os: OutputStream) {
        if (handshakeDone.getAndSet(true)) return
        try {
            os.write(KoveProtocol.pingPacket())
            os.write(KoveProtocol.startMirroringPacket())
            os.write(KoveProtocol.emailPacket("kovenav@localhost"))
            os.write(KoveProtocol.packet(0x01, 0x0E, 0x00, 0x00, 0x00, 0x00))
            os.write(KoveProtocol.packet(0x01, 0x11, 0x00, 0x00, 0x00, 0x00))
            os.flush()
            sendFrame(os, KoveProtocol.insideNavi(2))
            sendFrame(os, KoveProtocol.insideNavi(1))
            KoveLog.add("TCP: control handshake done")
            KoveState.mirroring.value = true
        } catch (e: Exception) {
            KoveLog.add("TCP: handshake failed: ${e.message}")
        }
    }

    private fun sendFrame(os: OutputStream, json: org.json.JSONObject) {
        try {
            os.write(KoveProtocol.frameJson(json))
            os.flush()
        } catch (e: Exception) {
            KoveLog.add("TCP: frame write failed: ${e.message}")
        }
    }

    private fun acceptHeartbeat(socket: Socket) {
        KoveState.heartbeatConnected.value = true
        KoveLog.add("TCP: TFT heartbeat port connected")
        val os = try { socket.getOutputStream() } catch (_: Exception) { return }
        while (running.get()) {
            try {
                os.write(KoveProtocol.HEARTBEAT_PACKET)
                os.flush()
            } catch (e: Exception) {
                break
            }
            if (!sleep(HEARTBEAT_MS)) break
        }
        KoveState.heartbeatConnected.value = false
        closeQuietly(socket)
    }

    private fun closeQuietly(socket: java.io.Closeable?) {
        try { socket?.close() } catch (_: Exception) {}
    }

    companion object {
        private const val ACCEPT_TIMEOUT_MS = 5000
        private const val HEARTBEAT_MS = 450L
        /** Rebind attempts, 1.5 s apart: the ports free themselves within a few seconds. */
        private const val BIND_ATTEMPTS = 8
        private const val BIND_RETRY_MS = 1500L
        /** 256 KB: ~50 frames of 5 KB, so a slow read by the TFT does not immediately block the pump. */
        private const val SEND_BUFFER_BYTES = 256 * 1024
    }
}

private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
    if (size < prefix.size) return false
    for (i in prefix.indices) if (this[i] != prefix[i]) return false
    return true
}
