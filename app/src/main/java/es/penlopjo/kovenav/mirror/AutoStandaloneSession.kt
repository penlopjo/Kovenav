package es.penlopjo.kovenav.mirror

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * The standalone Android Auto session on the head-unit server port: version exchange,
 * TLS over the AAP transport, discovery and the channel subset of [AutoSessionChannels].
 * The pieces existed for the stationary probe; this class makes the sequence a piece of
 * the app instead of probe-only inline code, with the same honest limits as the probe:
 *
 * - **no server authentication**: the trust manager is the caller's decision, and an
 *   unverified server lets any local app impersonate it and receive session data;
 * - **sensor values are supplied**, never invented here;
 * - the wire message ID of the server-side session close is still unconfirmed, so the
 *   session ends at the phase level: [phase] turns [AutoSessionPhase.CLOSED] when the
 *   server closes the socket or [run] returns, and the caller owns the socket.
 */
internal class AutoStandaloneSession(
    private val input: InputStream,
    private val output: OutputStream,
    private val sslContext: javax.net.ssl.SSLContext,
    private val capabilities: ByteArray,
    private val sensorValue: (Int) -> ByteArray,
    private val onVideo: (ByteArray) -> Unit,
) {
    var phase: AutoSessionPhase = AutoSessionPhase.ACTIVE
        private set

    /**
     * Runs the session until [deadlineMillis] (wall clock, [System.currentTimeMillis])
     * passes or the server closes the socket. Returns how many video messages arrived.
     * A clean EOF is the server closing the session, not an error.
     */
    fun run(deadlineMillis: Long): Int {
        val plaintext = AutoFrameReader(input, { throw IOException("Unexpected encrypted frame") })
        AutoVersionExchange.exchange(output, plaintext)
        val engine = sslContext.createSSLEngine().apply {
            useClientMode = true
            enabledProtocols = arrayOf("TLSv1.2")
        }
        AutoTlsHandshake.perform(engine, AutoHandshakeTransport(plaintext, output))
        val tls = AutoTlsFrames(engine)
        val encrypted = AutoFrameReader(input, tls::decrypt)
        // The discovery request is announced unencrypted, as observed on the bench.
        output.write(AutoFrameWriter.bulk(0, false, false, byteArrayOf(0, 4, 8, 0)))
        output.flush()
        val discovery = encrypted.readMessage() ?: return closeAndCount(0)
        check(
            discovery.channel == 0 && discovery.encrypted &&
                discovery.payload.size >= 2 && discovery.payload[0] == 0.toByte() &&
                discovery.payload[1] == 5.toByte(),
        ) { "Unexpected discovery request" }
        var videoMessages = 0
        var channels: AutoSessionChannels? = null
        try {
            val session = AutoSessionChannels(
                sensorValue = sensorValue,
                video = { bytes ->
                    videoMessages++
                    onVideo(bytes)
                },
                send = { reply -> sendEncrypted(tls, reply) },
            )
            channels = session
            sendEncrypted(tls, AutoChannelReply(0, 6, capabilities))
            while (phase == AutoSessionPhase.ACTIVE && System.currentTimeMillis() < deadlineMillis) {
                val message = encrypted.readMessage() ?: break // server closed the session
                session.handle(message)
            }
        } finally {
            channels?.close()
        }
        phase = AutoSessionPhase.CLOSED
        return videoMessages
    }

    private fun sendEncrypted(tls: AutoTlsFrames, reply: AutoChannelReply) {
        val plain = AutoProtoEncoder.join(
            byteArrayOf((reply.messageId shr 8).toByte(), reply.messageId.toByte()),
            reply.body,
        )
        output.write(AutoFrameWriter.bulk(reply.channel, reply.control, true, tls.encrypt(plain)))
        output.flush()
    }

    private fun closeAndCount(messages: Int): Int {
        phase = AutoSessionPhase.CLOSED
        return messages
    }
}