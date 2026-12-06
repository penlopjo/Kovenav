package es.penlopjo.kovenav.mirror

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException

class AutoVersionExchangeTest {
    private fun exchange(frame: ByteArray, output: ByteArrayOutputStream = ByteArrayOutputStream()): AutoVersion =
        AutoVersionExchange.exchange(
            output,
            AutoFrameReader(ByteArrayInputStream(frame), { throw IOException("Unexpected encrypted frame") }),
        )

    private fun response(payload: ByteArray, channel: Int = 0, control: Boolean = false): ByteArray =
        AutoFrameWriter.bulk(channel, control, encrypted = false, payload)

    @Test
    fun exchanges_observed_version_and_flushes_request() {
        var flushed = false
        val output = object : ByteArrayOutputStream() {
            override fun flush() {
                flushed = true
                super.flush()
            }
        }
        val version = exchange(response(byteArrayOf(0, 2, 0, 1, 0, 7, 0, 0)), output)
        assertEquals(AutoVersion(1, 7), version)
        assertArrayEquals(byteArrayOf(0, 3, 0, 6, 0, 1, 0, 1, 0, 1), output.toByteArray())
        assertEquals(true, flushed)
    }

    @Test
    fun version_fields_are_unsigned() {
        val version = exchange(response(byteArrayOf(0, 2, 0x80.toByte(), 0, 0xff.toByte(), 0xff.toByte(), 0, 0)))
        assertEquals(AutoVersion(32768, 65535), version)
    }

    @Test
    fun rejects_eof_malformed_response_and_rejection_status() {
        assertThrows(EOFException::class.java) { exchange(byteArrayOf()) }
        assertThrows(IOException::class.java) { exchange(response(byteArrayOf(0, 2))) }
        assertThrows(IOException::class.java) { exchange(response(byteArrayOf(0, 3, 0, 1, 0, 7, 0, 0))) }
        assertThrows(IOException::class.java) { exchange(response(byteArrayOf(0, 2, 0, 1, 0, 7, 0, 1))) }
        assertThrows(EOFException::class.java) { exchange(byteArrayOf(0, 3, 0, 8, 0, 2)) }
    }

    @Test
    fun rejects_wrong_channel_control_or_encryption() {
        val payload = byteArrayOf(0, 2, 0, 1, 0, 7, 0, 0)
        assertThrows(IOException::class.java) { exchange(response(payload, channel = 1)) }
        assertThrows(IOException::class.java) { exchange(response(payload, control = true)) }
        assertThrows(IOException::class.java) {
            exchange(AutoFrameWriter.bulk(0, control = false, encrypted = true, payload))
        }
    }
}
