package es.penlopjo.kovenav.mirror

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLException
import javax.net.ssl.TrustManagerFactory
import javax.security.auth.x500.X500Principal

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
            val clientKey = store(clientFile).getKey("client", password) as PrivateKey
            val clientChain = arrayOf(clientCert)
            val clientManager = AutoClientKeyManager(clientKey, clientChain)
            val alias = requireNotNull(clientManager.chooseEngineClientAlias(arrayOf("RSA"), null, null))
            org.junit.Assert.assertNull(clientManager.chooseEngineClientAlias(arrayOf("EC"), null, null))
            org.junit.Assert.assertNull(
                clientManager.chooseEngineClientAlias(arrayOf("RSA"), arrayOf(X500Principal("CN=untrusted")), null),
            )
            org.junit.Assert.assertEquals(alias, clientManager.chooseClientAlias(arrayOf("RSA"), arrayOf(clientCert.issuerX500Principal), null))
            org.junit.Assert.assertSame(clientKey, clientManager.getPrivateKey(alias))
            org.junit.Assert.assertNull(clientManager.getPrivateKey("other"))
            val exposedChain = requireNotNull(clientManager.getCertificateChain(alias))
            exposedChain[0] = otherCert
            org.junit.Assert.assertEquals(clientCert, clientManager.getCertificateChain(alias)!![0])
            assertThrows(IllegalArgumentException::class.java) { AutoClientKeyManager(clientKey, emptyArray()) }
            val server = sslServer(store(serverFile), clientCert)
            val good = clientFile.inputStream().use { AutoTlsIdentity.create(it, password, serverCert) }
            val bad = clientFile.inputStream().use { AutoTlsIdentity.create(it, password, otherCert) }
            val wrongClient = otherFile.inputStream().use { AutoTlsIdentity.create(it, password, serverCert) }
            val managed = AutoTlsIdentity.create(clientKey, clientChain, serverCert)
            assertArrayEquals(byteArrayOf(42), handshake(server, good))
            assertArrayEquals(byteArrayOf(42), handshake(server, managed))
            assertThrows(IOException::class.java) { handshake(server, bad) }
            assertThrows(IOException::class.java) { handshake(server, wrongClient) }
            aapHandshake(server, good)
            aapHandshake(server, managed)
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
                val tls = AutoTlsFrames(engine)
                val reader = AutoFrameReader(socket.getInputStream(), tls::decrypt)
                val message = requireNotNull(reader.readMessage())
                assertEquals(2, message.channel)
                assertArrayEquals(byteArrayOf(0, 7, 42), message.payload)
                socket.getOutputStream().write(
                    AutoFrameWriter.bulk(2, true, true, tls.encrypt(byteArrayOf(0, 8, 24))),
                )
                socket.getOutputStream().flush()
                val fragmented = requireNotNull(reader.readMessage())
                assertEquals(3, fragmented.channel)
                assertArrayEquals(ByteArray(32768) { (it % 251).toByte() }, fragmented.payload)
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
                val tls = AutoTlsFrames(engine)
                val reader = AutoFrameReader(socket.getInputStream(), tls::decrypt)
                socket.getOutputStream().write(
                    AutoFrameWriter.bulk(2, true, true, tls.encrypt(byteArrayOf(0, 7, 42))),
                )
                socket.getOutputStream().flush()
                assertArrayEquals(byteArrayOf(0, 8, 24), requireNotNull(reader.readMessage()).payload)
                val large = ByteArray(32768) { (it % 251).toByte() }
                assertThrows(IllegalArgumentException::class.java) { tls.encrypt(large) }
                val first = tls.encrypt(large.copyOfRange(0, 16384))
                val last = tls.encrypt(large.copyOfRange(16384, large.size))
                val output = socket.getOutputStream()
                output.write(byteArrayOf(3, 9, (first.size shr 8).toByte(), first.size.toByte(), 0, 0, -128, 0))
                output.write(first)
                output.write(byteArrayOf(3, 10, (last.size shr 8).toByte(), last.size.toByte()))
                output.write(last)
                output.flush()
                assertThrows(SSLException::class.java) { tls.decrypt(byteArrayOf(23, 3, 3)) }
                assertThrows(SSLException::class.java) { tls.encrypt(byteArrayOf(0, 1)) }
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
