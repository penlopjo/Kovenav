package es.penlopjo.kovenav.mirror

/**
 * The decoded picture size an H.264 SPS actually carries, read the way the standard lists it:
 * profile, level, the chroma/scaling preamble of the high profiles, then
 * pic_width_in_mbs_minus1 and pic_height_in_map_units_minus1. Only what the decoder needs to
 * be configured is read. An unreadable SPS (truncated, exotic) returns null so the caller keeps
 * the honest fallback -- the map card, with the reason in the log -- instead of guessing a size
 * the server never sent.
 */
internal object H264Sps {
    /**
     * Width and height in pixels from an SPS NAL unit body (start code stripped, emulation
     * prevention bytes still escaped), or null when the SPS cannot be read.
     */
    fun dimensions(sps: ByteArray): IntArray? {
        val bits = Rbsp(sps)
        return try {
            val profile = bits.u(8)
            bits.u(8) // constraint_set flags
            bits.u(8) // level_idc
            bits.ue() // seq_parameter_set_id
            if (profile in HIGH_PROFILES) {
                val chroma = bits.ue()
                if (chroma == 3) bits.u(1) // separate_colour_plane_flag
                bits.ue() // bit_depth_luma_minus8
                bits.ue() // bit_depth_chroma_minus8
                bits.u(1) // qpprime_y_zero_transform_bypass_flag
                if (bits.u(1) == 1) { // seq_scaling_matrix_present_flag
                    val lists = if (chroma == 3) 12 else 8
                    repeat(lists) {
                        if (bits.u(1) == 1) scalingList(bits, if (it < 6) 16 else 64)
                    }
                }
            }
            bits.ue() // log2_max_frame_num_minus4
            when (val poc = bits.ue()) { // pic_order_cnt_type
                0 -> bits.ue() // log2_max_pic_order_cnt_lsb_minus4
                1 -> {
                    bits.u(1) // delta_pic_order_always_zero_flag
                    bits.se() // offset_for_non_ref_pic
                    bits.se() // offset_for_top_to_bottom_field
                    val cycle = bits.ue()
                    repeat(cycle) { bits.se() } // offset_for_ref_frame
                }
            }
            bits.ue() // max_num_ref_frames
            bits.u(1) // gaps_in_frame_num_value_allowed_flag
            val widthMbs = bits.ue() + 1
            val heightUnits = bits.ue() + 1
            val frameMbsOnly = bits.u(1)
            if (frameMbsOnly == 0) bits.u(1) // mb_adaptive_frame_field_flag
            val width = widthMbs * 16
            val height = (2 - frameMbsOnly) * heightUnits * 16
            if (width in 1..8192 && height in 1..8192) intArrayOf(width, height) else null
        } catch (e: IndexOutOfBoundsException) {
            null
        }
    }

    /** The scaling-list tail of a high-profile SPS: deltas only while the running value is non-zero. */
    private fun scalingList(bits: Rbsp, count: Int) {
        var last = 8
        var next = 8
        repeat(count) {
            if (next != 0) {
                val delta = bits.se()
                next = (last + delta + 256) % 256
            }
            if (next != 0) last = next
        }
    }

    private val HIGH_PROFILES = setOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)

    /** Bit reader over an RBSP-escaped NAL body: 00 00 03 is the emulation escape and is removed. */
    private class Rbsp(data: ByteArray) {
        private val bytes = unescape(data)
        private var pos = 0

        fun u(n: Int): Int {
            var v = 0
            repeat(n) { v = (v shl 1) or bit() }
            return v
        }

        fun ue(): Int {
            var zeros = 0
            while (bit() == 0) {
                zeros++
                if (zeros > 31) throw IndexOutOfBoundsException()
            }
            return (1 shl zeros) - 1 + u(zeros)
        }

        fun se(): Int {
            val k = ue()
            return if (k % 2 == 0) -(k / 2) else (k + 1) / 2
        }

        private fun bit(): Int {
            if (pos >= bytes.size * 8) throw IndexOutOfBoundsException()
            val value = (bytes[pos / 8].toInt() shr (7 - pos % 8)) and 1
            pos++
            return value
        }

        companion object {
            /** Strip emulation prevention bytes: 00 00 03 becomes 00 00. */
            private fun unescape(data: ByteArray): ByteArray {
                val out = java.io.ByteArrayOutputStream(data.size)
                var zeros = 0
                for (b in data) {
                    val value = b.toInt() and 0xff
                    if (zeros >= 2 && value == 3) {
                        zeros = 0
                        continue
                    }
                    zeros = if (value == 0) zeros + 1 else 0
                    out.write(value)
                }
                return out.toByteArray()
            }
        }
    }
}