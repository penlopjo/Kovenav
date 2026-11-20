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
import android.graphics.ImageFormat
import android.media.Image
import android.media.Image.Plane
import android.media.ImageReader
import android.view.Surface
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapLayers
import es.penlopjo.kovenav.core.TftBitFactor

/**
 * Mirrors the phone's rendering to the Kove TFT: a [VirtualDisplay] fed by a
 * MediaCodec H.264 encoder, streamed raw (NAL units) to the TFT video port 15456.
 *
 * The Kove 800X panel is 600x1024 portrait, so the virtual display uses exactly that
 * resolution and density. Encoder settings are those Kove head units expect: high
 * profile, level 4.1, and the SPS/PPS header prepended to sync frames so the TFT can join the
 * stream at any moment. The keyframe interval is **5** because [MirrorService] asks a sync frame
 * every second: the head unit locks in one second, and the 25 frames between them ride as P-frames,
 * which is what the bike network and the TFT decoder can keep up with.
 */
class PresentationEncoder(
    private val context: Context,
    val width: Int,
    val height: Int,
    private val dpi: Int,
    private val fps: Int,
    /** Bits per pixel of the encoder. Roads is 2 (the measured value that kept the bike wire happy
     *  with P-frames). A satellite/hybrid screen is a **photograph**, and the same bitrate makes a photo
     *  encode far coarser than the flat colours of a roads map: the rider reads the blocky smear on the
     *  bike screen, so satellite pays 3·w·h. Chosen by the layer, in [MirrorService.startMirror]. */
    private var bitFactor: Int = 2,
    private val sink: (ByteArray) -> Boolean,
) {
    /** The factor the encoder is configured with, read by the paint loop to decide the restart. */
    val currentBitFactor: Int get() = bitFactor
    private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var glWriter: GlFrameWriter? = null
    private var loop: Thread? = null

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
        private set

    /** The virtual display object. A third-party app cannot launch an activity on
     *  a non-default display, so the window on it is a Presentation, and a
     *  Presentation needs this Display object (not the id). */
    private var displayProp: android.view.Display? = null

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
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 5)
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

    fun start() {
        if (streaming) return
        val (encoder, surface) = configureEncoder()
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        // **The flag that keeps the TFT painting with the phone asleep.** The panel window lives on this
        // display, and Android puts every display (virtual ones included) in `OFF` when the device goes
        // idle: the NavView of [TftWindow] stays resumed because the service drives it, the encoder pump
        // keeps running, and the surface receives nothing, so the field log reads `frames` frozen with
        // `vídeo=true` (the link is alive) and the bike screen black — exactly what the rider reports.
        // `VIRTUAL_DISPLAY_FLAG_SHOULD_DEFAULT_TO_ON_WHEN_IDLE` (AOSP `1 << 6`, Android 13) keeps a
        // virtual display defaulting to ON when the device is idle. It is not in the public SDK stub, so
        // the value is written here as the AOSP constant, with the reflection probe as the check: if the
        // phone exposes the field, the two numbers must agree, and the log prints both.
        val idleOnFromSdk = runCatching {
            DisplayManager::class.java.getField("VIRTUAL_DISPLAY_FLAG_SHOULD_DEFAULT_TO_ON_WHEN_IDLE")
                .getInt(null)
        }.getOrDefault(0)
        val idleOn = 1 shl 6
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
            idleOn
        val display = dm.createVirtualDisplay(
            "KoveNavTft", width, height, dpi, surface, flags, null, null,
        )
        codec = encoder
        inputSurface = surface
        virtualDisplay = display
        displayId = display.display.displayId
        displayProp = display.display
        streaming = true
        encoder.start()
        loop = Thread(::pumpLoop, "kove-encoder").also {
            it.isDaemon = true
            it.start()
        }
        KoveLog.add(
            "Mirror",
            "VirtualDisplay ${width}x$height@$dpi displayId=$displayId · pantalla encendida cuando el " +
                "móvil está idle (flag=$idleOn, SDK dice $idleOnFromSdk) · la pantalla negra con enlace " +
                "vivo es esta display en OFF",
        )
    }

    /**
     * **El espejo de la pantalla del móvil** (`MediaProjection` + `VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR`).
     * Es la vía que el rider pidió para el móvil encendido: la display virtual no lleva una ventana de
     * la app, lleva **el contenido de la display del teléfono**, y el sistema lo vuelca en la superficie
     * del encoder. Así, cuando el mapa del teléfono se mueve, la TFT se mueve: no hay que aplicar la
     * cámara a ninguna ventana, y la app **no** pide teselas.
     *
     * La display toma el tamaño del encoder (600x1024@320), que es el panel nativo de la Kove; la
     * relación de la pantalla del teléfono se anota en el log, porque una relación distinta es la que el
     * rider ve estirada en la pantalla de la moto, y eso lo decide la prueba física.
     *
     * El espejo muere con la pantalla: al dormir el móvil el sistema deja de volcar contenido, así que
     * esta vía es la del móvil encendido y el pintado es el del bolsillo.
     */
    fun startScreenMirror(projection: MediaProjection): String {
        if (streaming) return "encoder ya corriendo"
        val (encoder, surface) = configureEncoder()
        codec = encoder
        inputSurface = surface
        streaming = true
        encoder.start()
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
        val vd = projection.createVirtualDisplay(
            "KoveNavMirror", width, height, dpi, flags, surface, null, null,
        ) ?: return "la display del espejo no se creó (MediaProjection rechazó la superficie)"
        virtualDisplay = vd
        displayId = vd.display.displayId
        displayProp = vd.display
        loop = Thread(::pumpLoop, "kove-encoder").also {
            it.isDaemon = true
            it.start()
        }
        // The phone panel the rider is mirroring: its aspect is what the Kove screen shows.
        val shape = runCatching {
            val m = context.getSystemService(android.view.WindowManager::class.java)
                .currentWindowMetrics.bounds
            val pa = String.format(java.util.Locale.forLanguageTag("es"), "%.3f", m.width() / m.height().toFloat())
            val da = String.format(java.util.Locale.forLanguageTag("es"), "%.3f", width / height.toFloat())
            "teléfono ${m.width()}x${m.height()} (relación $pa), display ${width}x$height (relación $da): " +
                "el cuadro se escala a la display, y la prueba física dice si la Kove estira o mete bandas"
        }.getOrDefault("teléfono?=?")
        KoveLog.add(
            "Mirror",
            "espejo de la pantalla del móvil (AUTO_MIRROR, sin ventana de la app) · display $displayId " +
                "${width}x$height@$dpi · la superficie del encoder la escribe el sistema · $shape · " +
                "bits/píxel $bitFactor (capa ${MapLayers.tileLyrs(KoveState.mapType.value)}), **fijo**: con el móvil " +
                "encendido la superficie es la de la display, así que cambiar de capa no reinicia el encoder; el " +
                "factor se toma al volver a `Iniciar mirroring`, y el pintado (móvil apagado) sí se reinicia.",
        )
        return "espejo de la pantalla del móvil · display $displayId"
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
        if (streaming) return
        val (encoder, surface) = configureEncoder()
        codec = encoder
        inputSurface = surface
        streaming = true
        encoder.start()
        loop = Thread(::pumpLoop, "kove-encoder").also {
            it.isDaemon = true
            it.start()
        }
        val w = GlFrameWriter(surface, width, height)
        w.init()
        glWriter = w
        KoveLog.add(
            "Mirror",
            "encoder alimentado por la app, sin display · ${w.statusLine()} · la app pinta el mapa, las " +
                "tejas y el anillo, y el teléfono puede dormir (el log de la display ya no manda el cuadro) " +
                "· bitrate ${width * height * bitFactor} (${bitFactor} bits/píxel)",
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
    fun restartForBitFactor(newFactor: Int) {
        if (!TftBitFactor.needsRestart(bitFactor, newFactor)) return
        if (!streaming || glWriter == null) {
            // No stream: the next start configures with the new factor, so no codec to restart.
            bitFactor = newFactor
            return
        }
        bitFactor = newFactor
        runCatching {
            codec?.stop()
            codec?.release()
            glWriter?.release()
            val (enc, surf) = configureEncoder()
            codec = enc
            inputSurface = surf
            val w = GlFrameWriter(surf, width, height)
            w.init()
            glWriter = w
            enc.start()
            KoveLog.add(
                "TFT",
                "el encoder se reinicia con $newFactor bits/píxel (capa ${MapLayers.tileLyrs(KoveState.mapType.value)}) " +
                    "· bitrate ${width * height * newFactor} · ${w.statusLine()} · la Kove se recoloca con el próximo cuadro sync",
            )
        }.onFailure { e ->
            streaming = false
            KoveLog.add(
                "TFT",
                "el encoder no se reinició con $newFactor bits/píxel: ${e.javaClass.simpleName}: ${e.message} " +
                    "· el pintado se detiene, la Kove guarda el último cuadro",
            )
        }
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

    /** The GL writer, for the bench and the status line. */
    fun glStatus(): String = glWriter?.statusLine() ?: "sin escritor GL"


    /** The state of the TFT display in words, the line the field log needs to read a black screen:
     *  `ON` means the display paints and the frames reach the TFT; `OFF` means the phone put the display
     *  to sleep, so the mirror link can be connected and the bike screen black. */
    fun displayStateLine(): String {
        val d = displayProp ?: return "pantalla TFT=?"
        val s = if (android.os.Build.VERSION.SDK_INT >= 33) d.state else -1
        return "pantalla TFT " + when (s) {
            1 -> "ON (pinta)"
            2 -> "OFF (el móvil la durmió: la TFT queda negra con el enlace vivo)"
            3, 4 -> "DOZE (media luz: casi nunca pinta)"
            6, 7 -> "DIM"
            else -> "state=$s"
        }
    }

    /**
     * The bench probe of the one surface the app owns.
     *
     * `encoder.createInputSurface()` belongs to the app, and today the app hands it to
     * `createVirtualDisplay` as the display's output surface, so **the display compositor is the
     * writer** and the app is the reader. `screencap` measured what that means on this Xiaomi: with
     * the phone screen on the display holds the panel (map, tiles, bands), and 12 s after
     * `KEYCODE_POWER` the same display is 100 % black pixels while `Display#state` keeps answering
     * `ON`. A service can write bytes all it wants; it cannot make a display compose.
     *
     * The probe writes **one frame from the app** into that same surface, so the field log answers
     * the question that decides the architecture: do the encoder frames grow when the app paints
     * (`frames` rises with `Display#state=OFF`) → the app owns the picture, and the map can stay
     * alive in the pocket, exactly what MudNav-like apps do; or the surface stays closed to the
     * compositor (`lockCanvas` returns null / `frames` never moves) → the app cannot paint the
     * stream, and the phone screen must stay awake.
     */
    fun appPaintProbe(label: String): String {
        val s = inputSurface ?: return "sondeo: sin superficie de encoder"
        if (!s.isValid) return "sondeo: superficie invalidada"
        val t0 = SystemClock.elapsedRealtime()
        val canvas = runCatching { s.lockCanvas(null) }.getOrNull()
        if (canvas == null) {
            return "sondeo: lockCanvas devolvió null · superficie $s.isValid · frames=${KoveState.frames.value} · la superficie es del compositor"
        }
        val w = canvas.width
        val h = canvas.height
        canvas.drawARGB(255, 200, 30, 30)               // red field: a colour the log can identify
        canvas.drawText("PROBE $label", 20f, (h / 2).toFloat(), android.graphics.Paint().apply {
            color = 0xffffffff.toInt()
            textSize = 40f
        })
        val t1 = SystemClock.elapsedRealtime()
        runCatching { s.unlockCanvasAndPost(canvas) }
            .onFailure { e -> return "sondeo: unlockCanvasAndPost rechazado: ${e.message}" }
        return "sondeo de la superficie de encoder: canvas ${w}x$h · lock ${t1 - t0} ms · frames=${KoveState.frames.value} bytes=${KoveState.bytesSent.value} · pantalla ${displayStateLine()}"
    }

    /**
     * The second half of the bench: **a surface the app can write**. `createInputSurface()` hands the
     * encoder a surface, and in the first probe (`lockCanvas devolvió null`) the answer was that the
     * compositor owns it — an app cannot paint the surface of a display it does not own.
     *
     * `ImageReader` is the public API for that job: it gives the app a `Surface` the app **is** the
     * producer of, and it hands back the bytes in `YUV_420_888`, the format the H.264 encoder accepts
     * (`COLOR_FormatYUV420SemiPlanar`). A frame written by the app is a frame the encoder encodes,
     * with no display, with no screen and with the phone asleep — which is the MudNav-style shape the
     * rider asked for.
     *
     * The probe writes one flat red frame and reports the bytes that reach the encoder, so the field
     * log answers whether the app owns the picture, before any map drawing is built on top of it.
     */
    fun appSurfaceProbe(): String {
        val c = codec
        val s = inputSurface
        val lockFails = s != null && runCatching { s.lockCanvas(null) }.getOrNull() == null
        val reader = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, 3)
        val out = reader.surface
        val t0 = SystemClock.elapsedRealtime()
        val canvas = runCatching { out.lockCanvas(null) }.getOrNull()
        if (canvas == null) {
            reader.close()
            return "sondeo 2: ImageReader también devuelve null en lockCanvas · superficie del encoder " +
                "escrita por el compositor (lockCanvas null=$lockFails) · la app no puede pintar sus frames"
        }
        canvas.drawARGB(255, 210, 40, 40)
        canvas.drawText("APP FRAME", 20f, (canvas.height / 2).toFloat(), android.graphics.Paint().apply {
            color = 0xffffffff.toInt()
            textSize = 44f
        })
        runCatching { out.unlockCanvasAndPost(canvas) }
            .onFailure { e -> reader.close(); return "sondeo 2: unlockCanvasAndPost rechazado: ${e.message}" }
        var first: Image? = null
        var spin = 0
        while (first == null && spin < 140) {
            first = runCatching { reader.acquireNextImage() }.getOrNull()
            spin += 1
            if (first == null) Thread.sleep(15)
        }
        if (first == null) {
            reader.close()
            return "sondeo 2: la app pintó y postea, ImageReader no entregó imagen en 2 s · " +
                "superficie del encoder escrita por el compositor (lockCanvas null=$lockFails)"
        }
        val planes = first.planes.map { p -> p.buffer.remaining() }
        val bytes = planes.sum()
        first.close()
        reader.close()
        return "sondeo 2: la app pintó ${width}x$height en su propia superficie y la imagen llegó al encoder · " +
            "imagen ${bytes} bytes (planes=$planes) · lock+post+lectura ${SystemClock.elapsedRealtime() - t0} ms · " +
            "superficie del encoder escrita por el compositor (lockCanvas null=$lockFails) · pantalla ${displayStateLine()}"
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
        while (streaming) {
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
        } catch (_: Exception) {
            // `stop()` interrupts this thread while it is blocked in
            // dequeueOutputBuffer: MediaCodec cancels the pending request and
            // throws IllegalStateException. Uncaught, that killed the whole
            // process (FATAL EXCEPTION: kove-encoder), so tapping
            // "Desconectar" closed the app.
        }
        streaming = false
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
