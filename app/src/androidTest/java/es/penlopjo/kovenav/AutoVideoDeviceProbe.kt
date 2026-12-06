package es.penlopjo.kovenav

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.SystemClock
import android.security.KeyChain
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.penlopjo.kovenav.mirror.AutoChannelMessages
import es.penlopjo.kovenav.mirror.AutoClientKeyManager
import es.penlopjo.kovenav.mirror.AutoFrameReader
import es.penlopjo.kovenav.mirror.AutoFrameWriter
import es.penlopjo.kovenav.mirror.AutoHandshakeTransport
import es.penlopjo.kovenav.mirror.AutoTlsFrames
import es.penlopjo.kovenav.mirror.AutoTlsHandshake
import es.penlopjo.kovenav.mirror.AutoVersionExchange
import es.penlopjo.kovenav.mirror.H264AccessUnits
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Bench-only probe: no server authentication, simulated sensors, no audio or rider input. */
@RunWith(AndroidJUnit4::class)
class AutoVideoDeviceProbe {
    @Test
    fun receiveAndDecodeVideo() {
        assumeTrue(
            "Set autoVideoBench=true to run the stationary diagnostic",
            InstrumentationRegistry.getArguments().getString("autoVideoBench") == "true",
        )
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = requireNotNull(
            context.getSharedPreferences(AUTO_IDENTITY_PREFS, Context.MODE_PRIVATE)
                .getString(AUTO_IDENTITY_ALIAS, null),
        ) { "No Android Auto identity selected" }
        val key = requireNotNull(KeyChain.getPrivateKey(context, alias)) { "KeyChain key unavailable" }
        val chain = requireNotNull(KeyChain.getCertificateChain(context, alias)) { "KeyChain chain unavailable" }
        val trust = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                throw java.security.cert.CertificateException("Client trust is unsupported")
            }
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val tlsContext = SSLContext.getInstance("TLS").apply {
            init(arrayOf(AutoClientKeyManager(key, chain)), arrayOf(trust), null)
        }
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", 5277), 5000)
            socket.soTimeout = 10000
            val reader = AutoFrameReader(socket.getInputStream(), { throw IOException("Unexpected encrypted frame") })
            AutoVersionExchange.exchange(socket.getOutputStream(), reader)
            val engine = tlsContext.createSSLEngine().apply {
                useClientMode = true
                enabledProtocols = arrayOf("TLSv1.2")
            }
            AutoTlsHandshake.perform(engine, AutoHandshakeTransport(reader, socket.getOutputStream()))
            val tls = AutoTlsFrames(engine)
            val encrypted = AutoFrameReader(socket.getInputStream(), tls::decrypt)
            socket.getOutputStream().write(AutoFrameWriter.bulk(0, false, false, byteArrayOf(0, 4, 8, 0)))
            socket.getOutputStream().flush()
            val discovery = requireNotNull(encrypted.readMessage()) { "Discovery request missing" }
            check(discovery.channel == 0 && discovery.encrypted &&
                discovery.payload.size >= 2 && discovery.payload[0] == 0.toByte() &&
                discovery.payload[1] == 5.toByte()) { "Unexpected discovery request" }
            BenchChannels(socket.getOutputStream(), encrypted, tls).receive()
        }
    }
}

private class BenchChannels(
    private val output: OutputStream,
    private val reader: AutoFrameReader,
    private val tls: AutoTlsFrames,
) {
    private val opened = mutableSetOf<Int>()
    private var videoSession: Long? = null
    private var videoMessages = 0
    private var decodedFrames = 0

    fun receive() {
        val decoder = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, 800, 480)
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            decoder.configure(format, null, null, 0)
            decoder.start()
            send(0, 6, capabilities())
            val h264 = H264AccessUnits()
            val deadline = SystemClock.elapsedRealtime() + 30000
            while (SystemClock.elapsedRealtime() < deadline && (videoMessages < 40 || decodedFrames < 1)) {
                drain(decoder)
                val message = requireNotNull(reader.readMessage()) { "Server closed session" }
                check(message.encrypted && message.payload.size >= 2) { "Invalid encrypted message" }
                val channel = message.channel
                val id = ((message.payload[0].toInt() and 255) shl 8) or (message.payload[1].toInt() and 255)
                val body = message.payload.copyOfRange(2, message.payload.size)
                when {
                    channel == 0 && id == 0x12 -> {
                        check(body.size == 2 && body[0] == 8.toByte() && body[1].toInt() in 1..4)
                        send(0, 0x13, number(1, if (body[1].toInt() == 4) 3 else 1))
                    }
                    id == 7 && channel in 1..7 && opened.add(channel) ->
                        send(channel, 8, number(1, 0), control = true)
                    channel == 1 && id == 0x8002 && channel in opened -> {
                        val known = AutoChannelMessages.bindingCodes(body).all { it == 3L || it == 4L }
                        send(channel, 0x8003, number(1, if (known) 0 else 1))
                    }
                    channel in 3..6 && id == 0x8000 && channel in opened -> {
                        check(body.contentEquals(number(1, if (channel == 3) 3 else 1)))
                        send(channel, 0x8003, join(number(1, 2), number(2, 1), number(3, 0)))
                        if (channel == 3) send(3, 0x8008, number(1, 1))
                    }
                    channel == 2 && id == 0x8001 && channel in opened -> {
                        check(body.size >= 2 && body[0] == 8.toByte() && body[1].toInt() in listOf(10, 13))
                        send(2, 0x8002, number(1, 0))
                        send(2, 0x8003, blob(body[1].toInt(), number(1, 0)))
                    }
                    channel == 3 && id == 0x8001 && channel in opened ->
                        videoSession = AutoChannelMessages.videoSessionId(body)
                    channel == 3 && id == 0x8007 && channel in opened -> send(3, 0x8008, number(1, 1))
                    channel == 3 && id in 0..1 && videoSession != null -> {
                        val offset = if (id == 0) 8 else 0
                        check(body.size >= offset) { "Short video timestamp" }
                        val video = body.copyOfRange(offset, body.size)
                        h264.feed(video, video.size) { queue(decoder, it) }
                        send(3, 0x8004, join(number(1, checkNotNull(videoSession)), number(2, 1)))
                        videoMessages++
                    }
                }
            }
            drain(decoder)
            println("Android Auto bench: messages=$videoMessages decoded=$decodedFrames; sensors simulated; no audio")
            assertTrue("Fewer than 40 video messages", videoMessages >= 40)
            assertTrue("No video frames decoded", decodedFrames > 0)
        } finally {
            decoder.release()
        }
    }

    private fun drain(decoder: MediaCodec) {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val index = decoder.dequeueOutputBuffer(info, 0)
            if (index == MediaCodec.INFO_TRY_AGAIN_LATER) return
            if (index < 0) continue
            try {
                decoder.getOutputImage(index)?.use { image ->
                    check(image.width > 0 && image.height > 0) { "Empty decoded image" }
                    decodedFrames++
                }
            } finally {
                decoder.releaseOutputBuffer(index, false)
            }
        }
    }

    private fun queue(decoder: MediaCodec, unit: ByteArray) {
        val deadline = SystemClock.elapsedRealtime() + 5000
        while (SystemClock.elapsedRealtime() < deadline) {
            drain(decoder)
            val index = decoder.dequeueInputBuffer(10000)
            if (index < 0) continue
            val input = requireNotNull(decoder.getInputBuffer(index))
            input.clear()
            check(unit.size <= input.remaining()) { "H.264 unit too large" }
            input.put(unit)
            decoder.queueInputBuffer(index, 0, unit.size, SystemClock.elapsedRealtimeNanos() / 1000, 0)
            return
        }
        error("Timed out waiting for H.264 decoder input")
    }

    private fun send(channel: Int, id: Int, body: ByteArray, control: Boolean = false) {
        val plain = join(byteArrayOf((id shr 8).toByte(), id.toByte()), body)
        output.write(AutoFrameWriter.bulk(channel, control, true, tls.encrypt(plain)))
        output.flush()
    }
}

private fun join(vararg parts: ByteArray): ByteArray = ByteArrayOutputStream().apply {
    parts.forEach { write(it) }
}.toByteArray()

private fun varint(value: Long): ByteArray {
    require(value >= 0)
    var remaining = value
    val out = ByteArrayOutputStream()
    do {
        val part = (remaining and 127).toInt()
        remaining = remaining ushr 7
        out.write(part or if (remaining != 0L) 128 else 0)
    } while (remaining != 0L)
    return out.toByteArray()
}

private fun number(field: Int, value: Long) = join(varint((field shl 3).toLong()), varint(value))
private fun blob(field: Int, value: ByteArray) =
    join(varint(((field shl 3) or 2).toLong()), varint(value.size.toLong()), value)
private fun service(channel: Int, type: Int, content: ByteArray) =
    blob(1, join(number(1, channel.toLong()), blob(type, content)))
private fun text(field: Int, value: String) = blob(field, value.toByteArray(Charsets.UTF_8))
private fun audio(type: Int, rate: Int, channels: Int) = join(
    number(1, 1), number(2, type.toLong()),
    blob(3, join(number(1, rate.toLong()), number(2, 16), number(3, channels.toLong()))),
)
private fun capabilities() = join(
    service(1, 4, join(number(1, 3), number(1, 4), blob(2, join(number(1, 800), number(2, 480))))),
    service(2, 2, join(blob(1, number(1, 10)), blob(1, number(1, 13)))),
    service(3, 3, join(number(1, 3), blob(4, join(number(1, 1), number(2, 2), number(5, 160))))),
    service(4, 3, audio(3, 48000, 2)),
    service(5, 3, audio(1, 16000, 1)),
    service(6, 3, audio(2, 16000, 1)),
    service(7, 5, join(number(1, 1), blob(2, join(number(1, 16000), number(2, 16), number(3, 1))))),
    text(2, "KoveNav test"), text(3, "Test"), text(4, "2026"), text(5, "kovenav-test"),
    number(6, 0), text(7, "KoveNav"), text(8, "Test receiver"), text(9, "test"),
    text(10, "0"), number(11, 0),
)
