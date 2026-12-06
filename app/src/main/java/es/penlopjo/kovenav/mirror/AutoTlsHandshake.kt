package es.penlopjo.kovenav.mirror

import java.io.IOException
import java.nio.ByteBuffer
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLException

/** Drives TLS over AAP; the caller must set transport timeouts and close it on failure. */
internal object AutoTlsHandshake {
    private const val MAX_BUFFER = 256 * 1024
    private const val MAX_STEPS = 4096
    private const val MAX_FRAME_DATA = 65533

    fun perform(engine: SSLEngine, transport: AutoHandshakeTransport) {
        val incoming = ByteBuffer.allocate(MAX_BUFFER)
        val outgoing = ByteBuffer.allocate(MAX_BUFFER)
        val application = ByteBuffer.allocate(MAX_BUFFER)
        val empty = ByteBuffer.allocate(0)
        engine.beginHandshake()
        repeat(MAX_STEPS) {
            when (engine.handshakeStatus) {
                SSLEngineResult.HandshakeStatus.NEED_TASK -> {
                    var ran = false
                    while (true) {
                        val task = engine.delegatedTask ?: break
                        ran = true
                        task.run()
                    }
                    if (!ran) throw SSLException("TLS requested a missing delegated task")
                }
                SSLEngineResult.HandshakeStatus.NEED_WRAP -> {
                    outgoing.clear()
                    val result = engine.wrap(empty, outgoing)
                    if (result.status != SSLEngineResult.Status.OK) {
                        throw SSLException("TLS handshake wrap failed: ${result.status}")
                    }
                    if (result.bytesProduced() == 0 &&
                        result.handshakeStatus == SSLEngineResult.HandshakeStatus.NEED_WRAP
                    ) throw SSLException("TLS handshake wrap made no progress")
                    outgoing.flip()
                    while (outgoing.hasRemaining()) {
                        val bytes = ByteArray(minOf(outgoing.remaining(), MAX_FRAME_DATA))
                        outgoing.get(bytes)
                        transport.send(bytes)
                    }
                }
                SSLEngineResult.HandshakeStatus.NEED_UNWRAP -> {
                    if (incoming.position() == 0) append(incoming, transport.receive())
                    incoming.flip()
                    application.clear()
                    val result = engine.unwrap(incoming, application)
                    incoming.compact()
                    if (result.bytesProduced() != 0) throw SSLException("Unexpected TLS application data during handshake")
                    when (result.status) {
                        SSLEngineResult.Status.OK -> {
                            if (result.bytesConsumed() == 0 &&
                                result.handshakeStatus == SSLEngineResult.HandshakeStatus.NEED_UNWRAP
                            ) append(incoming, transport.receive())
                        }
                        SSLEngineResult.Status.BUFFER_UNDERFLOW -> append(incoming, transport.receive())
                        else -> throw SSLException("TLS handshake unwrap failed: ${result.status}")
                    }
                }
                SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING -> {
                    if (incoming.position() != 0) throw SSLException("Unconsumed TLS handshake data")
                    return
                }
                SSLEngineResult.HandshakeStatus.FINISHED -> {
                    if (incoming.position() != 0) throw SSLException("Unconsumed TLS handshake data")
                    return
                }
                else -> throw SSLException("Unsupported TLS handshake state")
            }
        }
        throw SSLException("TLS handshake step limit exceeded")
    }

    private fun append(buffer: ByteBuffer, bytes: ByteArray) {
        if (bytes.size > buffer.remaining()) throw IOException("TLS handshake buffer limit exceeded")
        buffer.put(bytes)
    }
}
