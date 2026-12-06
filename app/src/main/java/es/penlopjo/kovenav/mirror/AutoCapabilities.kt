package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.mirror.AutoProtoEncoder.blob
import es.penlopjo.kovenav.mirror.AutoProtoEncoder.join
import es.penlopjo.kovenav.mirror.AutoProtoEncoder.number
import es.penlopjo.kovenav.mirror.AutoProtoEncoder.text

/**
 * The capability announcement of the standalone session, the same experimental declarations the
 * stationary probe sends: the input source service (the keycodes of [AutoInputKeys.SUPPORTED]
 * and the touch screen), video **720x1280 portrait** (codec_resolution 6 -- the vertical
 * experiment of 2026-12-06: the TFT is portrait, and the decoder reads the size from the SPS the
 * server actually sends, so a server that ignores the request still paints, landscape, without a
 * crack), the sensor channel, and the audio channels **announced
 * but not played** (no audio capture, no microphone, no headset routing yet -- see
 * docs/android-auto.md). The names and texts are the probe's, word for word, so the bench and
 * the app announce the same thing; the key code list grew from the probe's two (home, back) to
 * the d-pad the handlebar remote drives, so the server binds the keys the rider can press.
 */
internal object AutoCapabilities {
    private fun service(channel: Int, type: Int, content: ByteArray) =
        blob(1, join(number(1, channel.toLong()), blob(type, content)))

    private fun audio(type: Int, rate: Int, channels: Int) = join(
        number(1, 1), number(2, type.toLong()),
        blob(3, join(number(1, rate.toLong()), number(2, 16), number(3, channels.toLong()))),
    )

    fun standalone() = join(
        service(
            1, 4,
            join(
                *AutoInputKeys.SUPPORTED.sorted().map { number(1, it) }.toTypedArray(),
                blob(2, join(number(1, 800), number(2, 480))),
            ),
        ),
        service(2, 2, join(blob(1, number(1, 10)), blob(1, number(1, 13)))),
        // Channel 3, the video media sink: codec_resolution 6 = 720x1280 portrait, frame rate 2,
        // density 160. The touchscreen below stays 800x480 -- it is input geometry, and the
        // handlebar remote drives keycodes, not touch.
        service(3, 3, join(number(1, 3), blob(4, join(number(1, 6), number(2, 2), number(5, 160))))),
        service(4, 3, audio(3, 48000, 2)),
        service(5, 3, audio(1, 16000, 1)),
        service(6, 3, audio(2, 16000, 1)),
        service(7, 5, join(number(1, 1), blob(2, join(number(1, 16000), number(2, 16), number(3, 1))))),
        text(2, "KoveNav test"), text(3, "Test"), text(4, "2026"), text(5, "kovenav-test"),
        number(6, 0), text(7, "KoveNav"), text(8, "Test receiver"), text(9, "test"),
        text(10, "0"), number(11, 0),
    )
}