package es.penlopjo.kovenav.mirror

import java.io.ByteArrayOutputStream

/** Encodes unsigned protobuf fields used by Android Auto control messages. */
internal object AutoProtoEncoder {
    private const val MAX_FIELD = 0x1fffffff

    fun join(vararg parts: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        parts.forEach { write(it) }
    }.toByteArray()

    fun number(field: Int, value: Long): ByteArray {
        require(value >= 0) { "Android Auto unsigned value is negative" }
        return join(tag(field, 0), varint(value))
    }

    fun signedInt32(field: Int, value: Int): ByteArray =
        join(tag(field, 0), varint(value.toLong()))

    fun blob(field: Int, value: ByteArray): ByteArray =
        join(tag(field, 2), varint(value.size.toLong()), value)

    fun text(field: Int, value: String): ByteArray = blob(field, value.toByteArray(Charsets.UTF_8))

    private fun tag(field: Int, wire: Int): ByteArray {
        require(field in 1..MAX_FIELD) { "Invalid Android Auto field number" }
        return varint((field.toLong() shl 3) or wire.toLong())
    }

    private fun varint(value: Long): ByteArray {
        var remaining = value
        val out = ByteArrayOutputStream()
        do {
            val part = (remaining and 127).toInt()
            remaining = remaining ushr 7
            out.write(part or if (remaining != 0L) 128 else 0)
        } while (remaining != 0L)
        return out.toByteArray()
    }
}
