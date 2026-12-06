package es.penlopjo.kovenav.mirror

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AutoControlResponsesTest {
    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

    @Test
    fun matches_observed_control_response_bodies() {
        assertArrayEquals(bytes(8, 0), AutoControlResponses.channelOpened())
        assertArrayEquals(bytes(8, 1), AutoControlResponses.audioFocus(bytes(8, 1)))
        assertArrayEquals(bytes(8, 1), AutoControlResponses.audioFocus(bytes(8, 3)))
        assertArrayEquals(bytes(8, 3), AutoControlResponses.audioFocus(bytes(8, 4)))
        assertArrayEquals(bytes(8, 2, 16, 1, 24, 0), AutoControlResponses.mediaSetup())
        assertArrayEquals(bytes(8, 1), AutoControlResponses.videoFocus())
        assertArrayEquals(bytes(8, 0xac, 2, 16, 1), AutoControlResponses.videoAck(300))
        assertArrayEquals(bytes(8, 0xff, 0xff, 0xff, 0xff, 15, 16, 1), AutoControlResponses.videoAck(0xffffffffL))
    }

    @Test
    fun validates_binding_codes_and_invalid_inputs() {
        assertArrayEquals(bytes(8, 0), AutoControlResponses.binding(bytes(8, 3, 8, 4), setOf(3L, 4L)))
        assertArrayEquals(bytes(8, 1), AutoControlResponses.binding(bytes(8, 5), setOf(3L, 4L)))
        assertThrows(IOException::class.java) { AutoControlResponses.binding(bytes(8, 0x80), setOf(3L)) }
        for (request in listOf(bytes(), bytes(8), bytes(8, 0), bytes(8, 5), bytes(9, 1), bytes(8, 1, 0))) {
            assertThrows(IOException::class.java) { AutoControlResponses.audioFocus(request) }
        }
        assertThrows(IllegalArgumentException::class.java) { AutoControlResponses.videoAck(-1) }
        assertThrows(IllegalArgumentException::class.java) { AutoControlResponses.videoAck(0x100000000L) }
    }
}
