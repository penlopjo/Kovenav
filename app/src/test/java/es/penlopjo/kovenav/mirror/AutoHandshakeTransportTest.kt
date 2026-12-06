package es.penlopjo.kovenav.mirror

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException

class AutoHandshakeTransportTest {
    private fun transport(input: ByteArray, output: ByteArrayOutputStream = ByteArrayOutputStream()) =
        AutoHandshakeTransport(
            AutoFrameReader(ByteArrayInputStream(input), { throw IOException("Unexpected encrypted frame") }),
            output,
        )

    @Test
    fun sends_tls_bytes_in_plaintext_control_channel_and_flushes() {
        var flushed = false
        val output = object : ByteArrayOutputStream() {
            override fun flush() {
                flushed = true
            }
        }
        transport(byteArrayOf(), output).send(byteArrayOf(22, 3, 3))
        assertArrayEquals(byteArrayOf(0, 3, 0, 5, 0, 3, 22, 3, 3), output.toByteArray())
        assertTrue(flushed)
    }

    @Test
    fun receives_tls_bytes_from_aap_frame() {
        val frame = AutoFrameWriter.bulk(0, false, false, byteArrayOf(0, 3, 22, 3, 3))
        assertArrayEquals(byteArrayOf(22, 3, 3), transport(frame).receive())
    }

    @Test
    fun rejects_bad_messages_and_truncated_frames() {
        assertThrows(EOFException::class.java) { transport(byteArrayOf()).receive() }
        assertThrows(EOFException::class.java) { transport(byteArrayOf(0, 3, 0, 3, 0)).receive() }
        for (frame in listOf(
            AutoFrameWriter.bulk(1, false, false, byteArrayOf(0, 3, 1)),
            AutoFrameWriter.bulk(0, true, false, byteArrayOf(0, 3, 1)),
            AutoFrameWriter.bulk(0, false, true, byteArrayOf(0, 3, 1)),
            AutoFrameWriter.bulk(0, false, false, byteArrayOf(0, 4, 1)),
            AutoFrameWriter.bulk(0, false, false, byteArrayOf(0, 3)),
        )) {
            assertThrows(IOException::class.java) { transport(frame).receive() }
        }
    }

    @Test
    fun enforces_frame_payload_limit() {
        val output = ByteArrayOutputStream()
        val transport = transport(byteArrayOf(), output)
        assertThrows(IllegalArgumentException::class.java) { transport.send(byteArrayOf()) }
        assertThrows(IllegalArgumentException::class.java) { transport.send(ByteArray(65534)) }
        transport.send(ByteArray(65533))
        val frame = output.toByteArray()
        assertTrue(frame.size == 65539)
        assertArrayEquals(byteArrayOf(0, 3, -1, -1, 0, 3), frame.copyOfRange(0, 6))
    }
}
