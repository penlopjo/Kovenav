package es.penlopjo.kovenav

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.SystemClock
import android.util.Log
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

internal object MapVideoDecodeProbe {
    data class Packet(val bytes: ByteArray, val timeUs: Long, val flags: Int)

    fun verify(frame: Bitmap, mapHeight: Int, format: MediaFormat, packets: List<Packet>) {
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        val decoder = MediaCodec.createDecoderByType("video/avc")
        try {
            decoder.configure(format, null, null, 0)
            decoder.start()
            val info = MediaCodec.BufferInfo()
            val deadline = SystemClock.elapsedRealtime() + 10_000
            var nextPacket = 0
            var eosQueued = false
            var checked = false
            while (!checked && SystemClock.elapsedRealtime() < deadline) {
                if (!eosQueued) {
                    val input = decoder.dequeueInputBuffer(10_000)
                    if (input >= 0) {
                        val buffer = requireNotNull(decoder.getInputBuffer(input))
                        buffer.clear()
                        if (nextPacket < packets.size) {
                            val packet = packets[nextPacket++]
                            assertTrue("Encoded packet exceeds decoder buffer", packet.bytes.size <= buffer.remaining())
                            buffer.put(packet.bytes)
                            decoder.queueInputBuffer(input, 0, packet.bytes.size, packet.timeUs, packet.flags)
                        } else {
                            decoder.queueInputBuffer(input, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            eosQueued = true
                        }
                    }
                }
                val output = decoder.dequeueOutputBuffer(info, 10_000)
                if (output >= 0) {
                    try {
                        if (info.size > 0) {
                            val image = requireNotNull(decoder.getOutputImage(output)) {
                                "Decoder did not provide an accessible image"
                            }
                            image.use { compare(frame, mapHeight, it) }
                            checked = true
                        }
                    } finally {
                        decoder.releaseOutputBuffer(output, false)
                    }
                    assertTrue("Decoder reached end of stream without a frame", checked ||
                        info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM == 0)
                }
            }
            assertTrue("Decoder did not output a frame before the deadline", checked)
        } finally {
            decoder.release()
        }
    }

    private fun compare(frame: Bitmap, mapHeight: Int, image: Image) {
        assertEquals(ImageFormat.YUV_420_888, image.format)
        val crop = image.cropRect
        assertEquals(frame.width, crop.width())
        assertEquals(frame.height, crop.height())
        val plane = image.planes[0]
        val luma = plane.buffer
        val start = luma.position()
        var mapError = 0L
        var mapSamples = 0
        var creditError = 0L
        var creditSamples = 0
        for (y in 0 until frame.height step 2) {
            for (x in 0 until frame.width step 2) {
                val color = frame.getPixel(x, y)
                val expected = (16 + (66 * Color.red(color) + 129 * Color.green(color) +
                    25 * Color.blue(color) + 128) / 256).coerceIn(16, 235)
                val actual = luma.get(start + (crop.top + y) * plane.rowStride +
                    (crop.left + x) * plane.pixelStride).toInt() and 0xff
                if (y < mapHeight && x % 4 == 0 && y % 4 == 0) {
                    mapError += abs(expected - actual)
                    mapSamples++
                } else if (y >= mapHeight && expected > 180) {
                    creditError += abs(expected - actual)
                    creditSamples++
                }
            }
        }
        assertTrue("No bright attribution pixels were sampled", creditSamples >= 20)
        val mapMae = mapError.toDouble() / mapSamples
        val creditMae = creditError.toDouble() / creditSamples
        Log.i("MapTilesProbe", "decoded ${crop.width()}x${crop.height()}, map luma MAE $mapMae, attribution bright-pixel MAE $creditMae, samples $creditSamples")
        assertTrue("Decoded map differs from the original (luma MAE $mapMae)", mapMae < 25)
        assertTrue("Decoded attribution differs from the original (luma MAE $creditMae)", creditMae < 55)
    }
}
