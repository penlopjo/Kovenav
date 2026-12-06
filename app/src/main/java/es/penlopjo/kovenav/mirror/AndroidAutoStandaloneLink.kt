package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.kove.HandlebarKey
import es.penlopjo.kovenav.kove.HandlebarKeyManager
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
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

    override fun start() {
        check(running.compareAndSet(false, true))
        HandlebarKeyManager.addListener(handlebarListener)
        state = "dialing"
        Thread({ run() }, "android-auto-standalone").apply { isDaemon = true; start() }
    }

    override fun stop() {
        HandlebarKeyManager.removeListener(handlebarListener)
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
        if (session == null || !session.sendKey(keycode, true, SystemClock.elapsedRealtime())) {
            KoveLog.add("manillar", "tecla $word sin sesión autónoma: la atiende el mapa")
            return
        }
        KoveLog.add("manillar", "mando: $word → Android Auto (keycode $keycode)")
        Handler(Looper.getMainLooper()).postDelayed({
            session.sendKey(keycode, false, SystemClock.elapsedRealtime())
        }, RELEASE_DELAY_MILLIS)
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
                                state = "decoding"
                            }
                            lastPicture = SystemClock.elapsedRealtime()
                            lastPublished = lastPicture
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
                if (!configured) {
                    val dims = parser.sps()?.let { H264Sps.dimensions(it) }
                    if (dims == null) {
                        throw IllegalStateException("el SPS del servidor no se pudo leer; vuelve el mapa")
                    }
                    val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, dims[0], dims[1])
                    format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                    decoder.configure(format, null, null, 0)
                    decoder.start()
                    configured = true
                    KoveLog.add("android-auto", "decoder configurado con el SPS del servidor (${dims[0]}x${dims[1]})")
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