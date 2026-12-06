package es.penlopjo.kovenav.mirror

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSessionChannelsTest {
    private fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }
    private fun message(channel: Int, id: Int, body: ByteArray = byteArrayOf()) =
        AutoMessage(channel, false, true, bytes(id shr 8, id) + body)

    @Test
    fun routes_channels_and_acknowledges_video_after_delivery() {
        val replies = mutableListOf<AutoChannelReply>()
        val pictures = mutableListOf<ByteArray>()
        val session = AutoSessionChannels({ bytes(8, 1) }, { pictures.add(it) }, { replies.add(it) })
        assertTrue(session.handle(message(0, 0x12, bytes(8, 4))))
        assertEquals(0x13, replies.last().messageId)
        assertArrayEquals(bytes(8, 3), replies.last().body)
        assertTrue(session.handle(message(3, 7)))
        assertTrue(replies.last().control)
        assertTrue(session.handle(message(3, 0x8000, bytes(8, 3))))
        assertEquals(listOf(0x13, 8, 0x8003, 0x8008), replies.map { it.messageId })
        assertTrue(session.handle(message(3, 0x8001, bytes(8, 42))))
        assertTrue(session.handle(message(3, 0, ByteArray(8) + bytes(1, 2, 3))))
        assertArrayEquals(bytes(1, 2, 3), pictures.single())
        assertEquals(0x8004, replies.last().messageId)
        assertArrayEquals(bytes(8, 42, 16, 1), replies.last().body)
        assertTrue(session.handle(message(3, 1, bytes(9))))
        assertArrayEquals(bytes(9), pictures.last())
    }

    @Test
    fun forwards_supplied_sensor_values_and_rejects_invalid_messages() {
        val replies = mutableListOf<AutoChannelReply>()
        val requested = mutableListOf<Int>()
        val session = AutoSessionChannels(
            { type -> requested.add(type); bytes(8, 1) },
            { },
            { replies.add(it) },
        )
        assertFalse(session.handle(message(2, 0x8001, bytes(8, 10))))
        assertTrue(session.handle(message(2, 7)))
        assertTrue(session.handle(message(2, 0x8001, bytes(8, 10, 16, 1))))
        assertEquals(listOf(10), requested)
        assertEquals(listOf(8, 0x8002, 0x8003), replies.map { it.messageId })
        assertArrayEquals(bytes(0x52, 2, 8, 1), replies.last().body)
        assertThrows(IOException::class.java) { session.handle(message(2, 0x8001, bytes(8, 11))) }
        assertThrows(IOException::class.java) { session.handle(AutoMessage(0, false, false, bytes(0, 7))) }
        assertTrue(session.handle(message(3, 7)))
        assertThrows(IOException::class.java) { session.handle(message(3, 0x8001, byteArrayOf())) }
    }

    @Test
    fun close_ends_the_session_and_ignores_later_messages() {
        val replies = mutableListOf<AutoChannelReply>()
        val pictures = mutableListOf<ByteArray>()
        val session = AutoSessionChannels({ bytes(8, 1) }, { pictures.add(it) }, { replies.add(it) })
        assertEquals(AutoSessionPhase.ACTIVE, session.phase)
        assertTrue(session.handle(message(3, 7)))
        assertTrue(session.handle(message(3, 0x8001, bytes(8, 42))))
        replies.clear()

        session.close()
        assertEquals(AutoSessionPhase.CLOSED, session.phase)
        // close is idempotent: a second close neither throws nor replays anything
        session.close()
        assertEquals(AutoSessionPhase.CLOSED, session.phase)

        // a closed session routes nothing, not even the messages it answered before
        assertFalse(session.handle(message(3, 7)))
        assertFalse(session.handle(message(3, 0x8001, bytes(8, 43))))
        assertFalse(session.handle(message(0, 0x12, bytes(8, 4))))
        assertTrue(replies.isEmpty())
        assertTrue(pictures.isEmpty())
    }

    @Test
    fun close_forgets_channels_so_a_new_session_opens_them_again() {
        val replies = mutableListOf<AutoChannelReply>()
        val session = AutoSessionChannels({ bytes(8, 1) }, { }, { replies.add(it) })
        assertTrue(session.handle(message(3, 7)))
        session.close()
        // the same channel is opened again on the next session and acknowledged again
        val next = AutoSessionChannels({ bytes(8, 1) }, { }, { replies.add(it) })
        assertTrue(next.handle(message(3, 7)))
        assertEquals(listOf(8, 8), replies.map { it.messageId })
    }

    @Test
    fun rejects_bad_video_and_does_not_ack_failed_delivery() {
        val replies = mutableListOf<AutoChannelReply>()
        val session = AutoSessionChannels({ bytes(8, 0) }, { throw IOException("decoder failed") }, { replies.add(it) })
        assertTrue(session.handle(message(3, 7)))
        assertTrue(session.handle(message(3, 0x8001, bytes(8, 7))))
        assertThrows(IOException::class.java) { session.handle(message(3, 0, bytes(1, 2))) }
        assertThrows(IOException::class.java) { session.handle(message(3, 1, bytes(1))) }
        assertEquals(listOf(8), replies.map { it.messageId })
    }
}
