package es.penlopjo.kovenav

import android.content.Context
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.penlopjo.kovenav.mirror.AutoFrameReader
import es.penlopjo.kovenav.mirror.AutoFrameWriter
import es.penlopjo.kovenav.mirror.AutoHandshakeTransport
import es.penlopjo.kovenav.mirror.AutoKeyChainIdentity
import es.penlopjo.kovenav.mirror.AutoTlsFrames
import es.penlopjo.kovenav.mirror.AutoTlsHandshake
import es.penlopjo.kovenav.mirror.AutoVersionExchange
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Diagnostic only: a supplied observed certificate does not authenticate the server. */
@RunWith(AndroidJUnit4::class)
class AutoTlsDeviceProbe {
    @Test
    fun keyChainHandshakeAndDiscovery() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Set autoTlsDiagnostic=true to run this device probe", args.getString("autoTlsDiagnostic") == "true")
        val encoded = requireNotNull(args.getString("autoObservedServerCert")) { "Observed server certificate required" }
        require(encoded.length <= 16384) { "Observed server certificate too large" }
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(Base64.decode(encoded, Base64.NO_WRAP))) as X509Certificate
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = requireNotNull(
            context.getSharedPreferences(AUTO_IDENTITY_PREFS, Context.MODE_PRIVATE)
                .getString(AUTO_IDENTITY_ALIAS, null),
        ) { "No Android Auto identity selected" }
        val tlsContext = AutoKeyChainIdentity.create(context, alias, certificate)
        Socket().use { socket ->
            socket.connect(InetSocketAddress("127.0.0.1", 5277), 5000)
            socket.soTimeout = 10000
            val reader = AutoFrameReader(socket.getInputStream(), { throw IOException("Unexpected encrypted frame") })
            val version = AutoVersionExchange.exchange(socket.getOutputStream(), reader)
            assertEquals(1, version.major)
            val engine = tlsContext.createSSLEngine().apply {
                useClientMode = true
                enabledProtocols = arrayOf("TLSv1.2")
            }
            AutoTlsHandshake.perform(engine, AutoHandshakeTransport(reader, socket.getOutputStream()))
            val frames = AutoTlsFrames(engine)
            val encrypted = AutoFrameReader(socket.getInputStream(), frames::decrypt)
            socket.getOutputStream().write(
                AutoFrameWriter.bulk(0, control = false, encrypted = false, byteArrayOf(0, 4, 8, 0)),
            )
            socket.getOutputStream().flush()
            val discovery = requireNotNull(encrypted.readMessage()) { "Discovery request missing" }
            assertEquals(0, discovery.channel)
            assertTrue("Discovery request must be encrypted", discovery.encrypted)
            assertTrue(
                "Unexpected discovery request",
                discovery.payload.size >= 2 && discovery.payload[0] == 0.toByte() && discovery.payload[1] == 5.toByte(),
            )
        }
    }
}
