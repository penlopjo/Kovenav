package es.penlopjo.kovenav.mirror

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class AutoChannelMessagesTest {
    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun parses_unpacked_and_packed_bindings_in_order() {
        assertEquals(
            listOf(3L, 4L, 300L, 4294967295L),
            AutoChannelMessages.bindingCodes(bytes(8, 3, 10, 3, 4, 0xac, 2, 8, 0xff, 0xff, 0xff, 0xff, 15)),
        )
        assertEquals(emptyList<Long>(), AutoChannelMessages.bindingCodes(byteArrayOf()))
    }

    @Test
    fun skips_unknown_fields_without_losing_known_fields() {
        val body = bytes(
            16, 1, 25, 1, 2, 3, 4, 5, 6, 7, 8,
            34, 2, 99, 98, 45, 1, 2, 3, 4, 8, 42,
        )
        assertEquals(listOf(42L), AutoChannelMessages.bindingCodes(body))
        assertEquals(42L, AutoChannelMessages.videoSessionId(body))
        assertEquals(7L, AutoChannelMessages.videoSessionId(bytes(8, 5, 8, 7)))
    }

    @Test
    fun rejects_malformed_fields_and_values() {
        val invalid = listOf(
            bytes(0), bytes(8, 0x80), bytes(10, 2, 0x80, 1, 0),
            bytes(10, 1, 0x80, 8, 1), bytes(8, 0xff, 0xff, 0xff, 0xff, 16),
            bytes(11), bytes(13, 1, 2, 3, 4), bytes(16, 0x80),
            bytes(18, 3, 1), bytes(25, 1, 2), bytes(45, 1, 2, 3),
            bytes(8, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 2),
        )
        for (body in invalid) assertThrows(IOException::class.java) { AutoChannelMessages.bindingCodes(body) }
        assertThrows(IOException::class.java) { AutoChannelMessages.videoSessionId(byteArrayOf()) }
        assertThrows(IOException::class.java) { AutoChannelMessages.videoSessionId(bytes(10, 1, 3)) }
        assertThrows(IOException::class.java) {
            AutoChannelMessages.videoSessionId(bytes(8, 0xff, 0xff, 0xff, 0xff, 16))
        }
    }

    @Test
    fun limits_binding_count() {
        val body = ByteArrayOutputStream().apply { repeat(4097) { write(8); write(3) } }.toByteArray()
        assertEquals(4096, AutoChannelMessages.bindingCodes(body.copyOf(8192)).size)
        assertThrows(IOException::class.java) { AutoChannelMessages.bindingCodes(body) }
    }
}
