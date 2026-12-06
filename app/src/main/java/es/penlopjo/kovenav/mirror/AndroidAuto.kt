package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveLog
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/** Receives the independent Open Headunit secondary screen, not an Android Auto session. */
internal class AndroidAutoLink : AutoVideoSource {
    @Volatile override var state = "off"
        private set
    @Volatile override var lastError = ""
        private set
    @Volatile override var latestFrame: AutoVideoFrame? = null
        private set
    @Volatile private var socket: Socket? = null
    private val running = AtomicBoolean(false)
    private val lock = Any()

    override fun start() {
        check(running.compareAndSet(false, true))
        state = "dialing"
        Thread({ run() }, "android-auto-secondary").apply { isDaemon = true; start() }
    }

    override fun stop() {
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

    private fun run() {
        var codec: MediaCodec? = null
        try {
            val s = Socket()
            socket = s
            if (!running.get()) return
            s.receiveBufferSize = 32 * 1024
            s.connect(InetSocketAddress("127.0.0.1", 5000), 5_000)
            s.soTimeout = 100
            synchronized(lock) {
                if (!running.get()) return
                state = "connected"
            }
            KoveLog.add("android-auto", "segunda pantalla conectada a Open Headunit (127.0.0.1:5000)")
            val decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            codec = decoder
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 800, 480)
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            decoder.configure(format, null, null, 0)
            decoder.start()
            receive(s, decoder)
        } catch (e: Exception) {
            synchronized(lock) {
                if (running.get()) {
                    lastError = "${e.javaClass.simpleName}: ${e.message}"
                    latestFrame = null
                    state = "failed"
                    KoveLog.add("android-auto", "segunda pantalla no disponible: $lastError; vuelve el mapa")
                }
            }
        } finally {
            try {
                socket?.close()
            } catch (e: java.io.IOException) {
                KoveLog.add("android-auto", "no se pudo cerrar el socket: ${e.message}")
            }
            socket = null
            if (codec != null) {
                try {
                    codec.release()
                } catch (e: IllegalStateException) {
                    KoveLog.add("android-auto", "no se pudo liberar el decoder: ${e.message}")
                }
            }
        }
    }

    private fun receive(s: Socket, decoder: MediaCodec) {
        val parser = H264AccessUnits()
        val buffer = ByteArray(32 * 1024)
        val info = MediaCodec.BufferInfo()
        var lastPicture = SystemClock.elapsedRealtime()
        var lastPublished = 0L
        var frames = 0L

        fun drain() {
            while (running.get()) {
                val index = decoder.dequeueOutputBuffer(info, 0)
                if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return
                if (index < 0) continue
                try {
                    val now = SystemClock.elapsedRealtime()
                    val image = if (now - lastPublished >= 500) decoder.getOutputImage(index) else null
                    if (image != null) {
                        val bitmap = image.use { androidAutoImageToBitmap(it) }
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

        fun queue(unit: ByteArray) {
            while (running.get()) {
                drain()
                check(SystemClock.elapsedRealtime() - lastPicture < 15_000) { "15 s sin imagen" }
                val index = decoder.dequeueInputBuffer(10_000)
                if (index < 0) continue
                val input = checkNotNull(decoder.getInputBuffer(index))
                input.clear()
                check(unit.size <= input.remaining()) { "unidad H.264 mayor que el buffer del decoder" }
                input.put(unit)
                decoder.queueInputBuffer(index, 0, unit.size, SystemClock.elapsedRealtimeNanos() / 1000, 0)
                return
            }
        }

        val stream = s.getInputStream()
        while (running.get()) {
            drain()
            check(SystemClock.elapsedRealtime() - lastPicture < 15_000) { "15 s sin imagen" }
            val count = try {
                stream.read(buffer)
            } catch (_: SocketTimeoutException) {
                continue
            }
            check(count >= 0) { "Open Headunit cerro la salida de video" }
            parser.feed(buffer, count, ::queue)
        }
    }
}
