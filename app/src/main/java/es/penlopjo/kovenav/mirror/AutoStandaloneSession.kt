package es.penlopjo.kovenav.mirror

import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveLog
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Cadencia del ping de sesión (2026-12-06): OHU lo manda como "idle USB link probe" y
 * Rabidash mantiene la sesión pinging a gearhead; KoveNav no pingueaba y gearhead liberó
 * la proyección a los ~2:45. Cuatro segundos reproducen la constante 4000 ms de OHU.
 */
private const val AUTO_PING_INTERVAL_MS = 4_000L

/** `Control$ControlMsgType.MESSAGE_PING_REQUEST` = 11, confirmado en el dex de OHU. */
private const val AUTO_PING_ID = 0x0b

/**
 * The standalone Android Auto session on the head-unit server port: version exchange,
 * TLS over the AAP transport, discovery and the channel subset of [AutoSessionChannels].
 * The pieces existed for the stationary probe; this class makes the sequence a piece of
 * the app instead of probe-only inline code, with the same honest limits as the probe:
 *
 * - **no server authentication**: the trust manager is the caller's decision, and an
 *   unverified server lets any local app impersonate it and receive session data;
 * - **sensor values are supplied**, never invented here;
 * - the wire message ID of the server-side session close is still unconfirmed, so the
 *   session ends at the phase level: [phase] turns [AutoSessionPhase.CLOSED] when the
 *   server closes the socket or [run] returns, and the caller owns the socket.
 */
internal class AutoStandaloneSession(
    private val input: InputStream,
    private val output: OutputStream,
    private val sslContext: javax.net.ssl.SSLContext,
    private val capabilities: ByteArray,
    private val sensorValue: (Int) -> ByteArray,
    private val onVideo: (ByteArray) -> Unit,
) {
    var phase: AutoSessionPhase = AutoSessionPhase.ACTIVE
        private set

    /** Pings enviados por [run] y pongs recibidos; la carta de estadísticas los lee. */
    var pingsSent = 0
        private set
    var pongsReceived = 0
        private set

    /** The live channel handler, published while [run] executes; null outside it. */
    @Volatile private var channels: AutoSessionChannels? = null

    /**
     * Serializes the writes: the run thread answers the server while the handlebar thread
     * sends key events, and neither [javax.net.ssl.SSLEngine] nor the socket output stream
     * is thread-safe. The frames are small; contention is negligible.
     */
    private val sendLock = Any()

    /**
     * Whether a live session exists for keys: the synchronous gate the caller reads on its
     * own thread for the miss log -- the main looper cannot write the socket, see [sendKey].
     */
    fun canSendKey(): Boolean = channels != null && phase == AutoSessionPhase.ACTIVE

    /**
     * Sends one key event on the input channel while the session is active. Returns
     * false when there is no session or it has closed, so the caller logs the miss
     * instead of leaving the rider with a dead remote (the rule the pan door follows).
     * **Nunca desde el hilo principal**: la escritura va al socket y lanza
     * NetworkOnMainThreadException (campo 2026-12-07, la ▲ del QXS-001 tumbó la app); el
     * enlace la publica en su hilo "auto-key" tras la puerta [canSendKey].
     */
    fun sendKey(keycode: Int, down: Boolean, timestampMillis: Long): Boolean =
        sendKey(keycode, down, timestampMillis, 0)

    /** Sobrecarga del experimento de enderezo (campo 2 del informe), misma regla de hilos. */
    fun sendKey(keycode: Int, down: Boolean, timestampMillis: Long, dispChannelId: Int): Boolean {
        val session = channels ?: return false
        if (session.phase != AutoSessionPhase.ACTIVE) return false
        session.sendKey(keycode, down, timestampMillis, dispChannelId)
        return true
    }

    fun sendRotary(delta: Int, timestampMillis: Long): Boolean {
        val session = channels ?: return false
        if (session.phase != AutoSessionPhase.ACTIVE) return false
        session.sendRotary(delta, timestampMillis)
        return true
    }

    /** Experimento 2026-12-07: foco de vídeo sin petición, por si gearhead apaga la pantalla virtual. */
    fun sendVideoFocus(): Boolean {
        val session = channels ?: return false
        if (session.phase != AutoSessionPhase.ACTIVE) return false
        session.sendVideoFocus()
        return true
    }

    /**
     * Sends one touch action while the session is active. Puerta del diagnóstico del mando
     * (2026-12-07): misma regla de hilos que [sendKey], nunca desde el hilo principal.
     */
    fun sendTouch(x: Int, y: Int, action: Int, timestampMillis: Long): Boolean {
        val session = channels ?: return false
        if (session.phase != AutoSessionPhase.ACTIVE) return false
        session.sendTouch(x, y, action, timestampMillis)
        return true
    }

    /**
     * Runs the session until [deadlineMillis] (wall clock, [System.currentTimeMillis])
     * passes or the server closes the socket. Returns how many video messages arrived.
     * A clean EOF is the server closing the session, not an error.
     */
    fun run(deadlineMillis: Long): Int {
        val plaintext = AutoFrameReader(input, { throw IOException("Unexpected encrypted frame") })
        AutoVersionExchange.exchange(output, plaintext)
        val engine = sslContext.createSSLEngine().apply {
            useClientMode = true
            enabledProtocols = arrayOf("TLSv1.2")
        }
        AutoTlsHandshake.perform(engine, AutoHandshakeTransport(plaintext, output))
        val tls = AutoTlsFrames(engine)
        val encrypted = AutoFrameReader(input, tls::decrypt)
        // The discovery request is announced unencrypted, as observed on the bench.
        output.write(AutoFrameWriter.bulk(0, false, false, byteArrayOf(0, 4, 8, 0)))
        output.flush()
        val discovery = encrypted.readMessage() ?: return closeAndCount(0)
        check(
            discovery.channel == 0 && discovery.encrypted &&
                discovery.payload.size >= 2 && discovery.payload[0] == 0.toByte() &&
                discovery.payload[1] == 5.toByte(),
        ) { "Unexpected discovery request" }
        var videoMessages = 0
        val unhandledCounts = mutableMapOf<Int, Int>()
        try {
            val session = AutoSessionChannels(
                sensorValue = sensorValue,
                video = { bytes ->
                    videoMessages++
                    onVideo(bytes)
                },
                send = { reply -> sendEncrypted(tls, reply) },
            )
            channels = session
            sendEncrypted(tls, AutoChannelReply(0, 6, capabilities))
            // El ping viaja por el canal de control con id 0x0b y timestamp en microsegundos
            // (`elapsedRealtime` x 1_000_000), como lo construye OHU (`Control$PingRequest`).
            // Hilo propio: el bucle de lectura bloquea hasta que el servidor manda algo.
            val pingThread = Thread(
                {
                    try {
                        while (phase == AutoSessionPhase.ACTIVE && System.currentTimeMillis() < deadlineMillis) {
                            Thread.sleep(AUTO_PING_INTERVAL_MS)
                            if (phase != AutoSessionPhase.ACTIVE) break
                            val timestamp = SystemClock.elapsedRealtime() * 1_000_000L
                            sendEncrypted(tls, AutoChannelReply(0, AUTO_PING_ID, AutoProtoEncoder.number(1, timestamp)))
                            pingsSent++
                            if (pingsSent == 1) {
                                KoveLog.add(
                                    "android-auto",
                                    "ping al servidor enviado (id 0x${AUTO_PING_ID.toString(16)}), cada ${AUTO_PING_INTERVAL_MS / 1000} s",
                                )
                            }
                        }
                    } catch (_: InterruptedException) {
                        // La sesión terminó mientras se esperaba; el bucle de lectura lo cierra.
                    } catch (_: IOException) {
                        // El socket murió; el bucle de lectura reportará el cierre con su línea.
                    }
                },
                "auto-ping",
            ).apply { isDaemon = true }
            pingThread.start()
            while (phase == AutoSessionPhase.ACTIVE && System.currentTimeMillis() < deadlineMillis) {
                val message = encrypted.readMessage() ?: break // server closed the session
                val handled = session.handle(message)
                // Diagnostic: the control channel in order, and anything the session leaves
                // unanswered. The sequence before a close names the message the server waited on.
                val id = ((message.payload[0].toInt() and 255) shl 8) or (message.payload[1].toInt() and 255)
                if (message.channel == 0) {
                    if (id == 0x0c) {
                        // PingResponse: gearhead confirmó el ping; no se le responde nada.
                        pongsReceived++
                        if (pongsReceived == 1) {
                            KoveLog.add("android-auto", "pong del servidor (id 0x0c): el servidor responde al ping")
                        }
                    } else {
                        KoveLog.add(
                            "android-auto",
                            "control del servidor: id 0x${id.toString(16)}" + if (handled) "" else " (sin atender)",
                        )
                    }
                } else if (!handled) {
                    // Sonda 2026-12-06 (banco): los mensajes sin atender llevan sus primeros
                    // bytes en hex -- un JSON del servidor (ui config) se distingue de audio o
                    // de teclas sin adivinar. Throttle por (canal, id): los primeros 2 y uno de
                    // cada 50, para que un flujo no tape el resto de la traza.
                    val key = (message.channel shl 16) or id
                    val seen = unhandledCounts.merge(key, 1, Int::plus)!!
                    if (seen <= 2 || seen % 50 == 0) {
                        val hex = message.payload.take(48).joinToString(" ") { "%02x".format(it) }
                        // Sonda H.264: los códigos de inicio 00 00 01 delatan un flujo de vídeo
                        // sin envoltorio; su ausencia apunta a audio o a datos de otro tipo.
                        val p = message.payload
                        var starts = 0
                        for (i in 0 until p.size - 2) {
                            if (p[i] == 0.toByte() && p[i + 1] == 0.toByte() && p[i + 2] == 1.toByte()) starts++
                        }
                        KoveLog.add(
                            "android-auto",
                            "mensaje del servidor sin atender: canal ${message.channel}, " +
                                "id 0x${id.toString(16)}, ${message.payload.size} B, $starts códigos de inicio: $hex",
                        )
                    }
                }
            }
        } finally {
            channels?.close()
            channels = null
        }
        phase = AutoSessionPhase.CLOSED
        return videoMessages
    }

    private fun sendEncrypted(tls: AutoTlsFrames, reply: AutoChannelReply) {
        val plain = AutoProtoEncoder.join(
            byteArrayOf((reply.messageId shr 8).toByte(), reply.messageId.toByte()),
            reply.body,
        )
        synchronized(sendLock) {
            output.write(AutoFrameWriter.bulk(reply.channel, reply.control, true, tls.encrypt(plain)))
            output.flush()
        }
    }

    private fun closeAndCount(messages: Int): Int {
        phase = AutoSessionPhase.CLOSED
        return messages
    }
}