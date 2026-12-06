package es.penlopjo.kovenav.mirror

import java.io.IOException

/** Parsers for the two message bodies observed in the isolated Android Auto probe. */
internal object AutoChannelMessages {
    private const val MAX_BINDING_CODES = 4096

    fun bindingCodes(body: ByteArray): List<Long> {
        val input = AutoProtoInput(body)
        val result = mutableListOf<Long>()
        fun add(value: Long) {
            if (value !in 0..0xffffffffL || result.size == MAX_BINDING_CODES) {
                throw IOException("Invalid Android Auto binding code")
            }
            result.add(value)
        }
        while (input.hasRemaining()) {
            val (field, wire) = input.tag()
            if (field == 1 && wire == 0) {
                add(input.varint())
            } else if (field == 1 && wire == 2) {
                val packed = input.bytes()
                while (packed.hasRemaining()) add(packed.varint())
            } else if (field == 1) {
                throw IOException("Invalid Android Auto binding field")
            } else {
                input.skip(wire)
            }
        }
        return result
    }

    fun videoSessionId(body: ByteArray): Long {
        val input = AutoProtoInput(body)
        var session: Long? = null
        while (input.hasRemaining()) {
            val (field, wire) = input.tag()
            if (field == 1) {
                if (wire != 0) throw IOException("Invalid Android Auto session field")
                val value = input.varint()
                if (value !in 0..0xffffffffL) throw IOException("Invalid Android Auto session ID")
                session = value
            } else {
                input.skip(wire)
            }
        }
        return session ?: throw IOException("Missing Android Auto session ID")
    }
}

private class AutoProtoInput(
    private val data: ByteArray,
    private var offset: Int = 0,
    private val end: Int = data.size,
) {
    fun hasRemaining(): Boolean = offset < end

    fun varint(): Long {
        var result = 0L
        for (index in 0..9) {
            if (!hasRemaining()) throw IOException("Truncated Android Auto varint")
            val byte = data[offset++].toInt() and 0xff
            if (index == 9 && byte > 1) throw IOException("Android Auto varint overflow")
            result = result or ((byte and 0x7f).toLong() shl (index * 7))
            if (byte and 0x80 == 0) return result
        }
        throw IOException("Invalid Android Auto varint")
    }

    fun tag(): Pair<Int, Int> {
        val tag = varint()
        if (tag <= 0 || tag > 0xffffffffL || tag ushr 3 == 0L) {
            throw IOException("Invalid Android Auto field tag")
        }
        return (tag ushr 3).toInt() to (tag.toInt() and 7)
    }

    fun bytes(): AutoProtoInput {
        val length = varint()
        if (length < 0 || length > end - offset) throw IOException("Invalid Android Auto field length")
        val start = offset
        offset += length.toInt()
        return AutoProtoInput(data, start, offset)
    }

    fun skip(wire: Int) {
        when (wire) {
            0 -> varint()
            1 -> skipBytes(8)
            2 -> bytes()
            5 -> skipBytes(4)
            else -> throw IOException("Unsupported Android Auto wire type")
        }
    }

    private fun skipBytes(count: Int) {
        if (end - offset < count) throw IOException("Truncated Android Auto field")
        offset += count
    }
}
