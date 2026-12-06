package es.penlopjo.kovenav.mirror

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The SPS reader against synthetic SPS bodies built bit by bit, and against truncation. */
class H264SpsTest {
    @Test
    fun reads_800x480_from_a_baseline_sps() {
        assertArrayEquals(intArrayOf(800, 480), H264Sps.dimensions(sps(widthMbs = 50, heightUnits = 30)))
    }

    @Test
    fun reads_720x1280_from_a_baseline_sps() {
        // The portrait target: 45 macroblocks wide, 80 map units tall, frame-only coding.
        assertArrayEquals(intArrayOf(720, 1280), H264Sps.dimensions(sps(widthMbs = 45, heightUnits = 80)))
    }

    @Test
    fun reads_dimensions_from_a_high_profile_sps_with_scaling_lists() {
        // Profile 100 walks the chroma/scaling preamble before the picture size. 720 and 1280
        // are macroblock-exact (no frame cropping), so the coded size is the display size.
        assertArrayEquals(
            intArrayOf(1280, 720),
            H264Sps.dimensions(sps(widthMbs = 80, heightUnits = 45, profile = 100, scaling = true)),
        )
    }

    @Test
    fun a_truncated_sps_returns_null() {
        val full = sps(widthMbs = 50, heightUnits = 30)
        assertNull(H264Sps.dimensions(full.copyOf(full.size / 2)))
    }

    @Test
    fun an_empty_sps_returns_null() {
        assertNull(H264Sps.dimensions(byteArrayOf()))
    }

    /** Builds an SPS body (no start code) for the given picture, in macroblocks / map units. */
    private fun sps(widthMbs: Int, heightUnits: Int, profile: Int = 66, scaling: Boolean = false): ByteArray {
        val w = BitWriter()
        w.u(profile, 8)
        w.u(0, 8) // constraint_set flags
        w.u(30, 8) // level_idc
        w.ue(0) // seq_parameter_set_id
        val high = profile in setOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)
        if (high) {
            w.ue(1) // chroma_format_idc = 1
            w.ue(0) // bit_depth_luma_minus8
            w.ue(0) // bit_depth_chroma_minus8
            w.u(1, 1) // qpprime_y_zero_transform_bypass_flag
            w.u(if (scaling) 1 else 0, 1) // seq_scaling_matrix_present_flag
            if (scaling) {
                repeat(8) { i ->
                    w.u(1, 1) // seq_scaling_list_present_flag
                    val count = if (i < 6) 16 else 64
                    repeat(count) { w.se(0) } // delta 0 keeps the running value at 8
                }
            }
        }
        w.ue(0) // log2_max_frame_num_minus4
        w.ue(0) // pic_order_cnt_type = 0
        w.ue(0) // log2_max_pic_order_cnt_lsb_minus4
        w.ue(1) // max_num_ref_frames
        w.u(0, 1) // gaps_in_frame_num_value_allowed_flag
        w.ue(widthMbs - 1)
        w.ue(heightUnits - 1)
        w.u(1, 1) // frame_mbs_only_flag
        return w.finish()
    }

    /** Minimal bit writer: Exp-Golomb ue/se plus fixed-width u, byte-aligned at finish. */
    private class BitWriter {
        private val out = java.io.ByteArrayOutputStream()
        private var current = 0
        private var bits = 0

        fun u(value: Int, n: Int) {
            repeat(n) { i ->
                current = (current shl 1) or ((value shr (n - 1 - i)) and 1)
                bits++
                if (bits == 8) {
                    out.write(current)
                    current = 0
                    bits = 0
                }
            }
        }

        fun ue(v: Int) {
            val len = 32 - Integer.numberOfLeadingZeros(v + 1)
            u(0, len - 1)
            u(v + 1, len)
        }

        fun se(v: Int) {
            ue(if (v > 0) 2 * v - 1 else -2 * v)
        }

        fun finish(): ByteArray {
            if (bits > 0) u(0, 8 - bits)
            return out.toByteArray()
        }
    }
}