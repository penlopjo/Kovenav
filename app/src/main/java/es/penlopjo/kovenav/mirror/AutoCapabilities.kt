package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.core.KoveState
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
    // Content margin announced to the server through ui_config.margins: the phone insets the AA
    // Bottom content margin announced to the server through ui_config.margins: it lifts the AA
    // content (map + facet bar) up, so the facet bar clears KoveNav's cover crop and stays whole.
    // Only the bottom uses it -- the rider's 2026-12-07 feedback: the top and side bands made no
    // sense, the map goes edge to edge there. Open CFMoto frames content with its legacy
    // margin_width/margin_height fields (per bike profile); here the same idea through the
    // ui_config margins KoveNav already announces. docs/android-auto.md.
    private const val AA_CONTENT_MARGIN = 48L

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
        // density = the dpi chosen in the AA card (KoveState.androidAutoDpi, default the panel's
        // real dpi, MirrorService.TFT_DPI = 320, not the 160 AA assumes): told 160, AA sized the
        // UI for a ~9" head-unit glass and it read too small on the 3.7" panel. The capabilities
        // are announced when dialing, so the card's chips apply on the next connection. Plus ui_config: the bottom content margin (the frame) and the ui_elements
        // declaration (KoveNav paints clock/battery itself). The touchscreen below stays 800x480
        // -- it is input geometry, and the handlebar remote drives keycodes, not touch.
        service(
            3, 3,
            join(
                number(1, 3),
                blob(
                    4,
                    join(
                        number(1, 6), number(2, 2), number(5, KoveState.androidAutoDpi.value.toLong()),
                        // ui_config is field 11 of VideoConfiguration (9 is real_density, 10 the
                        // codec type -- wire-type mismatch makes the server drop it). Inside
                        // UiConfig: margins = 1, ui_elements = 5 (4 is ui_theme). margins insets
                        // the content (the frame); ui_elements only declares that KoveNav paints
                        // the clock/battery itself -- the server never sends them in the video
                        // (measured 2026-12-06/07: the stream is content + facet bar only).
                        blob(11, join(
                            // Insets fields verified from OHU's Media$Insets$Builder.mergeFrom
                            // (tags 8/16/24/32 = field 1/2/3/4): top=1, bottom=2, left=3, right=4.
                            // Only bottom lifts the facet bar; top/left/right go back to the map.
                            blob(1, join(
                                number(1, 0), number(2, AA_CONTENT_MARGIN),
                                number(3, 0), number(4, 0),
                            )),
                            join(number(5, 1), number(5, 2)),
                        )),
                    ),
                ),
            ),
        ),
        service(4, 3, audio(3, 48000, 2)),
        service(5, 3, audio(1, 16000, 1)),
        service(6, 3, audio(2, 16000, 1)),
        service(7, 5, join(number(1, 1), blob(2, join(number(1, 16000), number(2, 16), number(3, 1))))),
        text(2, "KoveNav test"), text(3, "Test"), text(4, "2026"), text(5, "kovenav-test"),
        number(6, 0), text(7, "KoveNav"), text(8, "Test receiver"), text(9, "test"),
        text(10, "0"), number(11, 0),
    )
}