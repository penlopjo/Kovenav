package es.penlopjo.kovenav.mirror

import java.io.EOFException
import java.io.IOException
import java.io.OutputStream

/** Carries TLS handshake bytes in AAP control messages; it does not authenticate the peer. */
internal class AutoHandshakeTransport(
    private val reader: AutoFrameReader,
    private val output: OutputStream,
) {
    fun send(bytes: ByteArray) {
        require(bytes.isNotEmpty() && bytes.size <= 65533) { "Invalid TLS handshake message size" }
        val payload = byteArrayOf(0, 3) + bytes
        output.write(AutoFrameWriter.bulk(0, control = false, encrypted = false, payload))
        output.flush()
    }

    fun receive(): ByteArray {
        val message = reader.readMessage() ?: throw EOFException("EOF during Android Auto TLS handshake")
        if (message.channel != 0 || message.control || message.encrypted ||
            message.payload.size <= 2 || message.payload[0] != 0.toByte() || message.payload[1] != 3.toByte()
        ) {
            throw IOException("Unexpected Android Auto TLS handshake message")
        }
        return message.payload.copyOfRange(2, message.payload.size)
    }
}
