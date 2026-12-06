package es.penlopjo.kovenav.mirror

import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The standalone session sequence against a fake head-unit server on loopback. */
class AutoStandaloneSessionTest {
    private val password = "test-only-password".toCharArray()

    @Test
    fun runs_the_whole_sequence_and_ends_when_the_server_closes() {
        val working = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        val root = if (File(working, "gradlew.bat").isFile) working else working.parentFile
        val session = File(root, "tmp/jvm/2026-12-06-auto-standalone-session").apply { mkdirs() }
        val dir = Files.createTempDirectory(session.toPath(), "keys-").toFile()
        val keytool = File(System.getProperty("java.home"), "bin/keytool${if (File.separatorChar == '\\') ".exe" else ""}")
        val store = File(dir, "client.p12")
        val process = ProcessBuilder(
            keytool.absolutePath, "-genkeypair", "-alias", "client", "-keyalg", "RSA", "-keysize", "2048",
            "-dname", "CN=client", "-validity", "1", "-storetype", "PKCS12",
            "-keystore", store.absolutePath, "-storepass", String(password), "-keypass", String(password),
            "-noprompt",
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "keytool failed: $output" }
        val keyStore = KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, password) } }
        val clientKey = keyStore.getKey("client", password) as PrivateKey
        val clientCert = keyStore.getCertificate("client") as X509Certificate
        val clientKeys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore, password)
        }
        // Same experimental stance as the bench probe: the server is NOT authenticated.
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        val clientContext = SSLContext.getInstance("TLS").apply {
            init(clientKeys.keyManagers, arrayOf(trustAll), null)
        }
        val serverContext = SSLContext.getInstance("TLS").apply {
            init(clientKeys.keyManagers, arrayOf(trustAll), null)
        }
        val capabilities = AutoProtoEncoder.join(AutoProtoEncoder.number(1, 1))
        val listener = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        listener.soTimeout = 10000
        val worker = Executors.newSingleThreadExecutor()
        // The client runs on the worker so a server-side failure surfaces on this thread.
        val result = worker.submit {
            Socket(InetAddress.getLoopbackAddress(), listener.localPort).use { socket ->
                socket.soTimeout = 10000
                val videos = mutableListOf<ByteArray>()
                val standalone = AutoStandaloneSession(
                    socket.getInputStream(),
                    socket.getOutputStream(),
                    clientContext,
                    capabilities,
                    sensorValue = { AutoProtoEncoder.number(1, 0) },
                    onVideo = { videos.add(it) },
                )
                val messages = standalone.run(System.currentTimeMillis() + 10000)
                assertEquals(1, messages)
                assertEquals(1, videos.size)
                assertArrayEquals(byteArrayOf(7, 8, 9), videos.single())
                assertEquals(AutoSessionPhase.CLOSED, standalone.phase)
            }
        }
        try {
            fakeHeadUnit(listener, serverContext)
            result.get(10, TimeUnit.SECONDS)
        } finally {
            listener.close()
            worker.shutdownNow()
            check(worker.awaitTermination(6, TimeUnit.SECONDS)) { "fake head-unit worker did not stop" }
            Files.deleteIfExists(store.toPath())
            Files.delete(dir.toPath())
        }
    }

    /** Plays the server half: version exchange, TLS, discovery, channel open, video, close. */
    private fun fakeHeadUnit(listener: ServerSocket, context: SSLContext) {
        listener.accept().use { socket ->
            socket.soTimeout = 10000
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            val plaintext = AutoFrameReader(input, { throw IOException("Unexpected encrypted frame") })
            val request = requireNotNull(plaintext.readMessage())
            assertEquals(0, request.channel)
            assertArrayEquals(byteArrayOf(0, 1, 0, 1, 0, 1), request.payload)
            // 8-byte response: leading short 2, version 1.7, status 0.
            output.write(AutoFrameWriter.bulk(0, false, false, byteArrayOf(0, 2, 1, 7, 0, 0, 0, 0)))
            output.flush()
            val engine = context.createSSLEngine().apply {
                useClientMode = false
                enabledProtocols = arrayOf("TLSv1.2")
            }
            AutoTlsHandshake.perform(engine, AutoHandshakeTransport(plaintext, output))
            val tls = AutoTlsFrames(engine)
            val encrypted = AutoFrameReader(input, tls::decrypt)
            // The discovery announcement arrives unencrypted on channel 0.
            val announcement = requireNotNull(plaintext.readMessage())
            assertEquals(0, announcement.channel)
            assertEquals(false, announcement.encrypted)
            assertArrayEquals(byteArrayOf(0, 4, 8, 0), announcement.payload)
            output.write(
                AutoFrameWriter.bulk(0, false, true, tls.encrypt(byteArrayOf(0, 5, 8, 0))),
            )
            output.flush()
            val capabilities = requireNotNull(encrypted.readMessage())
            assertEquals(0, capabilities.channel)
            assertEquals(6, (capabilities.payload[0].toInt() and 255) shl 8 or (capabilities.payload[1].toInt() and 255))
            // Channel 3 opens, then video arrives, then the server closes the session.
            output.write(AutoFrameWriter.bulk(3, true, true, tls.encrypt(byteArrayOf(0, 7))))
            output.flush()
            val opened = requireNotNull(encrypted.readMessage())
            assertEquals(3, opened.channel)
            assertEquals(8, (opened.payload[0].toInt() and 255) shl 8 or (opened.payload[1].toInt() and 255))
            assertTrue(opened.control)
            output.write(
                AutoFrameWriter.bulk(3, false, true, tls.encrypt(byteArrayOf(0x80.toByte(), 0x01, 8, 42))),
            )
            output.flush()
            // Video message id 0 carries an 8-byte timestamp before the payload.
            output.write(
                AutoFrameWriter.bulk(3, false, true, tls.encrypt(byteArrayOf(0, 0) + ByteArray(8) + byteArrayOf(7, 8, 9))),
            )
            output.flush()
            val ack = requireNotNull(encrypted.readMessage())
            assertEquals(3, ack.channel)
            assertEquals(0x80.toByte(), ack.payload[0])
            assertEquals(4.toByte(), ack.payload[1])
        }
    }
}