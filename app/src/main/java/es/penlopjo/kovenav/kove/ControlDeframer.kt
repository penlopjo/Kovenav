package es.penlopjo.kovenav.kove

/**
 * The control-port deframer, split out of [KoveTcpServer.drainControl] so the byte logic that
 * parses **every** message the TFT sends is a pure unit a JVM test can drive (P1: extract pure
 * BLE/TCP protocol parsing into JVM-testable units). It holds no socket, no log and no state: it
 * reads the bytes at the front of the buffer and answers **one step**. [KoveTcpServer] runs the
 * loop, performs the side effects (the heartbeat echo, the handshake, the log lines), exactly as
 * before the split — dividing is moving, never rewriting.
 *
 * The four shapes of the control port, in the order the loop tries them:
 *  1. the 6-byte heartbeat the 2026 TFT pings with — echoed back byte for byte, or the TFT refuses
 *     to open video (field log 2026-11-22);
 *  2. a framed JSON control message `EE FD <len BE> <payload> FF` — a length outside 0..65536 is
 *     garbage and resyncs past the two head bytes;
 *  3. a raw JSON object `{...}` — brace-balanced scan, the payload ends at the closing brace;
 *  4. any other byte — skip forward to the next known header, or drop the whole buffer.
 */
object ControlDeframer {

    /** One message parsed out of the buffer. */
    sealed interface Event {
        /** The TFT heartbeat: echo [KoveProtocol.HEARTBEAT_PACKET] back, byte for byte. */
        data object Heartbeat : Event

        /** A control JSON payload (framed or raw), ready for the server to handle. */
        data class Json(val payload: String) : Event
    }

    /** What one [step] answered. */
    sealed interface Step {
        /**
         * [events] were parsed; consume [consumed] bytes from the front of the buffer. [note], when
         * present, is the diagnostic the server logs (the bad-frame-length resync); it carries no
         * `TCP:` prefix — the server owns the tag.
         */
        data class Parsed(
            val events: List<Event>,
            val consumed: Int,
            val note: String? = null,
        ) : Step

        /** A partial frame or an incomplete raw JSON: wait for more bytes, consume nothing. */
        data object NeedMore : Step

        /** No known header anywhere in the buffer: drop it. */
        data object Discard : Step
    }

    /**
     * One iteration of the drain loop over the bytes at the front of the buffer. Pure: it reads
     * [bytes] and answers, it writes nothing, logs nothing and keeps no state between calls.
     */
    fun step(bytes: ByteArray): Step {
        // 1. the TFT heartbeat: the exact 6 bytes, echoed back by the server.
        if (bytes.size >= 6 && bytes.startsWith(KoveProtocol.HEARTBEAT_PACKET)) {
            return Step.Parsed(listOf(Event.Heartbeat), 6)
        }
        // 2. a framed JSON control message: EE FD <len 4 bytes BE> <payload> FF.
        if (bytes.size >= 2 &&
            bytes[0] == KoveProtocol.FRAME_HEAD_HIGH &&
            bytes[1] == KoveProtocol.FRAME_HEAD_LOW
        ) {
            if (bytes.size < 6) return Step.NeedMore // wait for the length header
            val len = ((bytes[2].toInt() and 0xFF) shl 24) or
                ((bytes[3].toInt() and 0xFF) shl 16) or
                ((bytes[4].toInt() and 0xFF) shl 8) or
                (bytes[5].toInt() and 0xFF)
            if (len < 0 || len > 65536) {
                // Garbage length: the server logs the note and resyncs past the two head bytes.
                return Step.Parsed(emptyList(), 2, "bad control frame length $len, resyncing")
            }
            val frameLen = 2 + 4 + len + 1
            if (bytes.size < frameLen) return Step.NeedMore // wait for the whole frame
            val payload = String(bytes, 6, len, Charsets.UTF_8)
            return Step.Parsed(listOf(Event.Json(payload)), frameLen)
        }
        // 3. a raw JSON object: brace-balanced scan, the payload ends at the closing brace.
        if (bytes.isNotEmpty() && bytes[0] == '{'.code.toByte()) {
            var depth = 0
            var end = -1
            for (i in bytes.indices) {
                when (bytes[i]) {
                    '{'.code.toByte() -> depth++
                    '}'.code.toByte() -> {
                        depth--
                        if (depth == 0) {
                            end = i
                            break
                        }
                    }
                }
            }
            if (end == -1) return Step.NeedMore // the object is not closed yet
            val payload = String(bytes, 0, end + 1, Charsets.UTF_8)
            return Step.Parsed(listOf(Event.Json(payload)), end + 1)
        }
        // 4. unrecognised byte: skip forward to the next known header.
        val sync = (1 until bytes.size).firstOrNull {
            bytes[it] == KoveProtocol.FRAME_HEAD_HIGH ||
                bytes[it] == KoveProtocol.HEARTBEAT_PACKET[0] ||
                bytes[it] == '{'.code.toByte()
        }
        return if (sync == null) Step.Discard else Step.Parsed(emptyList(), sync)
    }

    private fun ByteArray.startsWith(prefix: ByteArray): Boolean {
        if (size < prefix.size) return false
        for (i in prefix.indices) if (this[i] != prefix[i]) return false
        return true
    }
}