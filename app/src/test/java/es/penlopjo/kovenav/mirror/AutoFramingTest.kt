package es.penlopjo.kovenav.mirror

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

class AutoFramingTest {
    private fun reader(bytes: ByteArray, decrypt: (ByteArray) -> ByteArray = { it }): AutoFrameReader {
        val source = object : InputStream() {
            private val input = ByteArrayInputStream(bytes)
            override fun read(): Int = input.read()
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                input.read(buffer, offset, minOf(length, 1))
        }
        return AutoFrameReader(source, decrypt)
    }

    private fun frame(channel: Int, flags: Int, data: ByteArray, total: Int? = null): ByteArray =
        ByteArrayOutputStream().apply {
            write(channel)
            write(flags)
            write(data.size shr 8)
            write(data.size)
            if (total != null) {
                write(total ushr 24)
                write(total ushr 16)
                write(total ushr 8)
                write(total)
            }
            write(data)
        }.toByteArray()

    @Test
    fun reads_bulk_frames_across_short_reads() {
        val payload = byteArrayOf(0, 5, 42)
        val stream = reader(AutoFrameWriter.bulk(0, false, false, payload))
        val message = stream.readMessage()!!
        assertEquals(0, message.channel)
        assertArrayEquals(payload, message.payload)
        assertNull(stream.readMessage())
    }

    @Test
    fun decrypts_fragments_independently_and_handles_interleaved_channels() {
        val encrypted = frame(3, 0x09, byteArrayOf(10, 11), 4) +
            frame(1, 0x0f, byteArrayOf(5, 6)) +
            frame(3, 0x0a, byteArrayOf(12, 13))
        var calls = 0
        val stream = reader(encrypted) { data ->
            calls++
            data.map { (it.toInt() - 10).toByte() }.toByteArray()
        }
        val control = stream.readMessage()!!
        assertEquals(1, control.channel)
        assertTrue(control.control)
        val video = stream.readMessage()!!
        assertEquals(3, video.channel)
        assertArrayEquals(byteArrayOf(0, 1, 2, 3), video.payload)
        assertEquals(3, calls)
        assertNull(stream.readMessage())
    }

    @Test
    fun rejects_truncation_and_invalid_fragment_sequences() {
        assertThrows(EOFException::class.java) { reader(byteArrayOf(0)).readMessage() }
        assertThrows(EOFException::class.java) { reader(frame(3, 1, byteArrayOf(0), 4)).readMessage() }
        assertThrows(IOException::class.java) { reader(frame(3, 2, byteArrayOf(0, 1))).readMessage() }
        assertThrows(IOException::class.java) {
            reader(frame(3, 1, byteArrayOf(0), 4) + frame(3, 2, byteArrayOf(1))).readMessage()
        }
        assertThrows(IOException::class.java) {
            reader(frame(3, 1, byteArrayOf(0), 4) + frame(3, 6, byteArrayOf(1, 2, 3))).readMessage()
        }
        assertThrows(IOException::class.java) { reader(frame(3, 1, byteArrayOf(0), Int.MAX_VALUE)).readMessage() }
    }

    @Test
    fun enforces_fragment_sizes_and_aggregate_reservation() {
        val first = frame(3, 1, byteArrayOf(0), 4)
        assertThrows(IOException::class.java) {
            reader(first + frame(3, 0, byteArrayOf(1, 2, 3))).readMessage()
        }
        assertThrows(IOException::class.java) {
            reader(first + frame(3, 2, byteArrayOf(1, 2, 3, 4))).readMessage()
        }
        assertThrows(IOException::class.java) { reader(first + first).readMessage() }
        val interleaved = first + frame(4, 1, byteArrayOf(0), 4)
        val limited = AutoFrameReader(ByteArrayInputStream(interleaved), { it }, 4, 4)
        assertThrows(IOException::class.java) { limited.readMessage() }

        val stream = reader(first + frame(3, 0, byteArrayOf(1)) + frame(3, 2, byteArrayOf(2, 3)))
        assertArrayEquals(byteArrayOf(0, 1, 2, 3), stream.readMessage()!!.payload)
    }

    @Test
    fun writer_preserves_wire_header_and_checks_limits() {
        assertArrayEquals(
            byteArrayOf(3, 0x0f, 0, 2, 8, 0),
            AutoFrameWriter.bulk(3, true, true, byteArrayOf(8, 0)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            AutoFrameWriter.bulk(256, false, false, byteArrayOf())
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutoFrameWriter.bulk(0, false, false, ByteArray(65536))
        }
    }
}
