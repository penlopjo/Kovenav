package es.penlopjo.kovenav.mirror

import java.io.ByteArrayOutputStream

/** Incremental Annex-B parser. A picture may contain several slices and TCP may split any byte. */
internal class H264AccessUnits {
    private val nal = ByteArrayOutputStream()
    private val picture = ByteArrayOutputStream()
    private var zeros = 0
    private var started = false
    private var hasSlice = false
    private var hasIdr = false
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var synchronized = false

    fun feed(bytes: ByteArray, count: Int, emit: (ByteArray) -> Unit) {
        require(count in 0..bytes.size)
        for (i in 0 until count) {
            val value = bytes[i].toInt() and 0xff
            if (value == 0) {
                zeros++
                check(zeros <= MAX_UNIT) { "flujo H.264 demasiado grande" }
                continue
            }
            if (value == 1 && zeros >= 2) {
                if (started && nal.size() > 0) consumeNal(nal.toByteArray(), emit)
                nal.reset()
                started = true
                zeros = 0
                continue
            }
            if (started) {
                check(nal.size() + zeros + 1 <= MAX_UNIT) { "NAL H.264 demasiado grande" }
                repeat(zeros) { nal.write(0) }
                nal.write(value)
            }
            zeros = 0
        }
    }

    /** The last SPS body seen (start code stripped), for the decoder to read its picture size. */
    fun sps(): ByteArray? = sps

    private fun consumeNal(data: ByteArray, emit: (ByteArray) -> Unit) {
        val type = data[0].toInt() and 0x1f
        val slice = type == 1 || type == 5
        if (hasSlice && ((slice && firstMacroblock(data) == 0) || type in 6..9)) {
            flush(emit)
        }
        when (type) {
            7 -> sps = data
            8 -> pps = data
        }
        if (slice) {
            hasSlice = true
            if (type == 5) hasIdr = true
        }
        check(picture.size() + data.size + 4 <= MAX_UNIT) { "imagen H.264 demasiado grande" }
        picture.write(START)
        picture.write(data)
    }

    private fun flush(emit: (ByteArray) -> Unit) {
        val parameterSps = sps
        val parameterPps = pps
        if (!synchronized && hasIdr && parameterSps != null && parameterPps != null) {
            val prefix = ByteArrayOutputStream()
            prefix.write(START)
            prefix.write(parameterSps)
            prefix.write(START)
            prefix.write(parameterPps)
            prefix.write(picture.toByteArray())
            emit(prefix.toByteArray())
            synchronized = true
        } else if (synchronized) {
            emit(picture.toByteArray())
        }
        picture.reset()
        hasSlice = false
        hasIdr = false
    }

    private fun firstMacroblock(data: ByteArray): Int {
        require(data.size >= 2) { "slice H.264 incompleto" }
        var bit = 8
        var leadingZeros = 0
        fun readBit(): Int {
            require(bit < data.size * 8) { "slice H.264 incompleto" }
            return (data[bit / 8].toInt() shr (7 - bit++ % 8)) and 1
        }
        while (readBit() == 0) {
            leadingZeros++
            require(leadingZeros <= 30) { "slice H.264 invalido" }
        }
        var value = 0
        repeat(leadingZeros) { value = (value shl 1) or readBit() }
        return (1 shl leadingZeros) - 1 + value
    }

    companion object {
        private const val MAX_UNIT = 4 * 1024 * 1024
        private val START = byteArrayOf(0, 0, 0, 1)
    }
}
