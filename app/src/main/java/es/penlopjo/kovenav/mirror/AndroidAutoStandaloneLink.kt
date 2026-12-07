package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.kove.HandlebarKey
import es.penlopjo.kovenav.kove.HandlebarKeyManager
import es.penlopjo.kovenav.kove.RemoteControlManager
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLContext

/**
 * **La sesión autónoma de Android Auto como origen de pintado**: dial al servidor de unidad
 * principal (5277), la secuencia completa de [AutoStandaloneSession] (versión → TLS sobre AAP →
 * descubrimiento → canales), vídeo H.264 decodificado aquí y publicado como [AutoVideoFrame]
 * para el latido del pintado.
 *
 * Las posiciones son las de la sonda de banco, escritas en el log para que se lean en campo:
 * - **sin autenticar el servidor**: el contexto TLS lo aporta el llamador con confianza total;
 *   otra aplicación local podría suplantar el servidor y recibir datos de la sesión;
 * - **sensores simulados**: el valor 0 se supplies desde aquí; ningún dato de la moto se
 *   inventa ni se afirma;
 * - **audio anunciado y no reproducido**: los canales de audio se anuncian en las capacidades
 *   ([AutoCapabilities]) pero no hay captura ni enrutado al intercomunicador todavía;
 * - **mando**: las cuatro teclas del manillar se envían al servidor como eventos de teclado
 *   Android ([AutoInputKeys]) en el canal de entrada; el release se sintetiza porque el
 *   mando Kove solo reporta la pulsación.
 *
 * El watchdog es el `soTimeout` del socket: 15 s de silencio del servidor y la sesión cae a
 * `failed`, igual que la segunda pantalla de Open Headunit. El cierre de sesión en el cable
 * sigue sin confirmar; al caer, la puerta deja el cooldown y vuelve a dialar.
 */
internal class AndroidAutoStandaloneLink(
    private val sslContext: () -> SSLContext?,
) : AutoVideoSource {
    @Volatile override var state = "off"
        private set
    @Volatile override var lastError = ""
        private set
    @Volatile override var latestFrame: AutoVideoFrame? = null
        private set
    @Volatile private var socket: Socket? = null

    /** The live session, published while [run] executes; the handlebar door reads it. */
    @Volatile private var activeSession: AutoStandaloneSession? = null

    private val running = AtomicBoolean(false)
    private val lock = Any()

    /**
     * The handlebar door: registered while the option is on ([start]) and removed when it
     * goes off ([stop]). The key acts on Android Auto **and** on the map owner (the
     * established listener pattern -- [es.penlopjo.kovenav.nav.NavCoordinator] does the
     * same for the voice mute); the map action is hidden behind the video while it paints.
     */
    private val handlebarListener: (HandlebarKey) -> Unit = { key -> onHandlebarKey(key) }

    /** Whether the down of the press currently routed to Android Auto was sent, so the matching
     *  up is consumed instead of answering with the normal zoom/pan/UI/volume action. */
    @Volatile private var autoKeyPending = false

    /**
     * Las teclas se escriben fuera del hilo principal: el callback de MediaSession del
     * QXS-001 llega en el looper principal y escribir el socket ahí lanzó
     * NetworkOnMainThreadException y tumbó la app en la primera ▲ (campo 2026-12-07). Un
     * solo hilo serializa la pulsación y el release sintetizado, en orden.
     */
    private val keyWriter = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "auto-key").apply { isDaemon = true }
    }

    override fun start() {
        check(running.compareAndSet(false, true))
        HandlebarKeyManager.addListener(handlebarListener)
        // The QXS-001 remote is the door the rider actually presses: while this link is live its
        // d-pad keys steer the projected UI instead of the phone volume (hard rule 2: one door).
        RemoteControlManager.androidAutoKeyInterceptor = { key, isDown ->
            onAutoRemoteKey(key, isDown)
        }
        // Banco del teléfono: la activity de depuración lee este enlace (estado y último error)
        // y el tap de frames, para poder diagnosticar el mando viendo la UI proyectada en la mesa.
        AutoPreviewTap.link = this
        state = "dialing"
        Thread({ run() }, "android-auto-standalone").apply { isDaemon = true; start() }
    }

    override fun stop() {
        HandlebarKeyManager.removeListener(handlebarListener)
        RemoteControlManager.androidAutoKeyInterceptor = null
        autoKeyPending = false
        synchronized(lock) {
            running.set(false)
            state = "off"
            latestFrame = null
        }
        try {
            socket?.close()
        } catch (e: java.io.IOException) {
            KoveLog.add("android-auto", "no se pudo cerrar el socket: ${e.message}")
        }
    }

    /**
     * One handlebar press becomes one Android Auto key event (press + a synthesized
     * release: the Kove remote reports the press only, and a key left down would make the
     * projected UI repeat it). The miss is answered in the log -- a silent press is the
     * dead remote the rider reads -- and so is the hit, in the words the rider reads.
     */
    private fun onHandlebarKey(key: HandlebarKey) {
        val (keycode, word) = when (key) {
            HandlebarKey.ESC -> AutoInputKeys.BACK to "ESC"
            HandlebarKey.ENTER -> AutoInputKeys.DPAD_CENTER to "ENTER"
            HandlebarKey.UP -> AutoInputKeys.DPAD_UP to "UP"
            HandlebarKey.DOWN -> AutoInputKeys.DPAD_DOWN to "DOWN"
        }
        val session = activeSession
        if (session == null || !session.canSendKey()) {
            KoveLog.add("manillar", "tecla $word sin sesión autónoma: la atiende el mapa")
            return
        }
        KoveLog.add("manillar", "mando: $word → Android Auto (keycode $keycode)")
        // Press y release viajan los dos por auto-key: campo 13:42:50, el press síncrono del
        // callback lanzó NetworkOnMainThreadException y la tecla nunca llegó al socket. El
        // release solo se programa si el press salió (nada de key-up huérfano).
        keyWriter.execute {
            if (writeKey(session, keycode, true, SystemClock.elapsedRealtime())) {
                keyWriter.schedule(
                    { writeKey(session, keycode, false, SystemClock.elapsedRealtime()) },
                    RELEASE_DELAY_MILLIS,
                    TimeUnit.MILLISECONDS,
                )
            }
        }
    }

    /**
     * One QXS-001 remote press becomes one Android Auto key event, the same door as the
     * handlebar: press plus a synthesized release, because the remote reports the press and a
     * key left down would make the projected UI repeat it. ▲▼ arrive as a volume direction pair
     * (down+up) and ● as a key event; both reach [RemoteControlManager.onKey], which routes the
     * down here while the session is live. ◀ ▶ and POWER keep their normal action: the standalone
     * announcement carries no d-pad left/right keycode yet, and a keycode the binding does not
     * list would be rejected by the server. The hit and the miss are both logged, in the words
     * the rider reads.
     */
    private fun onAutoRemoteKey(key: RemoteControlManager.Key, isDown: Boolean): Boolean {
        val (keycode, word) = when (key) {
            RemoteControlManager.Key.UP -> AutoInputKeys.DPAD_UP to "▲"
            RemoteControlManager.Key.DOWN -> AutoInputKeys.DPAD_DOWN to "▼"
            RemoteControlManager.Key.CENTER -> AutoInputKeys.DPAD_CENTER to "●"
            else -> return false
        }
        if (!isDown) {
            // Consume the release only when its press went to Android Auto; the release is
            // synthesized there, so the projected UI never sees a key left down.
            if (!autoKeyPending) return false
            autoKeyPending = false
            return true
        }
        val session = activeSession
        if (session == null || !session.canSendKey()) {
            autoKeyPending = false
            // Miss escrito (regla 5): una pulsación que no llega a Android Auto no puede ser
            // silenciosa, o el rider lee el mando muerto; la acción normal atiende la tecla.
            KoveLog.add("manillar", "mando: $word sin sesión autónoma: la atiende la acción normal")
            return false
        }
        autoKeyPending = true
        KoveLog.add("manillar", "mando: $word → Android Auto (keycode $keycode)")
        // Press y release viajan los dos por auto-key: el callback del QXS-001 llega en el hilo
        // principal y el press síncrono lanzó NetworkOnMainThreadException (campo 13:42:50) -- la
        // tecla nunca llegó al socket. El release solo se programa si el press salió.
        keyWriter.execute {
            if (writeKey(session, keycode, true, SystemClock.elapsedRealtime())) {
                keyWriter.schedule(
                    { writeKey(session, keycode, false, SystemClock.elapsedRealtime()) },
                    RELEASE_DELAY_MILLIS,
                    TimeUnit.MILLISECONDS,
                )
            }
        }
        return true
    }

    /**
     * Escribe un evento de tecla y nombra el fallo en el log: un socket muerto entre la
     * puerta [canSendKey] y la escritura no puede matar el hilo escritor en silencio -- la
     * puerta de re-dial reporta la sesión perdida. Devuelve si el evento salió de verdad: un
     * press que no llegó no programa su release sintetizado, para que el servidor nunca vea un
     * key-up sin key-down (el release huérfano de la sesión de las 13:20).
     */
    private fun writeKey(session: AutoStandaloneSession, keycode: Int, down: Boolean, timestampMillis: Long): Boolean {
        val edge = if (down) "press" else "release"
        try {
            // sendKey devuelve true solo si los bytes salieron al socket; false si la sesión ya
            // estaba cerrada; y lanza si el socket murió entre la puerta canSendKey y la escritura.
            // Las tres líneas dicen, sin ambigüedad, si la tecla llegó al servidor o no. La clase
            // de la excepción viaja con el mensaje: en campo el mensaje llegó `null` y la línea
            // no dijo qué mató el socket.
            if (session.sendKey(keycode, down, timestampMillis)) {
                KoveLog.add("manillar", "la tecla $keycode ($edge) salió al socket del servidor")
                return true
            }
            KoveLog.add("manillar", "la tecla $keycode ($edge) no se envió: la sesión ya estaba cerrada")
        } catch (e: Exception) {
            KoveLog.add("manillar", "la tecla $keycode ($edge) no llegó al servidor (socket cerrado): ${e.javaClass.simpleName}: ${e.message}")
        }
        return false
    }

    /**
     * Banco del diagnóstico del mando (2026-12-07): un toque en coordenadas del frame
     * decodificado. Campo 16:27 con la preview en el teléfono: las DPAD (19/20) salen al
     * socket y la UI proyectada NO cambia, así que esta puerta prueba el camino táctil del
     * mismo InputReport (campo 3). Un toque es DOWN y un UP sintetizado al mismo retardo
     * que el release de una tecla. Hit y miss se nombran en el log (regla 5).
     */
    override fun touch(x: Int, y: Int): Boolean {
        val session = activeSession
        if (session == null || !session.canSendKey()) {
            KoveLog.add("android-auto", "banco: toque ($x,$y) sin sesión autónoma activa")
            return false
        }
        KoveLog.add("android-auto", "banco: toque ($x,$y) → Android Auto (DOWN)")
        keyWriter.execute {
            if (session.sendTouch(x, y, AutoInputKeys.TOUCH_DOWN, SystemClock.elapsedRealtime())) {
                keyWriter.schedule(
                    { session.sendTouch(x, y, AutoInputKeys.TOUCH_UP, SystemClock.elapsedRealtime()) },
                    RELEASE_DELAY_MILLIS,
                    TimeUnit.MILLISECONDS,
                )
            }
        }
        return true
    }

    /**
     * Banco del diagnóstico del mando (2026-12-07): una tecla con `disp_channel_id`
     * variable. La tecla del mando real (campo 2 a 0) la inyecta gearhead en el display
     * 0 y el contenido no la ve; esta puerta prueba si otro canal la enruta al display
     * virtual del contenido. Mismo par DOWN+UP sintetizado y hit/miss en el log.
     */
    override fun key(keycode: Int, dispChannelId: Int): Boolean {
        val session = activeSession
        if (session == null || !session.canSendKey()) {
            KoveLog.add("android-auto", "banco: tecla $keycode ch=$dispChannelId sin sesión autónoma activa")
            return false
        }
        KoveLog.add("android-auto", "banco: tecla $keycode ch=$dispChannelId → Android Auto (DOWN)")
        keyWriter.execute {
            if (session.sendKey(keycode, true, SystemClock.elapsedRealtime(), dispChannelId)) {
                keyWriter.schedule(
                    { session.sendKey(keycode, false, SystemClock.elapsedRealtime(), dispChannelId) },
                    RELEASE_DELAY_MILLIS,
                    TimeUnit.MILLISECONDS,
                )
            }
        }
        return true
    }

    private fun run() {
        var codec: MediaCodec? = null
        try {
            val context = sslContext()
            if (context == null) {
                // La puerta ya filtro el alias; un null aquí es acceso revocado o clave ausente
                // (`standaloneAutoSslContext` escribió la razón en el log).
                fail("la identidad de KeyChain no está disponible; revisa Ajustes → Android Auto")
                return
            }
            val s = Socket()
            socket = s
            if (!running.get()) return
            s.connect(InetSocketAddress("127.0.0.1", 5277), 5_000)
            // 15 s de silencio del servidor caen la sesión: el mismo watchdog que la otra ruta.
            s.soTimeout = 15_000
            synchronized(lock) {
                if (!running.get()) return
                state = "connected"
            }
            KoveLog.add(
                "android-auto",
                "sesión autónoma conectada al servidor de unidad principal (127.0.0.1:5277); " +
                    "sin autenticar el servidor, sensores simulados, audio anunciado y no reproducido, " +
                    "mando del manillar activo (teclas Android al canal de entrada)",
            )
            val decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec = decoder
            // The decoder is configured from the SPS the server actually sends, not from a
            // hardcoded size: the first access unit the parser emits carries SPS+PPS, and its
            // picture size (portrait or landscape, whatever the head-unit picks) is the one the
            // decoder is configured for. An unreadable SPS drops the session to the map card.
            var configured = false
            // El parser del flujo H.264 vive una vez por sesión: los mensajes de vídeo llegan
            // troceados y la unidad de acceso se reensambla entre ellos.
            val parser = H264AccessUnits()
            val bufferInfo = MediaCodec.BufferInfo()
            var lastPicture = SystemClock.elapsedRealtime()
            var lastPublished = 0L
            var frames = 0L
            // Sondas de la sesión larga (2026-12-06): el decoder se configura una sola vez con el
            // primer SPS; si el servidor cambia de flujo a mitad de sesión (otro SPS), esto lo dice.
            // Y las estadísticas periódicas dicen si el vídeo sigue llegando mientras la TFT muestra
            // el splash.
            var units = 0L
            var lastStats = SystemClock.elapsedRealtime()
            var lastSps: ByteArray? = null

            fun drain() {
                while (running.get()) {
                    val index = decoder.dequeueOutputBuffer(bufferInfo, 0)
                    if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return
                    if (index < 0) continue
                    try {
                        val now = SystemClock.elapsedRealtime()
                        val image = if (now - lastPublished >= 500) decoder.getOutputImage(index) else null
                        if (image != null) {
                            val bitmap: Bitmap = image.use { androidAutoImageToBitmap(it) }
                            synchronized(lock) {
                                if (!running.get()) {
                                    bitmap.recycle()
                                    return
                                }
                                frames++
                                latestFrame = AutoVideoFrame(bitmap, frames)
                                // El tap del teléfono se lleva su propia copia de la referencia:
                                // la activity lo pinta aunque el pintado no lo consume (mesa sin TFT).
                                AutoPreviewTap.frame = latestFrame
                                state = "decoding"
                            }
                            lastPicture = SystemClock.elapsedRealtime()
                            lastPublished = lastPicture
                            if (now - lastStats >= 10_000) {
                                lastStats = now
                                val ping = activeSession
                                KoveLog.add(
                                    "android-auto",
                                    "vídeo: $units unidades recibidas, $frames frames publicados" +
                                        (ping?.let { " · pings ${it.pingsSent} · pongs ${it.pongsReceived}" } ?: ""),
                                )
                            }
                            if (frames == 1L) {
                                KoveLog.add("android-auto", "primer frame decodificado (${bitmap.width}x${bitmap.height})")
                            }
                        }
                    } finally {
                        decoder.releaseOutputBuffer(index, false)
                    }
                }
            }
            fun queue(h264: ByteArray) {
                units++
                if (!configured) {
                    val spsNal = parser.sps()
                    if (spsNal != null) {
                        // Diagnostic: the raw SPS the server sends, so a wrong size read can be
                        // checked against the real bytes instead of guessed.
                        val hex = spsNal.take(32).joinToString(" ") { "%02x".format(it) }
                        KoveLog.add("android-auto", "SPS del servidor (${spsNal.size} bytes): $hex")
                    }
                    // The parser keeps the 1-byte NAL header (67 for an SPS); dimensions() reads
                    // the RBSP that follows it, so the header byte is dropped here.
                    val dims = spsNal?.drop(1)?.toByteArray()?.let { H264Sps.dimensions(it) }
                    if (dims == null) {
                        throw IllegalStateException("el SPS del servidor no se pudo leer; vuelve el mapa")
                    }
                    val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, dims[0], dims[1])
                    format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                    decoder.configure(format, null, null, 0)
                    decoder.start()
                    configured = true
                    lastSps = spsNal
                    KoveLog.add("android-auto", "decoder configurado con el SPS del servidor (${dims[0]}x${dims[1]})")
                } else {
                    val sps = parser.sps()
                    if (sps != null && !sps.contentEquals(lastSps)) {
                        lastSps = sps
                        val dims = sps.drop(1).toByteArray().let { H264Sps.dimensions(it) }
                        val size = dims?.let { " ${it[0]}x${it[1]}" } ?: ""
                        KoveLog.add("android-auto", "SPS nuevo a mitad de sesión (${sps.size} bytes:$size); el decoder sigue configurado")
                    }
                }
                while (running.get()) {
                    drain()
                    check(SystemClock.elapsedRealtime() - lastPicture < 15_000) { "15 s sin imagen" }
                    val index = decoder.dequeueInputBuffer(10_000)
                    if (index < 0) continue
                    val input = checkNotNull(decoder.getInputBuffer(index))
                    input.clear()
                    check(h264.size <= input.remaining()) { "unidad H.264 mayor que el buffer del decoder" }
                    input.put(h264)
                    decoder.queueInputBuffer(index, 0, h264.size, SystemClock.elapsedRealtimeNanos() / 1000, 0)
                    return
                }
            }

            val session = AutoStandaloneSession(
                s.getInputStream(),
                s.getOutputStream(),
                context,
                AutoCapabilities.standalone(),
                sensorValue = { AutoProtoEncoder.number(1, 0) },
                onVideo = { bytes -> parser.feed(bytes, bytes.size, ::queue) },
            )
            activeSession = session
            // El deadline es inalcanzable a propósito: la sesión termina por EOF del servidor o
            // por el watchdog del socket; el bucle de lectura no se corta desde aquí.
            val messages = session.run(System.currentTimeMillis() + 3_600_000L)
            if (running.get()) {
                KoveLog.add("android-auto", "el servidor cerró la sesión autónoma tras $messages mensajes de vídeo")
                fail("el servidor cerró la sesión")
            }
        } catch (e: SocketTimeoutException) {
            fail("15 s sin datos del servidor de unidad principal")
        } catch (e: Exception) {
            fail("${e.javaClass.simpleName}: ${e.message}")
        } finally {
            try {
                socket?.close()
            } catch (e: java.io.IOException) {
                KoveLog.add("android-auto", "no se pudo cerrar el socket: ${e.message}")
            }
            socket = null
            activeSession = null
            if (codec != null) {
                try {
                    codec.release()
                } catch (e: IllegalStateException) {
                    KoveLog.add("android-auto", "no se pudo liberar el decoder: ${e.message}")
                }
            }
        }
    }

    companion object {
        /**
         * How long the synthesized release waits after the press. The Kove remote reports
         * the press only; the release keeps Android Auto from seeing the key held and
         * repeating it. A rapid double press can interleave (down, down, up, up) -- the
         * experimental remote's known edge, documented in docs/android-auto.md.
         */
        private const val RELEASE_DELAY_MILLIS = 80L
    }

    private fun fail(reason: String) {
        synchronized(lock) {
            if (!running.get()) return
            lastError = reason
            latestFrame = null
            state = "failed"
            KoveLog.add("android-auto", "sesión autónoma no disponible: $reason; vuelve el mapa")
        }
    }
}