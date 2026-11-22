package es.penlopjo.kovenav

import es.penlopjo.kovenav.kove.KoveTcpServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The ports rule the 2026-11-22 field log measured in the bike hotspot: the start poll and the
 * IP-change rebind called `openServersNow` 1.2 s apart, the first server bound video 15456,
 * control 17818 and heartbeat 15457, the second failed with `EADDRINUSE` x3, `tcp` was assigned to
 * the second server, the TFT sockets were accepted by the first, and the encoder sink wrote to a
 * server with no video socket: 27 minutes of `bytes=0` and `frames` growing, the TFT frozen on its
 * last frame. The door is that a server which bound no port is never the sink, so the server must
 * tell how many ports it is listening on, and `stop()` must free them for the rebind.
 *
 * Real sockets on the loopback address: a JVM test can bind them, and the rebind that failed in the
 * field is reproducible.
 */
class KoveTcpPortsTest {

    private fun server(video: Boolean = true) = KoveTcpServer(
        hostIp = "127.0.0.1",
        wifiNetwork = null,
        width = 600,
        height = 1024,
        videoEnabled = video,
        onVideoConnected = { },
        onVideoDisconnected = { },
        onControlJson = { },
    )

    @Test
    fun `el primer servidor liga los tres puertos y quedan listening`() {
        val a = server()
        assertEquals(3, a.openPorts())
        assertEquals(3, a.listeningPorts())
        a.stop()
    }

    @Test
    fun `el segundo servidor sobre los mismos puertos no liga ninguno`() {
        val a = server()
        assertEquals(3, a.openPorts())
        val b = server()
        assertEquals("ningún puerto libre: el servidor B no puede ser el sumidero", 0, b.openPorts())
        assertEquals(0, b.listeningPorts())
        a.stop()
        b.stop()
    }

    @Test
    fun `tras parar A, B liga los tres puertos`() {
        val a = server()
        assertEquals(3, a.openPorts())
        a.stop()
        val b = server()
        assertEquals(3, b.openPorts())
        b.stop()
    }

    @Test
    fun `el servidor de pintado no liga el puerto de video`() {
        val a = server(video = false)
        assertEquals(2, a.openPorts())
        assertTrue(a.listeningPorts() == 2)
        a.stop()
    }
}
