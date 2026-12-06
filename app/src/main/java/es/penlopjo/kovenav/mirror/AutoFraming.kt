package es.penlopjo.kovenav.mirror

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

internal data class AutoMessage(
    val channel: Int,
    val control: Boolean,
    val encrypted: Boolean,
    val payload: ByteArray,
)

/** Reassembles AAP frames after each encrypted fragment has been decrypted. */
internal class AutoFrameReader(
    input: InputStream,
    private val decrypt: (ByteArray) -> ByteArray,
    private val maxMessageBytes: Int = 2 * 1024 * 1024,
    private val maxPendingBytes: Int = 4 * 1024 * 1024,
) {
    private data class Pending(
        val total: Int,
        val control: Boolean,
        val encrypted: Boolean,
        val bytes: ByteArrayOutputStream,
    )

    private val input = DataInputStream(input)
    private val pending = mutableMapOf<Int, Pending>()
    private var reserved = 0

    init {
        require(maxMessageBytes >= 2 && maxPendingBytes >= maxMessageBytes)
    }

    /** Returns null only for a clean EOF between complete messages. */
    fun readMessage(): AutoMessage? {
        while (true) {
            val channel = input.read()
            if (channel < 0) {
                if (pending.isNotEmpty()) throw EOFException("EOF during fragmented message")
                return null
            }
            val flags = input.readUnsignedByte()
            if (flags and 0xf0 != 0) throw IOException("Unsupported frame flags")
            val frameType = flags and 3
            val control = flags and 4 != 0
            val encrypted = flags and 8 != 0
            val length = input.readUnsignedShort()
            val total = if (frameType == 1) input.readInt().toLong() and 0xffffffffL else null
            if (total != null && (total < 2 || total > maxMessageBytes)) {
                throw IOException("Invalid fragmented message size: $total")
            }
            val encoded = ByteArray(length)
            input.readFully(encoded)
            val fragment = if (encrypted) decrypt(encoded) else encoded
            val existing = pending[channel]
            when (frameType) {
                3 -> {
                    if (existing != null) throw IOException("Bulk frame interrupts fragmented message")
                    if (fragment.size !in 2..maxMessageBytes) throw IOException("Invalid message size")
                    return AutoMessage(channel, control, encrypted, fragment)
                }
                1 -> {
                    if (existing != null) throw IOException("Overlapping fragmented messages")
                    val expected = checkNotNull(total).toInt()
                    if (expected > maxPendingBytes - reserved) throw IOException("Fragment budget exceeded")
                    if (fragment.size >= expected) throw IOException("Invalid first fragment size")
                    val bytes = ByteArrayOutputStream(minOf(expected, 65536))
                    bytes.write(fragment)
                    pending[channel] = Pending(expected, control, encrypted, bytes)
                    reserved += expected
                }
                else -> {
                    val message = existing ?: throw IOException("Fragment without first frame")
                    if (message.control != control || message.encrypted != encrypted) {
                        throw IOException("Fragment flags changed")
                    }
                    if (fragment.size > message.total - message.bytes.size()) {
                        throw IOException("Fragment exceeds declared message size")
                    }
                    message.bytes.write(fragment)
                    if (frameType == 2) {
                        if (message.bytes.size() != message.total) throw IOException("Incomplete final fragment")
                        pending.remove(channel)
                        reserved -= message.total
                        return AutoMessage(channel, control, encrypted, message.bytes.toByteArray())
                    }
                    if (message.bytes.size() == message.total) throw IOException("Missing final fragment")
                }
            }
        }
    }
}

internal object AutoFrameWriter {
    /** Encodes an unfragmented frame; encrypted payloads must already be encrypted. */
    fun bulk(channel: Int, control: Boolean, encrypted: Boolean, payload: ByteArray): ByteArray {
        require(channel in 0..255)
        require(payload.size <= 65535)
        val flags = 3 or (if (control) 4 else 0) or (if (encrypted) 8 else 0)
        return byteArrayOf(channel.toByte(), flags.toByte(), (payload.size shr 8).toByte(), payload.size.toByte()) +
            payload
    }
}
