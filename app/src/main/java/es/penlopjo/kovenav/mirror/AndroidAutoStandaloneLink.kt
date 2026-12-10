package es.penlopjo.kovenav.mirror

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RemoteCursor
import es.penlopjo.kovenav.kove.HandlebarKey
import es.penlopjo.kovenav.kove.HandlebarKeyManager
import es.penlopjo.kovenav.kove.RemoteControlManager
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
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
    private val pendingRemoteFrameAt = AtomicLong(0)
    private val lock = Any()

    /**
     * The handlebar door: registered while the option is on ([start]) and removed when it
     * goes off ([stop]). The key acts on Android Auto **and** on the map owner (the
     * established listener pattern -- [es.penlopjo.kovenav.nav.NavCoordinator] does the
     * same for the voice mute); the map action is hidden behind the video while it paints.
     */
    private val handlebarListener: (HandlebarKey) -> Unit = { key -> onHandlebarKey(key) }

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
        RemoteCursor.active = false
        HandlebarKeyManager.addListener(handlebarListener)
        // The QXS-001 remote controls projected focus only while a frame is available.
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
        synchronized(lock) {
            running.set(false)
            state = "off"
            latestFrame = null
            pendingRemoteFrameAt.set(0)
            RemoteCursor.setAvailable(false)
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

    /** QXS rotary experiment: left/right select the next focus target, centre activates it. */
    private fun onAutoRemoteKey(key: RemoteControlManager.Key, isDown: Boolean): Boolean {
        if (!RemoteCursor.available) return false
        val action = autoRemoteAction(key)
        if (action == AutoRemoteAction.VOLUME) return false
        if (action == AutoRemoteAction.OTHER) return false
        val session = activeSession
        if (session == null || !session.canSendKey()) {
            if (isDown) KoveLog.add("mando", "Android Auto sin sesión: control no disponible")
            return true
        }
        if (action == AutoRemoteAction.SELECT) {
            // ● corto selecciona, ● retenido (>= LONG_MS) es BACK y ● muy retenido (HOME_MS) lleva el
            // foco al pie (DPAD_DOWN): desde Waze es la única vía al menú general. El HOME de AA
            // (tecla 3) dejó el contenido en negro (banco 20:46). Todo se decide al soltar salvo el
            // muy largo, que sale con el timer. El doble ● no llega a la app (banco 20:01).
            if (isDown) {
                if (pendingSelect == null && !selectLongFired) {
                    selectDownAt = SystemClock.elapsedRealtime()
                    pendingSelect = keyWriter.schedule({
                        selectLongFired = true
                        pendingSelect = null
                        KoveLog.add("mando", "● muy largo: foco al pie de Android Auto")
                        sendRemoteKey(session, AutoInputKeys.DPAD_DOWN)
                    }, HOME_MS, TimeUnit.MILLISECONDS)
                }
            } else {
                val pending = pendingSelect
                pendingSelect = null
                pending?.cancel(false)
                if (selectLongFired) {
                    selectLongFired = false
                } else if (pending != null) {
                    if (SystemClock.elapsedRealtime() - selectDownAt >= RemoteControlManager.LONG_MS) {
                        KoveLog.add("mando", "● largo: atrás en Android Auto")
                        sendRemoteKey(session, AutoInputKeys.BACK)
                    } else {
                        KoveLog.add("mando", "● selecciona en Android Auto")
                        sendRemoteKey(session, AutoInputKeys.DPAD_CENTER)
                    }
                }
            }
            return true
        }
        if (!isDown) return true
        run {
            val delta = if (action == AutoRemoteAction.PREVIOUS) -1 else 1
            val requestedAt = SystemClock.elapsedRealtime()
            KoveLog.add("mando", "${if (delta < 0) "◀" else "▶"} mueve la selección de Android Auto")
            keyWriter.execute {
                try {
                    if (session.sendRotary(delta, SystemClock.elapsedRealtime())) {
                        val sentAt = SystemClock.elapsedRealtime()
                        pendingRemoteFrameAt.set(sentAt)
                        KoveLog.add("mando", "selección Android Auto enviada en ${sentAt - requestedAt} ms")
                    } else {
                        KoveLog.add("mando", "selección Android Auto no enviada: sesión cerrada")
                    }
                } catch (e: Exception) {
                    KoveLog.add("mando", "selección Android Auto no enviada: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
        }
        return true
    }

    @Volatile private var pendingSelect: java.util.concurrent.ScheduledFuture<*>? = null
    @Volatile private var selectLongFired = false
    @Volatile private var selectDownAt = 0L

    /** Press now, release after [RELEASE_DELAY_MILLIS]; runs on the key writer thread. */
    private fun sendRemoteKey(session: AutoStandaloneSession, keycode: Int) {
        keyWriter.execute {
            if (writeKey(session, keycode, true, SystemClock.elapsedRealtime())) {
                pendingRemoteFrameAt.set(SystemClock.elapsedRealtime())
                keyWriter.schedule(
                    { writeKey(session, keycode, false, SystemClock.elapsedRealtime()) },
                    RELEASE_DELAY_MILLIS, TimeUnit.MILLISECONDS,
                )
                keyWriter.schedule(
                    {
                        if (session.sendVideoFocus()) KoveLog.add("android-auto", "foco de vídeo reenviado tras la tecla $keycode")
                    },
                    400L, TimeUnit.MILLISECONDS,
                )
            }
        }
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
     * Swipe (banco 2026-12-07, patrón de selección de listas): el dedo toca en (x, y1),
     * desliza en [SWIPE_STEPS] pasos hasta (x, y2) y se levanta. El contenido lo recibe
     * como un gesto de dedo: la lista se desplaza, el mapa se panea. El proto tiene
     * `PointerAction.MOVE=2`; la app solo mandaba DOWN/UP hasta esta puerta.
     */
    fun swipe(x: Int, y1: Int, y2: Int): Boolean {
        val session = activeSession
        if (session == null || !session.canSendKey()) {
            KoveLog.add("android-auto", "banco: swipe ($x,$y1→$y2) sin sesión autónoma activa")
            return false
        }
        KoveLog.add("android-auto", "banco: swipe ($x,$y1→$y2) → Android Auto")
        keyWriter.execute {
            if (!session.sendTouch(x, y1, AutoInputKeys.TOUCH_DOWN, SystemClock.elapsedRealtime())) {
                return@execute
            }
            for (i in 1..SWIPE_STEPS) {
                val y = y1 + (y2 - y1) * i / SWIPE_STEPS
                keyWriter.schedule(
                    { session.sendTouch(x, y, AutoInputKeys.TOUCH_MOVE, SystemClock.elapsedRealtime()) },
                    i * SWIPE_STEP_MILLIS,
                    TimeUnit.MILLISECONDS,
                )
            }
            keyWriter.schedule(
                { session.sendTouch(x, y2, AutoInputKeys.TOUCH_UP, SystemClock.elapsedRealtime()) },
                (SWIPE_STEPS + 1) * SWIPE_STEP_MILLIS,
                TimeUnit.MILLISECONDS,
            )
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
        var publisher: AutoFramePublisher? = null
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
            // Las teclas son tramas pequeñas: sin Nagle salen en el acto, no esperando al
            // ACK pendiente de la trama anterior (el lazo de respuesta del mando lo agradece).
            s.tcpNoDelay = true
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
            // Estado del watchdog compartido entre el hilo lector y el worker de cuadros:
            // el lector lo comprueba, el worker lo escribe al publicar cada frame.
            val lastPicture = AtomicLong(SystemClock.elapsedRealtime())
            val seenContent = AtomicBoolean(false)
            val blackSince = AtomicLong(0L)
            var frames = 0L
            var converted = 0L
            var convertMs = 0L
            // Sondas de la sesión larga (2026-12-06): el decoder se configura una sola vez con el
            // primer SPS; si el servidor cambia de flujo a mitad de sesión (otro SPS), esto lo dice.
            // Y las estadísticas periódicas dicen si el vídeo sigue llegando mientras la TFT muestra
            // el splash.
            var units = 0L
            var lastStats = SystemClock.elapsedRealtime()
            var lastSps: ByteArray? = null
            // La publicación vive en el worker "auto-frame": el hilo lector sólo hace la copia
            // en bloque y libera el buffer del decoder (la conversión píxel a píxel retrasaba la
            // entrega de los frames siguientes y el ack de vídeo, banco 2026-12-07).
            val publisherLocal = AutoFramePublisher { bitmap, convertMillis ->
                converted++
                convertMs += convertMillis
                synchronized(lock) {
                    if (!running.get()) {
                        bitmap.recycle()
                        return@AutoFramePublisher
                    }
                    frames++
                    latestFrame = AutoVideoFrame(bitmap, frames)
                    // El tap del teléfono se lleva su propia copia de la referencia:
                    // la activity lo pinta aunque el pintado no lo consume (mesa sin TFT).
                    AutoPreviewTap.frame = latestFrame
                    state = "decoding"
                    RemoteCursor.setAvailable(true)
                }
                lastPicture.set(SystemClock.elapsedRealtime())
                if (androidAutoContentIsBlack(bitmap)) {
                    if (blackSince.get() == 0L) blackSince.set(lastPicture.get())
                } else {
                    seenContent.set(true)
                    blackSince.set(0L)
                }
                val sentAt = pendingRemoteFrameAt.getAndSet(0)
                if (sentAt != 0L) {
                    KoveLog.add("android-auto", "primer frame tras mando: ${lastPicture.get() - sentAt} ms desde envío")
                }
                if (lastPicture.get() - lastStats >= 10_000) {
                    lastStats = lastPicture.get()
                    val ping = activeSession
                    KoveLog.add(
                        "android-auto",
                        "vídeo: $units unidades recibidas, $frames frames publicados" +
                            " · conversión media ${if (converted > 0) convertMs / converted else 0} ms" +
                            (ping?.let { " · pings ${it.pingsSent} · pongs ${it.pongsReceived}" } ?: ""),
                    )
                }
                if (frames == 1L) {
                    KoveLog.add("android-auto", "primer frame decodificado (${bitmap.width}x${bitmap.height})")
                }
            }

            publisher = publisherLocal

            fun drain() {
                while (running.get()) {
                    val index = decoder.dequeueOutputBuffer(bufferInfo, 0)
                    if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return
                    if (index < 0) continue
                    try {
                        val image = decoder.getOutputImage(index)
                        if (image != null) {
                            image.use { publisherLocal.submit(androidAutoImageCopy(it)) }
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
                    // Un menú estático de AA para los frames mientras la sesión sigue atendiendo
                    // pings: una sesión sana no es un enlace muerto (campo 2026-12-08: entrar en el
                    // menú de AA la tumbaba con "15 s sin imagen"). Sólo se vuelve al mapa si no hay
                    // frame Y la sesión ya no puede atender; la muerte del socket la cierra su timeout.
                    val live = activeSession
                    val sessionRunable = live?.canSendKey() == true
                    check(sessionRunable || SystemClock.elapsedRealtime() - lastPicture.get() < 15_000) { "15 s sin imagen" }
                    // "Salir" del lanzador deja el contenido negro y el servidor abierto: sin señal de
                    // cierre, un negro sostenido tras haber visto contenido es la salida a KoveNav.
                    check(!seenContent.get() || blackSince.get() == 0L || SystemClock.elapsedRealtime() - blackSince.get() < BLACK_EXIT_MS) {
                        "$AUTO_RIDER_EXIT (contenido negro ${BLACK_EXIT_MS / 1000} s)"
                    }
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
            publisher?.shutdown()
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
        private const val HOME_MS = 1500L
        private const val BLACK_EXIT_MS = 3000L
        private const val SWIPE_STEP_MILLIS = 30L
        private const val SWIPE_STEPS = 8
    }

    private fun fail(reason: String) {
        synchronized(lock) {
            if (!running.get()) return
            lastError = reason
            latestFrame = null
            pendingRemoteFrameAt.set(0)
            state = "failed"
            RemoteCursor.setAvailable(false)
            KoveLog.add("android-auto", "sesión autónoma no disponible: $reason; vuelve el mapa")
        }
    }
}