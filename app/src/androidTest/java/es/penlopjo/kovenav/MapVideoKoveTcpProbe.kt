package es.penlopjo.kovenav

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.kove.KoveProtocol
import es.penlopjo.kovenav.kove.KoveTcpServer
import es.penlopjo.kovenav.mirror.GlFrameWriter
import es.penlopjo.kovenav.mirror.PresentationEncoder
import java.io.DataInputStream
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

internal object MapVideoKoveTcpProbe {
    fun verify(context: Context, frame: Bitmap, mapHeight: Int) {
        assertTrue("Stop MirrorService before using the Kove TCP probe", !KoveState.serviceRunning.value)
        val connected = CountDownLatch(1)
        val firstPacket = AtomicReference<ByteArray>()
        val server = KoveTcpServer(
            hostIp = "127.0.0.1",
            wifiNetwork = null,
            width = frame.width,
            height = frame.height,
            onVideoConnected = { connected.countDown() },
            onVideoDisconnected = {},
        )
        try {
            assertEquals("Kove TCP probe could not bind all loopback ports", 3, server.openPorts())
            server.startAccept()
            val encoder = PresentationEncoder(
                context, frame.width, frame.height, 320, 30, 2, 5, frame.width, frame.height,
            ) { data ->
                val sent = server.writeVideo(data)
                if (sent) firstPacket.compareAndSet(null, data)
                sent
            }
            try {
                assertTrue("Production encoder did not start", encoder.ensureCodec())
                Socket(InetAddress.getByName("127.0.0.1"), KoveProtocol.PORT_VIDEO).use { client ->
                    client.soTimeout = 5_000
                    val input = DataInputStream(client.getInputStream())
                    val expectedHeader = KoveProtocol.videoSizeHeader(frame.width, frame.height)
                    val header = ByteArray(expectedHeader.size)
                    input.readFully(header)
                    assertArrayEquals("Unexpected TFT video header", expectedHeader, header)
                    assertTrue("Video connection callback did not run", connected.await(5, TimeUnit.SECONDS))
                    val writer = GlFrameWriter(requireNotNull(encoder.probeSurface()), frame.width, frame.height)
                    try {
                        writer.init()
                        assertTrue("GL initialization failed: ${writer.lastError}", writer.lastError.isEmpty())
                        val deadline = SystemClock.elapsedRealtime() + 1_500
                        while (firstPacket.get() == null && SystemClock.elapsedRealtime() < deadline) {
                            writer.paint(frame)
                            assertTrue("GL paint failed: ${writer.lastError}", writer.lastError.isEmpty())
                            SystemClock.sleep(33)
                        }
                        val expected = requireNotNull(firstPacket.get()) { "Kove server did not receive video" }
                        val actual = ByteArray(expected.size)
                        input.readFully(actual)
                        assertArrayEquals("Kove TCP video differs from encoder output", expected, actual)
                        val types = MapVideoPumpProbe.nalTypes(actual)
                        assertTrue("Video packet lacks SPS/PPS/IDR: $types", types.containsAll(setOf(7, 8, 5)))
                        Log.i("MapTilesProbe", "Kove loopback header ${header.size} bytes, video ${actual.size} bytes, NAL types $types")
                        MapVideoDecodeProbe.verify(
                            frame, mapHeight, MediaFormat.createVideoFormat("video/avc", frame.width, frame.height),
                            listOf(MapVideoDecodeProbe.Packet(actual, 0, 0)),
                        )
                    } finally {
                        writer.release()
                    }
                }
            } finally {
                encoder.stop()
            }
        } finally {
            server.stop()
        }
    }
}
