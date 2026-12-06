package es.penlopjo.kovenav.mirror

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLException

/** Encrypts or decrypts a complete AAP fragment using an already-authenticated TLS 1.2 engine. */
internal class AutoTlsFrames(private val engine: SSLEngine) {
    private var failed = false

    init {
        require(engine.handshakeStatus == SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING)
        require(engine.session.protocol == "TLSv1.2")
    }

    @Synchronized
    fun encrypt(plain: ByteArray): ByteArray {
        require(plain.isNotEmpty() && plain.size <= MAX_PLAINTEXT) { "Invalid TLS fragment size" }
        ensureUsable()
        val source = ByteBuffer.wrap(plain)
        val target = ByteBuffer.allocate(MAX_FRAME)
        while (source.hasRemaining()) {
            val result = try {
                engine.wrap(source, target)
            } catch (error: SSLException) {
                failed = true
                throw error
            }
            checkResult(result, "wrap")
            if (result.bytesConsumed() == 0) fail("TLS wrap made no progress")
        }
        target.flip()
        return ByteArray(target.remaining()).also(target::get)
    }

    @Synchronized
    fun decrypt(encrypted: ByteArray): ByteArray {
        require(encrypted.isNotEmpty() && encrypted.size <= MAX_FRAME) { "Invalid encrypted TLS fragment size" }
        ensureUsable()
        val source = ByteBuffer.wrap(encrypted)
        val target = ByteBuffer.allocate(MAX_FRAME)
        while (source.hasRemaining()) {
            val result = try {
                engine.unwrap(source, target)
            } catch (error: SSLException) {
                failed = true
                throw error
            }
            checkResult(result, "unwrap")
            if (result.bytesConsumed() == 0) fail("TLS unwrap made no progress")
        }
        target.flip()
        return ByteArray(target.remaining()).also(target::get)
    }

    private fun ensureUsable() {
        if (failed || engine.handshakeStatus != SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING) {
            fail("TLS session is not ready")
        }
    }

    private fun checkResult(result: SSLEngineResult, operation: String) {
        if (result.status != SSLEngineResult.Status.OK ||
            result.handshakeStatus != SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING
        ) fail("TLS $operation failed: ${result.status}, ${result.handshakeStatus}")
    }

    private fun fail(message: String): Nothing {
        failed = true
        throw SSLException(message)
    }

    private companion object {
        const val MAX_PLAINTEXT = 16384
        const val MAX_FRAME = 65535
    }
}
