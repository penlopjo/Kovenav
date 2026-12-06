package es.penlopjo.kovenav.mirror

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory

class AutoTlsIdentityTest {
    private val password = "test-only-password".toCharArray()

    private fun generate(dir: File, alias: String): File {
        val store = File(dir, "$alias.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool${if (File.separatorChar == '\\') ".exe" else ""}")
        val process = ProcessBuilder(
            keytool.absolutePath, "-genkeypair", "-alias", alias, "-keyalg", "RSA", "-keysize", "2048",
            "-dname", "CN=$alias", "-validity", "1", "-storetype", "PKCS12",
            "-keystore", store.absolutePath, "-storepass", String(password), "-keypass", String(password),
            "-noprompt",
        ).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { "keytool failed: $output" }
        return store
    }

    private fun store(file: File): KeyStore = KeyStore.getInstance("PKCS12").apply {
        file.inputStream().use { load(it, password) }
    }

    private fun sslServer(server: KeyStore, trustedClient: X509Certificate): SSLContext {
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply {
            init(server, password)
        }
        val trust = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            setCertificateEntry("client", trustedClient)
        }
        val managers = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(trust)
        }
        return SSLContext.getInstance("TLS").apply { init(keys.keyManagers, managers.trustManagers, null) }
    }

    @Test
    fun accepts_only_the_independently_pinned_server_with_client_identity() {
        val working = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        val root = if (File(working, "gradlew.bat").isFile) working else working.parentFile
        val session = File(root, "tmp/jvm/2026-12-06-auto-tls-identity").apply { mkdirs() }
        val dir = Files.createTempDirectory(session.toPath(), "keys-").toFile()
        try {
            val clientFile = generate(dir, "client")
            val serverFile = generate(dir, "server")
            val otherFile = generate(dir, "other")
            val clientCert = store(clientFile).getCertificate("client") as X509Certificate
            val serverCert = store(serverFile).getCertificate("server") as X509Certificate
            val otherCert = store(otherFile).getCertificate("other") as X509Certificate
            val server = sslServer(store(serverFile), clientCert)
            val good = clientFile.inputStream().use { AutoTlsIdentity.create(it, password, serverCert) }
            val bad = clientFile.inputStream().use { AutoTlsIdentity.create(it, password, otherCert) }
            val wrongClient = otherFile.inputStream().use { AutoTlsIdentity.create(it, password, serverCert) }
            assertArrayEquals(byteArrayOf(42), handshake(server, good))
            assertThrows(IOException::class.java) { handshake(server, bad) }
            assertThrows(IOException::class.java) { handshake(server, wrongClient) }
            aapHandshake(server, good)
            aapHandshake(server, good, fragment = true)
            assertThrows(IOException::class.java) { aapHandshake(server, bad) }
            assertThrows(IOException::class.java) { aapHandshake(server, wrongClient) }
            assertThrows(IOException::class.java) {
                clientFile.inputStream().use { AutoTlsIdentity.create(it, "incorrect".toCharArray(), serverCert) }
            }
            val empty = KeyStore.getInstance("PKCS12").apply { load(null, password) }
            val bytes = ByteArrayOutputStream().apply { empty.store(this, password) }.toByteArray()
            assertThrows(IllegalArgumentException::class.java) {
                AutoTlsIdentity.create(ByteArrayInputStream(bytes), password, serverCert)
            }
        } finally {
            Files.deleteIfExists(File(dir, "client.p12").toPath())
            Files.deleteIfExists(File(dir, "server.p12").toPath())
            Files.deleteIfExists(File(dir, "other.p12").toPath())
            Files.delete(dir.toPath())
        }
    }

    private fun aapHandshake(server: SSLContext, client: SSLContext, fragment: Boolean = false) {
        val listener = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        listener.soTimeout = 5000
        val worker = Executors.newSingleThreadExecutor()
        val result = worker.submit {
            listener.accept().use { socket ->
                socket.soTimeout = 5000
                val engine = server.createSSLEngine().apply {
                    useClientMode = false
                    needClientAuth = true
                    enabledProtocols = arrayOf("TLSv1.2")
                }
                AutoTlsHandshake.perform(engine, transport(socket, fragment))
            }
        }
        try {
            Socket(InetAddress.getLoopbackAddress(), listener.localPort).use { socket ->
                socket.soTimeout = 5000
                val engine = client.createSSLEngine().apply {
                    useClientMode = true
                    enabledProtocols = arrayOf("TLSv1.2")
                }
                AutoTlsHandshake.perform(engine, transport(socket, fragment))
                result.get(6, TimeUnit.SECONDS)
            }
        } finally {
            listener.close()
            worker.shutdownNow()
            check(worker.awaitTermination(6, TimeUnit.SECONDS)) { "TLS test worker did not stop" }
        }
    }

    private fun transport(socket: Socket, fragment: Boolean): AutoHandshakeTransport {
        val output = socket.getOutputStream()
        val target = if (!fragment) output else object : OutputStream() {
            override fun write(value: Int) = output.write(value)
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                check(length >= 7 && bytes[offset] == 0.toByte() && bytes[offset + 1] == 3.toByte())
                var pos = offset + 6
                val end = offset + length
                while (pos < end) {
                    val next = minOf(pos + 37, end)
                    val payload = byteArrayOf(0, 3) + bytes.copyOfRange(pos, next)
                    output.write(AutoFrameWriter.bulk(0, false, false, payload))
                    pos = next
                }
            }
            override fun flush() = output.flush()
        }
        return AutoHandshakeTransport(
            AutoFrameReader(socket.getInputStream(), { throw IOException("Unexpected encrypted AAP frame") }),
            target,
        )
    }

    private fun handshake(server: SSLContext, client: SSLContext): ByteArray {
        val listener = server.serverSocketFactory.createServerSocket(0, 1, InetAddress.getLoopbackAddress()) as SSLServerSocket
        listener.needClientAuth = true
        listener.soTimeout = 5000
        listener.enabledProtocols = arrayOf("TLSv1.2")
        val worker = Executors.newSingleThreadExecutor()
        val result = worker.submit {
            (listener.accept() as SSLSocket).use {
                it.soTimeout = 5000
                it.startHandshake()
                it.outputStream.write(42)
            }
        }
        try {
            (client.socketFactory.createSocket(InetAddress.getLoopbackAddress(), listener.localPort) as SSLSocket).use {
                it.soTimeout = 5000
                it.enabledProtocols = arrayOf("TLSv1.2")
                it.startHandshake()
                return byteArrayOf(it.inputStream.read().toByte())
            }
        } finally {
            listener.close()
            try {
                result.get(6, TimeUnit.SECONDS)
            } catch (_: java.util.concurrent.ExecutionException) {
                // The server also fails the handshake when the client rejects its certificate.
            } finally {
                worker.shutdownNow()
            }
        }
    }
}
