package es.penlopjo.kovenav.mirror

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AutoProtoEncoderTest {
    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun encodes_unsigned_values_and_high_field_tags() {
        assertArrayEquals(bytes(8, 0), AutoProtoEncoder.number(1, 0))
        assertArrayEquals(bytes(8, 127), AutoProtoEncoder.number(1, 127))
        assertArrayEquals(bytes(8, 0x80, 1), AutoProtoEncoder.number(1, 128))
        assertArrayEquals(bytes(8, 0xff, 0xff, 0xff, 0xff, 15), AutoProtoEncoder.number(1, 0xffffffffL))
        assertArrayEquals(
            bytes(0xf8, 0xff, 0xff, 0xff, 0x0f, 1),
            AutoProtoEncoder.number(0x1fffffff, 1),
        )
    }

    @Test
    fun encodes_nested_fields_text_and_long_lengths() {
        assertArrayEquals(bytes(18, 2, 0xc3, 0xb1), AutoProtoEncoder.text(2, "ñ"))
        val longValue = ByteArray(128) { it.toByte() }
        assertArrayEquals(
            bytes(26, 0x80, 1) + longValue,
            AutoProtoEncoder.blob(3, longValue),
        )
        val nested = AutoProtoEncoder.blob(2, AutoProtoEncoder.number(1, 300))
        assertArrayEquals(bytes(18, 3, 8, 0xac, 2), nested)
        assertArrayEquals(byteArrayOf(), AutoProtoEncoder.join())
    }

    @Test
    fun round_trips_observed_binding_and_session_values() {
        val body = AutoProtoEncoder.join(
            AutoProtoEncoder.number(1, 3),
            AutoProtoEncoder.number(1, 0xffffffffL),
        )
        assertEquals(listOf(3L, 0xffffffffL), AutoChannelMessages.bindingCodes(body))
        assertEquals(0xffffffffL, AutoChannelMessages.videoSessionId(body))
        assertThrows(IOException::class.java) {
            AutoChannelMessages.videoSessionId(AutoProtoEncoder.number(1, 0x100000000L))
        }
    }

    @Test
    fun rejects_invalid_field_numbers_and_negative_values() {
        for (field in listOf(-1, 0, 0x20000000)) {
            assertThrows(IllegalArgumentException::class.java) { AutoProtoEncoder.number(field, 1) }
            assertThrows(IllegalArgumentException::class.java) { AutoProtoEncoder.blob(field, byteArrayOf()) }
        }
        assertThrows(IllegalArgumentException::class.java) { AutoProtoEncoder.number(1, -1) }
    }
}
