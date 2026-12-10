package es.penlopjo.kovenav.mirror

import java.io.IOException

/** Message bodies observed during the experimental Android Auto session. */
internal object AutoControlResponses {
    fun channelOpened(): ByteArray = AutoProtoEncoder.number(1, 0)

    fun audioFocus(request: ByteArray): ByteArray {
        if (request.size != 2 || request[0] != 8.toByte() || request[1].toInt() !in 1..4) {
            throw IOException("Unexpected Android Auto audio focus request")
        }
        return AutoProtoEncoder.number(1, if (request[1].toInt() == 4) 3 else 1)
    }

    fun binding(body: ByteArray, supported: Set<Long>): ByteArray =
        AutoProtoEncoder.number(1, if (AutoChannelMessages.bindingCodes(body).all { it in supported }) 0 else 1)

    fun mediaSetup(): ByteArray = AutoProtoEncoder.join(
        AutoProtoEncoder.number(1, 2),
        AutoProtoEncoder.number(2, 1),
        AutoProtoEncoder.number(3, 0),
    )

    fun videoFocus(): ByteArray = AutoProtoEncoder.number(1, 1)

    fun videoFocusUnrequested(): ByteArray = AutoProtoEncoder.join(
        AutoProtoEncoder.number(1, 1),
        AutoProtoEncoder.number(2, 1),
    )

    fun videoAck(sessionId: Long): ByteArray {
        require(sessionId in 0..0xffffffffL) { "Invalid Android Auto video session ID" }
        return AutoProtoEncoder.join(
            AutoProtoEncoder.number(1, sessionId),
            AutoProtoEncoder.number(2, 1),
        )
    }
}
