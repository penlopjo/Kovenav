package es.penlopjo.kovenav.mirror

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.projection.MediaProjection
import es.penlopjo.kovenav.BuildConfig
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.os.SystemClock
import android.view.Surface
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapLayers
import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.TftBitFactor

/**
 * **Un códec, dos productores.** La superficie del encoder es siempre la panel de la Kove (600x1024):
 * el códec, el sumidero del socket de vídeo y el bucle de bombeo se montan **una vez**, y lo que cambia es
 * el productor que escribe la superficie:
 * - `espejo` (el teléfono encendido): la display virtual con `AUTO_MIRROR` del **aspect del teléfono**
 *   (`MirrorFrame.displayOf`, 600x1333 en el Xiaomi 1080x2400), y el productor de textura OES
 *   ([MirrorTextureProducer]) que la encaja en la panel por el viewport de la mesa.
 * - `pintado` (el teléfono dormido): la app compone su cuadro Kove y [GlFrameWriter] lo sube a la superficie.
 *
 * Lo que la tanda del 2026-11-24 midió fue el castigo de no hacerlo: `stop()` + `configure()` en cada cambio
 * de camino, el códec se paraba, el stream se cerraba y el decoder de la TFT perdía la sincronía (la lluvia
 * de parpadeos del bolsillo, `frames=0 bytes=0KB`). Con un solo códec el socket de vídeo **nunca** se
 * cierra al cambiar de camino, y el códec sólo se reconfigura cuando el **bitfactor** cambia
 * ([restartForBitFactor]), que es un cambio de capa en el pintado, no un cambio de camino.
 *
 * Los bits/píxel los da la mesa `core/TftBitFactor.kt`: el espejo paga fotografía (3) con cuadro clave cada
 * 1, el pintado paga por capa (2 en carretera) con clave cada 5. La SPS/PPS viaja con cada cuadro clave, así
 * que la Kove se recoloca en el próximo keyframe.
 */
class PresentationEncoder(
    private val context: Context,
    /** La panel de la Kove, la superficie del encoder: la resolución que el códec codifica siempre. */
    val width: Int,
    val height: Int,
    internal val dpi: Int,
    private val fps: Int,
    /** Bits per pixel of the encoder. Roads is 2 (the measured value that kept the bike wire happy
     *  with P-frames). A satellite/hybrid screen is a **photograph**, and the same bitrate makes a photo
     *  encode far coarser than the flat colours of a roads map: the rider reads the blocky smear on the
     *  bike screen, so satellite pays 3·w·h. Chosen by the layer, in [MirrorService.startMirror]. */
    private var bitFactor: Int = 2,
    /** El intervalo de cuadro clave del códec, en segundos (`KEY_I_FRAME_INTERVAL`): el pintado paga 5 y el
     *  espejo 1 ([TftBitFactor.keyframesOfPath]), porque una app ajena repinta su interfaz entera y el
     *  decoder tiene poder resincronarse en un cuadro. */
    private var keyframes: Int = 5,
    /** La medida del teléfono: la display del espejo se crea con su aspect. */
    private val phoneW: Int,
    private val phoneH: Int,
    private val sink: (ByteArray) -> Boolean,
) {
    /** The factor the encoder is configured with, read by the paint loop to decide the restart. */
    val currentBitFactor: Int get() = bitFactor
    val currentKeyframes: Int get() = keyframes
    private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    internal var virtualDisplay: VirtualDisplay? = null
    private var glWriter: GlFrameWriter? = null
    /** El productor del espejo: la superficie de la display virtual y el encaje a la panel. */
    internal var mirrorProducer: MirrorTextureProducer? = null
    /** **La marca de «el productor está vivo» es el productor, no la cadena `mode`**: las dos puertas del
     *  camino (`MirrorPathGate.mirrorDoorOpen` / `MirrorPathGate.paintStartAllowed`) miran el productor, y el
     *  servicio escribe `mode` antes de llamar a la puerta. La medción del 2026-11-28: el servicio fijó
     *  `mode = espejo` al arrancar (el móvil encendido), la puerta de `startEspejo` salió por la cadena, y el
     *  pintado nunca entró: `sin productor de textura · sin escritor GL`, `frames=0` en cada latido. */
    val mirrorPathAlive: Boolean get() = mirrorProducer != null
    val paintPathAlive: Boolean get() = glWriter != null
    /** Los cuadros que el productor del espejo lleva pintados: el latido lo lee para ver el congelador. */
    val mirrorFrames: Int get() = mirrorProducer?.framesMirrored ?: -1
    /** Los cuadros que la display del sistema puso en la superficie: la comparación con `mirrorFrames` dice
     *  si el productor se quedó bloqueado o si la pantalla está simplemente quieta. */
    val mirrorAvailable: Int get() = mirrorProducer?.framesAvailable ?: -1
    @Volatile private var loop: Thread? = null

    @Volatile private var streaming = false
    private var drops = 0

    // ─── phone-side lag, measured in the field log ─────────────────────────────
    // The rider's complaint is "the phone map moves, the TFT copies late", and the log cannot answer
    // it with `frames=` counters: the counters say the encoder runs at 30 fps, not when a frame left.
    // So the pump measures the two numbers the phone owns:
    //  - **publish → wire**: ms from a camera move published on the phone map to the first frame
    //    written after it (render + encode + the first write); this is where the app can win.
    //  - **write blocking**: ms the TCP write spends blocked. 5 KB per frame over the bike hotspot
    //    fills the socket buffer when the TFT is slow to read, and a blocked write stalls the pump
    //    (the encoder backs up and the fps drops) — the `Broken pipe` in the field log is the same
    //    socket dying under these writes.
    private var pubSeen = 0L
    private var latN = 0L
    private var latSum = 0L
    private var latMax = 0L
    private var writeN = 0L
    private var writeSum = 0L
    private var writeMax = 0L
    private var writeSlow = 0L

    /** The phone half of the lag, read **and reset** by the 5 s status line of [MirrorService]. */
    fun lagLine(): String {
        val la = if (latN == 0L) "sin publicación" else "${latSum / latN} ms (peor $latMax)"
        val ww = if (writeN == 0L) "sin escrituras" else "${writeSum / writeN} ms (peor $writeMax, " +
            "$writeSlow lentas)"
        latN = 0L; latSum = 0L; latMax = 0L
        writeN = 0L; writeSum = 0L; writeMax = 0L; writeSlow = 0L
        return "publicación→red $la · escritura TCP $ww"
    }

    var displayId: Int = -1
        internal set

    /** The virtual display object. A third-party app cannot launch an activity on
     *  a non-default display, so the window on it is a Presentation, and a
     *  Presentation needs this Display object (not the id). */
    internal var displayProp: android.view.Display? = null

    /** The virtual display object. A third-party app cannot launch an activity on
     *  a non-default display, so the window on it is a Presentation, and a
     *  Presentation needs this Display object (not the id). */
    val display: android.view.Display? get() = displayProp

    fun isRunning(): Boolean = streaming

    /** Configure the H.264 encoder and hand back its input surface. The surface is given to the
     *  virtual display in [start], and to the app's own GL writer in [startAppPaint]. */
    private fun configureEncoder(): Pair<MediaCodec, Surface> {
        val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
            )
            // `bitFactor`·w·h bits: at 30 fps, 2 bits is ~4.6 KB per frame. Measured on the bike with
            // the old 3·w·h and an I-frame every frame: **5.0 KB per frame, 150 KB/s**, i.e. a stream
            // of only keyframes the TFT decoder has to rebuild from scratch 30 times a second. With
            // P-frames the same picture costs ~2 KB, and the ticker forces a sync frame every second
            // ([MirrorService.ticker]), so the head unit can still lock onto the stream at any moment.
            // Satellite pays 3 bits/px: a photograph needs more bits for the same squares. The factor
            // arrives from [MirrorService], chosen by the layer the rider picked.
            setInteger(MediaFormat.KEY_BIT_RATE, width * height * bitFactor)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            // El intervalo de cuadro clave lo da la mesa por camino ([TftBitFactor.keyframesOfPath]): el
            // pintado paga 5 (el cable del hotspot aguantó 2 bits con P-frames, y el ticker de
            // [MirrorService] pide un sync cada segundo), y el espejo paga 1, porque el cuadro de una app
            // ajena cambia entero y el decoder tiene que poder resincronarse en un cuadro.
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, keyframes)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
            // MediaFormat reads these keys as long/float: with setInteger the MTK
            // encoder ignores them, so a static map produced no output at all
            // (the log showed `frames=0` while the TFT was streaming).
            setLong("repeat-previous-frame-after", 100_000L)
            setFloat("max-fps-to-encoder", fps.toFloat())
            setInteger(
                MediaFormat.KEY_PROFILE,
                MediaCodecInfo.CodecProfileLevel.AVCProfileHigh,
            )
            setInteger(
                MediaFormat.KEY_LEVEL,
                MediaCodecInfo.CodecProfileLevel.AVCLevel41,
            )
            setInteger(
                MediaFormat.KEY_BITRATE_MODE,
                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR,
            )
            // API 29+: the SPS/PPS header travels with every keyframe.
            setInteger(MediaFormat.KEY_PREPEND_HEADER_TO_SYNC_FRAMES, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MIME)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        return encoder to encoder.createInputSurface()
    }

    /** **El códec se monta una vez.** Lo que cambia entre los dos caminos es el **productor** de la
     *  superficie, no el códec: `stop()` + `configure()` en cada cambio de camino cerraba el stream que la
     *  Kove estaba decodificando (la lluvia de parpadeos del bolsillo, `frames=0 bytes=0KB`, medidos el
     *  2026-11-24). El bucle de bombeo y el sumidero del socket de vídeo son los mismos toda la sesión.
     *  Devuelve false si el códec no se configuró: la línea lo dice y el camino no arranca. */
    internal fun ensureCodec(): Boolean {
        if (streaming) return true
        return runCatching {
            val (enc, surf) = configureEncoder()
            codec = enc
            inputSurface = surf
            enc.start()
            streaming = true
            startPump()
            true
        }.getOrElse {
            streaming = false
            KoveLog.add(
                "TFT",
                "el códec no se configuró con $bitFactor bits/píxel y clave cada $keyframes s: " +
                    "${it.javaClass.simpleName}: ${it.message} · el stream no arranca",
            )
            false
        }

    }

    private fun startPump() {
        val thread = Thread(::pumpLoop, "kove-encoder").also { it.isDaemon = true }
        loop = thread
        thread.start()
    }

    /**
     * **El espejo de la pantalla del móvil** (`MediaProjection` + `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`), con el
     * productor de textura de la mesa. La display virtual **no** es la panel: es el **aspect del teléfono**
     * (`MirrorFrame.displayOf`, 600x1333 en el Xiaomi 1080x2400 del bolsillo), y el productor
     * [MirrorTextureProducer] es el que la encaja en la superficie del encoder (600x1024) por el viewport que
     * calcula `MirrorFrame.encajeOf`.
     *
     * Crear la display con la panel (600x1024, relación 0,586) es lo que el campo midió el 2026-11-28 como
     * «siempre es una pantalla recortada»: `AUTO_MIRROR` vuelca la pantalla del teléfono (relación 0,450) en
     * una display de aspect de panel, y el cuadro llega desproporcionado. Con la display del aspect del
     * teléfono el cuadro llega proporcional, y los dos modos de la mesa deciden el
     * viewport dentro de la franja no reservada de la TFT. El modo CENTER_CROP de kovemirror también crea
     * una display con el aspect del teléfono.
     *
     * El códec **no** se para: `ensureCodec` lo monta la primera vez, y cambiar de camino cambia el
     * productor. El espejo muere con la pantalla: al dormir el móvil el sistema deja de volcar contenido, y
     * la línea lo dice.
     */
    fun startScreenMirror(projection: MediaProjection): String? {
        if (mirrorProducer != null) return "productor del espejo ya montado"
        if (!ensureCodec()) return null
        // **El espejo paga su mesa** (3 bits/píxel, clave cada 1). Si el códec quedó con el factor del
        // pintado, se reconfigura **una vez, en la puerta del espejo**, y el productor se monta sobre la
        // superficie nueva. Lo que no se toca es el sumidero: la puerta del espejo no cierra el socket de vídeo.
        if (TftBitFactor.needsRestart(bitFactor, keyframes, TftBitFactor.MIRROR, TftBitFactor.MIRROR_KEYFRAMES)) {
            if (!reconfigureCodec(TftBitFactor.MIRROR, TftBitFactor.MIRROR_KEYFRAMES)) {
                return null
            }
        }
        val surf = inputSurface ?: run {
            KoveLog.add("espejo", "sin superficie de encoder: el espejo no arranca")
            return null
        }
        val (dw, dh) = MirrorFrame.displayOf(phoneW, phoneH)
        val prod = MirrorTextureProducer(surf, width, height, dw, dh)
        if (!prod.init()) {
            prod.release()
            KoveLog.add("espejo", "el productor de textura del espejo no abrió GL")
            return null
        }
        mirrorProducer = prod
        // **La flag que mantiene la display encendida cuando el móvil entra en idle.** Android pone en `OFF`
        // toda display (las virtuales incluidas), y eso es la pantalla negra con enlace vivo que el rider
        // lee. `VIRTUAL_DISPLAY_FLAG_SHOULD_DEFAULT_TO_ON_WHEN_IDLE` (AOSP `1 << 6`, Android 13) no está en
        // el SDK público, así que el valor se escribe como la constante AOSP y la reflexión es la
        // comprobación: si el teléfono expone el campo, los dos números tienen que coincidir, y el log los
        // escribe los dos.
        val idleOnFromSdk = runCatching {
            DisplayManager::class.java.getField("VIRTUAL_DISPLAY_FLAG_SHOULD_DEFAULT_TO_ON_WHEN_IDLE")
                .getInt(null)
        }.getOrDefault(0)
        val idleOn = 1 shl 6
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
            idleOn
        val vd = projection.createVirtualDisplay(
            "KoveNavMirror", dw, dh, dpi, flags, prod.vdSurface, null, null,
        ) ?: run {
            detachMirror()
            KoveLog.add("espejo", "la display del espejo no se creó (MediaProjection rechazó la superficie)")
            return null
        }
        virtualDisplay = vd
        displayId = vd.display.displayId
        displayProp = vd.display
        val pa = String.format(java.util.Locale.forLanguageTag("es"), "%.3f", phoneW.toFloat() / phoneH)
        val da = String.format(java.util.Locale.forLanguageTag("es"), "%.3f", dw.toFloat() / dh)
        KoveLog.add(
            "Mirror",
            "espejo de la pantalla del móvil (AUTO_MIRROR, sin ventana de la app) · display $displayId " +
                "$dw" + "x$dh@$dpi · teléfono $phoneW" + "x$phoneH (relación $pa), display $dw" + "x$dh (relación $da) · " +
                "el sistema escribe la display y el productor la encaja a $width" + "x$height · " +
                "${prod.statusLine()} · bits/píxel $bitFactor, clave cada $keyframes s · flag idle=$idleOn " +
                "(SDK dice $idleOnFromSdk)",
        )
        return "espejo de la pantalla del móvil · display $displayId $dw" + "x$dh"
    }

    /** Suelta la display del espejo y su productor. **El códec y el socket de vídeo quedan vivos**: soltar el
     *  productor es dejar de escribir la superficie. La display se suelta porque el token de
     *  `MediaProjection` sólo crea una display, y `releaseProjection()` es el paso que la mata. */
    fun detachMirror() {
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        displayProp = null
        displayId = -1
        runCatching { mirrorProducer?.release() }
        mirrorProducer = null
    }

    /** Suelta el productor del pintado (el escritor GL) **sin tocar el códec ni la superficie**: la superficie
     *  del códec sigue viva y la próxima vez que el pintado entra, [GlFrameWriter] se monta sobre la misma
     *  superficie. El codificador emite cuadros del keyframe que el ticker pide cada segundo, así que soltar el
     *  escritor no corta el socket. */
    fun detachPaint() {
        runCatching { glWriter?.release() }
        glWriter = null
    }

    /**
     * **The encoder fed by the app, with no display.** The bench measured what a virtual display is on
     * this phone: `screencap` of `KoveNavTft` is 100 % black pixels from the moment the phone screen
     * goes off, and `lockCanvas` on the encoder input surface returns `null` — the surface is the
     * compositor's, and the compositor paints only while the phone screen is on. So the mirror dies in
     * the pocket, exactly as the rider reports, with the service, the sockets, the BLE and the encoder
     * all alive.
     *
     * EGL on the encoder input surface is the way out: the app draws the frame (the map image, the
     * tiles, the ring, the panels, the bike band) into a [Bitmap], uploads it as a texture, and the
     * encoder encodes **what the app painted**, not what the phone screen shows. MudNav-like apps work
     * this way, and the rider is right that the phone can be in the pocket.
     *
     * No display, so no `Display#state` to report: the truth of this mode is the GL counter
     * (`frames GL` in [GlFrameWriter.statusLine]), because the picture has no display to be black on.
     */
    fun startAppPaint() {
        if (glWriter != null) return
        if (!ensureCodec()) return
        val surf = inputSurface ?: return
        val w = GlFrameWriter(surf, width, height)
        w.init()
        if (w.lastError.isNotEmpty()) { w.release(); return }
        glWriter = w
        KoveLog.add(
            "Mirror",
            "productor de pintado montado (el cuadro lo compone la app, sin display) · ${w.statusLine()} · " +
                "bits/píxel $bitFactor, clave cada $keyframes s, bitrate ${width * height * bitFactor} · " +
                "el códec y el socket no se tocaron: cambiar de productor no es cambiar el códec",
        )
    }

    /**
     * Reconfigure the encoder with the bits per pixel of the layer the rider just picked, **in the paint
     * path only**. The factor is read when the codec is configured, so a layer change alone gives the
     * rider the tiles of the new layer and the bitrate of the old one: a photograph at 2 bits/px encodes
     * blocky on the bike screen, and a roads map at 3 bits/px spends 1.5× the wire of the hotspot.
     *
     * Awake, the encoder surface is the virtual display's, so the factor cannot be changed without
     * recreating the display: the mirror keeps the factor it started with, and the paint path is the one
     * the app owns ([startAppPaint]), where the restart is a codec stop + configure + a new GL writer on
     * the new surface. The pump loop is untouched (the sink is the same socket), and the head unit
     * re-locks on the new stream with the next sync frame.
     *
     * Called from the paint loop, on the thread that paints, so no frame is being painted while the codec
     * is reconfigured. A failed configure stops the paint path (the Kove keeps the last picture) and the
     * log says the reason, not a crash.
     */
    /** **Reconfigurar el códec sin cerrar el socket.** El códec se para, se suelta la superficie y se
     *  reconfigura con la mesa nueva; el bucle de bombeo se detiene y arranca unido al códec nuevo (el hilo
     *  viejo quedó unido al códec viejo), y el sumidero (el socket de vídeo de la Kove) **no se toca**: la
     *  cabeza se recoloca con el próximo keyframe, porque la SPS/PPS viaja con cada cuadro clave.
     *  El productor que estaba montado se suelta, porque su superficie es la superficie vieja.
     *  `restartForBitFactor` lo llama en el pintado, y `startScreenMirror` en la puerta del espejo. */
    internal fun reconfigureCodec(newFactor: Int, newKeyframes: Int): Boolean {
        val hadPaint = glWriter != null
        bitFactor = newFactor
        keyframes = newKeyframes
        runCatching {
            streaming = false
            loop?.interrupt()
            loop = null
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { glWriter?.release() }
            glWriter = null
            runCatching { inputSurface?.release() }
            inputSurface = null
            val (enc, surf) = configureEncoder()
            codec = enc
            inputSurface = surf
            enc.start()
            streaming = true
            startPump()
            // El pintado vuelve sobre la superficie nueva; el espejo monta su productor después, en la
            // puerta del espejo.
            if (hadPaint) {
                val w = GlFrameWriter(surf, width, height)
                w.init()
                glWriter = w
            }
            KoveLog.add(
                "TFT",
                "el códec se reconfigura con $newFactor bits/píxel y clave cada $newKeyframes s " +
                    "(capa ${MapLayers.tileLyrs(KoveState.mapType.value)}) · bitrate ${width * height * newFactor} " +
                    "· la Kove se recoloca con el próximo sync · el socket de vídeo no se cerró",
            )
        }.onFailure { e ->
            streaming = false
            KoveLog.add(
                "TFT",
                "el códec no se reconfiguró con $newFactor bits/píxel: ${e.javaClass.simpleName}: ${e.message} " +
                    "· el stream se detiene, la Kove guarda el último cuadro",
            )
        }
        return streaming
    }

    fun restartForBitFactor(newFactor: Int, newKeyframes: Int = keyframes) {
        // La mesa tiene dos columnas (bits y clave), y el reinicio se mira contra **las dos**: la medción del
        // 2026-11-28 salió `el códec se reconfigura con 2 bits/píxel y clave cada 1 s`, porque la clave del
        // pintado (5) no entró en la comparación y se quedó con la clave del espejo (1).
        if (bitFactor == newFactor && keyframes == newKeyframes) return
        if (!streaming || glWriter == null) {
            // No stream: the next start configures with the new factor, so no codec to restart.
            bitFactor = newFactor
            keyframes = newKeyframes
            return
        }
        // El pintado es el camino que la app posee: el factor manda, y el escritor GL se monta sobre la
        // superficie nueva. `reconfigureCodec` es la única puerta que para el códec, y el socket no se cierra.
        reconfigureCodec(newFactor, newKeyframes)
    }

    /** One frame the app composed, straight to the encoder. */
    fun paintFrame(bmp: Bitmap) {
        glWriter?.paint(bmp)
        // The bench dump (debug builds only): the frame the app painted, on the phone's files, so
        // `tools/png-probe.py` can measure the bands **while the phone is asleep**. The display capture
        // was the tool that proved black content, and this mode has no display, so the app's own bitmap
        // is the picture to measure. Every 300 encoder frames = one PNG every ~30 s: no field cost.
        if (BuildConfig.DEBUG && KoveState.frames.value % 300L == 0L) {
            runCatching {
                val f = java.io.File(context.getExternalFilesDir(null), "tft_paint_debug.png")
                java.io.FileOutputStream(f.absolutePath).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                val pm = context.getSystemService(android.os.PowerManager::class.java)
                KoveLog.add(
                    "TFT",
                    "frame pintado volcado (debug) en ${f.name} · frames=${KoveState.frames.value} · " +
                        "pantalla del móvil ${if (pm.isInteractive) "ENCENDIDA" else "APAGADA"}",
                )
            }.onFailure { e -> KoveLog.add("TFT", "el volcado del frame pintado falló: ${e.message}") }
        }
    }

    /** Los dos productores, para la carta de estado y el log: el del espejo (textura OES de la display) y el
     *  del pintado (bitmap de la app). La línea dice cual de los dos está montado, y el campo lee el cuadro que
     *  la Kove está recibiendo. */
    fun glStatus(): String =
        (mirrorProducer?.statusLine() ?: "sin productor de textura") + " · " +
            (glWriter?.statusLine() ?: "sin escritor GL")

    /** La superficie y el códec, para el sondeo de la mesa (la firma vive en `PresentationEncoderProbes.kt`). */
    internal fun probeSurface(): Surface? = inputSurface
    internal fun probeCodec(): MediaCodec? = codec

    /** **El estado medido de la display virtual**, en las palabras del rider. La tanda del 2026-11-28 midió la
     *  línea culpando al móvil (`pantalla TFT OFF (el móvil la durmió)`) con el teléfono **despierto** y
     *  `ENCENDIDA`: la display virtual del espejo estaba en OFF, y eso es lo que la línea tiene que decir, con
     *  el id y el tamaño de la display, porque `Display#state` es la única fuente del estado de la pantalla de
     *  la Kove. Sin display (el pintado no tiene display), la línea dice que el estado es el contador del
     *  productor, no una pantalla dormida. */
    fun displayStateLine(): String {
        val d = displayProp ?: return "sin display (el pintado pinta su cuadro, no hay pantalla que dormir)"
        val s = if (android.os.Build.VERSION.SDK_INT >= 33) d.state else -1
        // **Los números son los de `android.view.Display`, y no son obvios:** `STATE_ON = 2`, `STATE_OFF = 1`,
        // `DOZE = 3`, `DOZE_SUSPEND = 4`, `VR = 5`, `ON_SUSPEND = 6`, `VDIM = 7` (constante escondida).
        // La mesa lo midió el 2026-11-28: la display virtual estaba `state ON` en `dumpsys display` y la línea
        // escribía `pantalla TFT OFF (la display virtual está dormida)`, porque el `when` había puesto 1 como ON
        // y 2 como OFF. Se escribe con las constantes, y `javap -constants` es la comprobación.
        return "display $displayId ${d.width}x${d.height} · pantalla TFT " + when (s) {
            android.view.Display.STATE_ON, android.view.Display.STATE_ON_SUSPEND ->
                "ON (pinta)"
            android.view.Display.STATE_OFF ->
                "OFF (la display virtual está dormida: la TFT queda negra con el enlace vivo)"
            android.view.Display.STATE_DOZE, android.view.Display.STATE_DOZE_SUSPEND ->
                "DOZE (media luz: casi nunca pinta)"
            android.view.Display.STATE_VR -> "VR"
            7 -> "DIM"
            else -> "state=$s"
        }
    }

    /** Force a keyframe so the TFT decoder can lock onto the stream. */
    fun requestSyncFrame() {
        val c = codec ?: return
        val params = Bundle().apply {
            putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0)
        }
        try {
            c.setParameters(params)
        } catch (_: Exception) {}
    }

    private fun pumpLoop() {
        val c = codec ?: return
        val info = MediaCodec.BufferInfo()
        try {
        while (streaming && loop === Thread.currentThread()) {
            val index = c.dequeueOutputBuffer(info, 10_000L)
            if (index >= 0) {
                val buffer = c.getOutputBuffer(index)
                val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                if (buffer != null && info.size > 0 && !isConfig) {
                    val data = ByteArray(info.size)
                    buffer.position(info.offset)
                    buffer.get(data)
                    val t0 = SystemClock.elapsedRealtime()
                    val sent = sink(data)
                    val t1 = SystemClock.elapsedRealtime()
                    val w = t1 - t0
                    writeN += 1
                    writeSum += w
                    if (w > writeMax) writeMax = w
                    if (w > 30L) writeSlow += 1
                    if (sent) {
                        // A camera move published on the phone reaches the TFT in the first frame written
                        // after it; the publish time is the stamp of [CameraMirror].
                        val pub = CameraMirror.lastPublishAt
                        if (pub > pubSeen) {
                            pubSeen = pub
                            val lat = t1 - pub
                            latN += 1
                            latSum += lat
                            if (lat > latMax) latMax = lat
                        }
                    } else {
                        // The TFT has not opened the video port yet: dropping the
                        // frame keeps the encoder alive, so the stream starts the
                        // moment the TFT connects. Breaking here killed the encoder
                        // forever (`video sink closed, encoder stopped` in the log),
                        // and the TFT stayed on "connecting".
                        drops++
                        if (drops % 300 == 0) {
                            KoveLog.add(
                                "Mirror",
                                "$drops frames descartados: la TFT no tiene abierto el puerto de vídeo",
                            )
                        }
                    }
                    KoveState.frames.value += 1
                    // Field diagnosis: frames only reach the TFT when the video port
                    // is open, so every 300 frames (~10 s) the log shows the counter
                    // and whether the TFT is connected.
                    if (KoveState.frames.value % 300L == 0L) {
                        KoveLog.add(
                            "Mirror",
                            "frames=${KoveState.frames.value} bytes=${KoveState.bytesSent.value} " +
                                "video=${KoveState.videoConnected.value} " +
                                "control=${KoveState.controlConnected.value}",
                        )
                    }
                }
                c.releaseOutputBuffer(index, false)
            }
        }
        } catch (e: Exception) {
            // `stop()` interrupts this thread while it is blocked in
            // dequeueOutputBuffer: MediaCodec cancels the pending request and
            // throws IllegalStateException. Uncaught, that killed the whole
            // process (FATAL EXCEPTION: kove-encoder), so tapping
            // "Desconectar" closed the app.
            KoveLog.add("Mirror: el bombeo del códec murió: ${e.javaClass.simpleName}: ${e.message}")
        }
        if (loop === Thread.currentThread()) streaming = false
    }

    fun stop() {
        streaming = false
        loop?.interrupt()
        loop = null
        try { codec?.stop() } catch (_: Exception) {}
        try { codec?.release() } catch (_: Exception) {}
        codec = null
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        displayProp = null
        // El productor del espejo suelta su EGL y su SurfaceTexture; el pintado suelta el escritor GL. Los dos
        // se sueltan antes de soltar la superficie del códec, porque la superficie es la que el códec libera.
        try { mirrorProducer?.release() } catch (_: Exception) {}
        mirrorProducer = null
        try { glWriter?.release() } catch (_: Exception) {}
        glWriter = null
        try { inputSurface?.release() } catch (_: Exception) {}
        inputSurface = null
        displayId = -1
        KoveLog.add("Mirror: encoder stopped")
    }

    private companion object {
        const val MIME = "video/avc"
    }
}
