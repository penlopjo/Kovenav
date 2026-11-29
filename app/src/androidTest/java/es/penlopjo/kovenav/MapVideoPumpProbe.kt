package es.penlopjo.kovenav

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import es.penlopjo.kovenav.mirror.GlFrameWriter
import es.penlopjo.kovenav.mirror.PresentationEncoder
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertTrue

internal object MapVideoPumpProbe {
    fun verify(context: Context, frame: Bitmap, mapHeight: Int) {
        val loopback = InetAddress.getLoopbackAddress()
        ServerSocket(0, 1, loopback).use { server ->
            Socket(loopback, server.localPort).use { client ->
                server.accept().use { receiver ->
                    val received = ByteArrayOutputStream()
                    val failure = AtomicReference<Throwable>()
                    val reader = Thread {
                        try {
                            val buffer = ByteArray(8192)
                            val input = receiver.getInputStream()
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                received.write(buffer, 0, count)
                            }
                        } catch (e: Exception) {
                            failure.set(e)
                        }
                    }
                    reader.start()
                    val lock = Any()
                    val lengths = mutableListOf<Int>()
                    var accepting = true
                    val encoder = PresentationEncoder(
                        context, frame.width, frame.height, 320, 30, 2, 5,
                        frame.width, frame.height,
                    ) { data ->
                        synchronized(lock) {
                            if (!accepting) {
                                false
                            } else {
                                client.getOutputStream().write(data)
                                lengths.add(data.size)
                                true
                            }
                        }
                    }
                    try {
                        assertTrue("Production encoder did not start", encoder.ensureCodec())
                        val surface = requireNotNull(encoder.probeSurface())
                        val writer = GlFrameWriter(surface, frame.width, frame.height)
                        try {
                            writer.init()
                            assertTrue("GL initialization failed: ${writer.lastError}", writer.lastError.isEmpty())
                            val deadline = SystemClock.elapsedRealtime() + 8_000
                            while (SystemClock.elapsedRealtime() < deadline &&
                                synchronized(lock) { lengths.size < 10 }) {
                                writer.paint(frame)
                                assertTrue("GL paint failed: ${writer.lastError}", writer.lastError.isEmpty())
                                SystemClock.sleep(33)
                            }
                            assertTrue("Pump did not send ten frames", synchronized(lock) { lengths.size >= 10 })
                        } finally {
                            writer.release()
                        }
                    } finally {
                        synchronized(lock) { accepting = false }
                        encoder.stop()
                        client.shutdownOutput()
                        reader.join(5_000)
                    }
                    assertTrue("Local receiver did not finish", !reader.isAlive)
                    assertTrue("Local receiver failed: ${failure.get()}", failure.get() == null)
                    val bytes = received.toByteArray()
                    val sizes = synchronized(lock) { lengths.toList() }
                    assertTrue("Local receiver missed bytes", bytes.size == sizes.sum())
                    val first = bytes.copyOfRange(0, sizes.first())
                    val types = nalTypes(first)
                    assertTrue("First packet lacks SPS, PPS or IDR: $types", types.containsAll(setOf(7, 8, 5)))
                    Log.i("MapTilesProbe", "production pump sent ${sizes.size} packets, local TCP received ${bytes.size} bytes, first NAL types $types")
                    MapVideoDecodeProbe.verify(
                        frame, mapHeight, MediaFormat.createVideoFormat("video/avc", frame.width, frame.height),
                        listOf(MapVideoDecodeProbe.Packet(first, 0, 0)),
                    )
                }
            }
        }
    }

    private fun nalTypes(data: ByteArray): Set<Int> {
        val types = mutableSetOf<Int>()
        var i = 0
        while (i + 3 < data.size) {
            val prefix = when {
                data[i] == 0.toByte() && data[i + 1] == 0.toByte() && data[i + 2] == 1.toByte() -> 3
                i + 4 < data.size && data[i] == 0.toByte() && data[i + 1] == 0.toByte() &&
                    data[i + 2] == 0.toByte() && data[i + 3] == 1.toByte() -> 4
                else -> 0
            }
            if (prefix == 0) {
                i++
            } else {
                types.add(data[i + prefix].toInt() and 0x1f)
                i += prefix + 1
            }
        }
        return types
    }
}
