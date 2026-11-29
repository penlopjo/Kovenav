package es.penlopjo.kovenav

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaFormat
import android.os.PowerManager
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

internal object MapVideoLivePumpProbe {
    fun verify(context: Context, initial: Bitmap, initialHeight: Int, refresh: () -> Pair<Bitmap, Int>) {
        val power = context.getSystemService(PowerManager::class.java)
        val loopback = InetAddress.getLoopbackAddress()
        ServerSocket(0, 1, loopback).use { server ->
            Socket(loopback, server.localPort).use { sender ->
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
                    val sizes = mutableListOf<Int>()
                    var accepting = true
                    var interactivePackets = 0
                    val encoder = PresentationEncoder(
                        context, initial.width, initial.height, 320, 30, 2, 5, initial.width, initial.height,
                    ) { data ->
                        synchronized(lock) {
                            if (!accepting) false else {
                                sender.getOutputStream().write(data)
                                sizes.add(data.size)
                                if (power.isInteractive) interactivePackets++
                                true
                            }
                        }
                    }
                    var updated: Pair<Bitmap, Int>? = null
                    var updatedMarker = -1
                    var duringDownload = 0
                    try {
                        try {
                            assertTrue("Production encoder did not start", encoder.ensureCodec())
                            val writer = GlFrameWriter(requireNotNull(encoder.probeSurface()), initial.width, initial.height)
                            try {
                                writer.init()
                                assertTrue("GL initialization failed: ${writer.lastError}", writer.lastError.isEmpty())
                                fun paint(frame: Bitmap) {
                                    assertTrue("Screen woke before GL paint", !power.isInteractive)
                                    writer.paint(frame)
                                    assertTrue("GL paint failed: ${writer.lastError}", writer.lastError.isEmpty())
                                    assertTrue("Screen woke during GL paint", !power.isInteractive)
                                }
                                val firstDeadline = SystemClock.elapsedRealtime() + 8_000
                                while (SystemClock.elapsedRealtime() < firstDeadline &&
                                    synchronized(lock) { sizes.size < 10 }) {
                                    paint(initial)
                                    SystemClock.sleep(33)
                                }
                                assertTrue("Pump did not send initial frames", synchronized(lock) { sizes.size >= 10 })
                                val before = synchronized(lock) { sizes.size }
                                assertTrue("Screen woke before download", !power.isInteractive)
                                val started = SystemClock.elapsedRealtime()
                                updated = refresh()
                                val after = synchronized(lock) { sizes.size }
                                duringDownload = after - before
                                assertTrue("Screen woke during download", !power.isInteractive)
                                assertTrue("No video packets sent while downloading", duringDownload > 0)
                                Log.i("MapTilesProbe", "live pump sent $duringDownload packets during refresh in ${SystemClock.elapsedRealtime() - started} ms")
                                val newFrame = requireNotNull(updated).first
                                repeat(15) { paint(newFrame); SystemClock.sleep(33) }
                                updatedMarker = synchronized(lock) { sizes.size }
                                encoder.requestSyncFrame()
                                val end = SystemClock.elapsedRealtime() + 2_000
                                while (SystemClock.elapsedRealtime() < end) {
                                    paint(newFrame)
                                    SystemClock.sleep(33)
                                }
                                assertTrue("No packets sent after update", synchronized(lock) { sizes.size > updatedMarker })
                            } finally {
                                writer.release()
                            }
                        } finally {
                            synchronized(lock) { accepting = false }
                            encoder.stop()
                            sender.shutdownOutput()
                            reader.join(5_000)
                        }
                        assertTrue("Local receiver did not finish", !reader.isAlive)
                        assertTrue("Local receiver failed: ${failure.get()}", failure.get() == null)
                        assertTrue("Some packets were sent while interactive", synchronized(lock) { interactivePackets == 0 })
                        val bytes = received.toByteArray()
                        val packetSizes = synchronized(lock) { sizes.toList() }
                        assertTrue("Local receiver missed bytes", bytes.size == packetSizes.sum())
                        var offset = 0
                        var first: ByteArray? = null
                        var lastKeyframe: ByteArray? = null
                        for ((index, size) in packetSizes.withIndex()) {
                            val packet = bytes.copyOfRange(offset, offset + size)
                            offset += size
                            val types = MapVideoPumpProbe.nalTypes(packet)
                            if (index == 0) {
                                assertTrue("First packet lacks SPS/PPS/IDR: $types", types.containsAll(setOf(7, 8, 5)))
                                first = packet
                            }
                            if (index >= updatedMarker && types.containsAll(setOf(7, 8, 5))) lastKeyframe = packet
                        }
                        assertTrue("Updated keyframe with SPS/PPS not received", lastKeyframe != null)
                        val update = requireNotNull(updated)
                        fun decode(bitmap: Bitmap, height: Int, packet: ByteArray) {
                            MapVideoDecodeProbe.verify(
                                bitmap, height, MediaFormat.createVideoFormat("video/avc", bitmap.width, bitmap.height),
                                listOf(MapVideoDecodeProbe.Packet(packet, 0, 0)),
                            )
                        }
                        Log.i("MapTilesProbe", "live pump received ${packetSizes.size} packets, ${bytes.size} bytes, $duringDownload during refresh, interactive packets $interactivePackets")
                        Log.i("MapTilesProbe", "live pump decoding initial frame")
                        decode(initial, initialHeight, requireNotNull(first))
                        Log.i("MapTilesProbe", "live pump decoding updated frame")
                        decode(update.first, update.second, requireNotNull(lastKeyframe))
                    } finally {
                        updated?.first?.recycle()
                    }
                }
            }
        }
    }
}
