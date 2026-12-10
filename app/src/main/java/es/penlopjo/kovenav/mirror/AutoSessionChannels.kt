package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.core.KoveLog
import java.io.IOException

internal data class AutoChannelReply(
    val channel: Int,
    val messageId: Int,
    val body: ByteArray,
    val control: Boolean = false,
)

/** Lifecycle of one Android Auto session on this side of the socket. */
internal enum class AutoSessionPhase {
    /** Messages are routed; the caller owns an open connection. */
    ACTIVE,

    /**
     * The session is over: [close] was called or the server closed the socket. No further
     * message is routed, so the transport can close the socket and the re-dial gate can
     * start a new session. A close message ID for the wire is NOT invented here: the
     * server-side close indication has not been observed yet, and the reference source is
     * unreachable from this machine, so the door stays at the phase level until a field
     * session confirms the ID.
     */
    CLOSED,
}

/**
 * Handles the channel messages observed in the stationary probe. Sensor values and video
 * consumption are supplied by the caller; this class does not invent vehicle state.
 */
internal class AutoSessionChannels(
    private val sensorValue: (Int) -> ByteArray,
    private val video: (ByteArray) -> Unit,
    private val send: (AutoChannelReply) -> Unit,
) {
    private val opened = mutableSetOf<Int>()
    private var videoSession: Long? = null

    /** Phase of this session; the caller reads it to decide when the socket may be closed. */
    var phase: AutoSessionPhase = AutoSessionPhase.ACTIVE
        private set

    /** Returns false for a message outside the subset implemented here, or after close. */
    fun handle(message: AutoMessage): Boolean {
        if (phase == AutoSessionPhase.CLOSED) return false
        if (!message.encrypted || message.payload.size < 2) {
            throw IOException("Invalid encrypted Android Auto message")
        }
        val channel = message.channel
        val id = ((message.payload[0].toInt() and 255) shl 8) or (message.payload[1].toInt() and 255)
        val body = message.payload.copyOfRange(2, message.payload.size)
        when {
            channel == 0 && id == 0x12 -> reply(0, 0x13, AutoControlResponses.audioFocus(body))
            id == 7 && channel in 1..7 && opened.add(channel) ->
                reply(channel, 8, AutoControlResponses.channelOpened(), control = true)
            channel == 1 && id == 0x8002 && channel in opened -> {
                // Sonda del binding (puerta del mando, regla 5): qué teclas pide el servidor y si
                // las acepto. Si pide alguna fuera de SUPPORTED el binding entero se rechaza y el
                // mando queda muerto; esto lo deja por escrito en el log de campo.
                val requested = AutoChannelMessages.bindingCodes(body)
                val outside = requested.filter { it !in AutoInputKeys.SUPPORTED }
                KoveLog.add(
                    "android-auto",
                    "el servidor pide ligar las teclas ${requested.joinToString()}; " +
                        if (outside.isEmpty()) {
                            "todas en SUPPORTED ${AutoInputKeys.SUPPORTED.sorted().joinToString()}, binding aceptado"
                        } else {
                            "FUERA de SUPPORTED: ${outside.joinToString()} → binding RECHAZADO (el mando no ligará)"
                        },
                )
                reply(channel, 0x8003, AutoControlResponses.binding(body, AutoInputKeys.SUPPORTED))
            }
            channel in 3..6 && id == 0x8000 && channel in opened -> {
                if (!body.contentEquals(AutoProtoEncoder.number(1, if (channel == 3) 3 else 1))) {
                    throw IOException("Unexpected Android Auto media codec")
                }
                reply(channel, 0x8003, AutoControlResponses.mediaSetup())
                if (channel == 3) reply(3, 0x8008, AutoControlResponses.videoFocus())
            }
            channel == 2 && id == 0x8001 && channel in opened -> {
                if (body.size < 2 || body[0] != 8.toByte() || body[1].toInt() !in listOf(10, 13)) {
                    throw IOException("Unexpected Android Auto sensor request")
                }
                val type = body[1].toInt()
                val value = sensorValue(type)
                reply(2, 0x8002, AutoProtoEncoder.number(1, 0))
                reply(2, 0x8003, AutoProtoEncoder.blob(type, value))
            }
            channel == 3 && id == 0x8001 && channel in opened ->
                videoSession = AutoChannelMessages.videoSessionId(body)
            channel == 3 && id == 0x8007 && channel in opened ->
                reply(3, 0x8008, AutoControlResponses.videoFocus())
            // PingResponse (id 0x0c): gearhead confirmó el ping de la unidad principal; no se
            // responde nada, solo se marca atendido para que la traza no lo cuente como perdido.
            channel == 0 && id == 0x0c -> true
            channel == 3 && id in 0..1 && videoSession != null -> {
                val offset = if (id == 0) 8 else 0
                if (body.size < offset) throw IOException("Short Android Auto video timestamp")
                video(body.copyOfRange(offset, body.size))
                reply(3, 0x8004, AutoControlResponses.videoAck(checkNotNull(videoSession)))
            }
            else -> return false
        }
        return true
    }

    /**
     * Sends one key event on the input channel (id `0x8001`, [AutoInputKeys]): the
     * handlebar remote's door into the session. The phase guard lives in [reply], so a
     * key sent after [close] throws instead of writing to a dead socket.
     */
    fun sendKey(keycode: Int, down: Boolean, timestampMillis: Long) = sendKey(keycode, down, timestampMillis, 0)

    /** Sobrecarga del experimento de enderezo: `dispChannelId` viaja en el campo 2. */
    fun sendKey(keycode: Int, down: Boolean, timestampMillis: Long, dispChannelId: Int) {
        reply(1, 0x8001, AutoInputKeys.keyEvent(keycode, down, timestampMillis, dispChannelId))
    }

    fun sendRotary(delta: Int, timestampMillis: Long) {
        reply(1, 0x8001, AutoInputKeys.rotaryEvent(delta, timestampMillis))
    }

    fun sendVideoFocus() {
        reply(3, 0x8008, AutoControlResponses.videoFocusUnrequested())
    }

    /**
     * Sends one touch action on the input channel (id `0x8001`, [AutoInputKeys.touchEvent]):
     * la puerta del diagnóstico del mando de 2026-12-07, las DPAD llegan al servidor y el
     * contenido no las navega. Mismo guard de fase que [sendKey].
     */
    fun sendTouch(x: Int, y: Int, action: Int, timestampMillis: Long) {
        reply(1, 0x8001, AutoInputKeys.touchEvent(x, y, action, timestampMillis))
    }

    /**
     * Closes this session: it stops routing messages and forgets the opened channels and
     * the video session. The caller closes the socket right after, so the next dial starts
     * clean instead of meeting a session the server still believes is alive.
     */
    fun close() {
        if (phase == AutoSessionPhase.CLOSED) return
        phase = AutoSessionPhase.CLOSED
        opened.clear()
        videoSession = null
    }

    private fun reply(channel: Int, id: Int, body: ByteArray, control: Boolean = false) {
        require(phase == AutoSessionPhase.ACTIVE) { "Reply on a closed Android Auto session" }
        send(AutoChannelReply(channel, id, body, control))
    }
}
