package es.penlopjo.kovenav.mirror

import java.io.EOFException
import java.io.IOException
import java.io.OutputStream

internal data class AutoVersion(val major: Int, val minor: Int)

/** Performs only the plaintext version exchange, not authentication or a session. */
internal object AutoVersionExchange {
    private val request = byteArrayOf(0, 1, 0, 1, 0, 1)

    fun exchange(output: OutputStream, reader: AutoFrameReader): AutoVersion {
        output.write(AutoFrameWriter.bulk(0, control = false, encrypted = false, payload = request))
        output.flush()
        val response = reader.readMessage() ?: throw EOFException("EOF waiting for Android Auto version")
        if (response.channel != 0 || response.control || response.encrypted) {
            throw IOException("Unexpected Android Auto version frame")
        }
        val payload = response.payload
        if (payload.size != 8 || unsignedShort(payload, 0) != 2) {
            throw IOException("Invalid Android Auto version response")
        }
        val status = unsignedShort(payload, 6)
        if (status != 0) throw IOException("Android Auto version rejected: status $status")
        return AutoVersion(unsignedShort(payload, 2), unsignedShort(payload, 4))
    }

    private fun unsignedShort(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xff) shl 8) or (bytes[offset + 1].toInt() and 0xff)
}
