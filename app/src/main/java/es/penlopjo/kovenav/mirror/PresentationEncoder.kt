package es.penlopjo.kovenav.mirror

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Bundle
import android.view.Surface
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState

/**
 * Mirrors the phone's rendering to the Kove TFT: a [VirtualDisplay] fed by a
 * MediaCodec H.264 encoder, streamed raw (NAL units) to the TFT video port 15456.
 *
 * The Kove 800X panel is 600x1024 portrait, so the virtual display uses exactly that
 * resolution and density. Encoder settings are those Kove head units expect: high
 * profile, level 4.1, short keyframe interval, and the SPS/PPS header prepended to
 * sync frames so the TFT can join the stream at any moment.
 */
class PresentationEncoder(
    private val context: Context,
    val width: Int,
    val height: Int,
    private val dpi: Int,
    private val fps: Int,
    private val sink: (ByteArray) -> Boolean,
) {
    private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var loop: Thread? = null

    @Volatile private var streaming = false
    private var drops = 0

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

    fun start() {
        if (streaming) return
        val format = MediaFormat.createVideoFormat(MIME, width, height).apply {
            setInteger(
                MediaFormat.KEY_COLOR_FORMAT,
                MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
            )
            setInteger(MediaFormat.KEY_BIT_RATE, width * height * 3)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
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
        val surface = encoder.createInputSurface()
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val flags = DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY or
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC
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
        KoveLog.add("Mirror: VirtualDisplay ${width}x$height@$dpi displayId=$displayId")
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
                    if (!sink(data)) {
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
        try { inputSurface?.release() } catch (_: Exception) {}
        inputSurface = null
        displayId = -1
        KoveLog.add("Mirror: encoder stopped")
    }

    private companion object {
        const val MIME = "video/avc"
    }
}
