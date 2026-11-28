package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MirrorTextureTransform
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorTextureTransformTest {
    @Test
    fun expands_crop_and_preserves_vertical_flip() {
        val source = floatArrayOf(
            0.8f, 0f, 0f, 0f,
            0f, -0.6f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0.1f, 0.8f, 0f, 1f,
        )
        val expected = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, -1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 1f, 0f, 1f,
        )
        val target = FloatArray(16)
        assertTrue(MirrorTextureTransform.expand(source, target))
        assertArrayEquals(expected, target, 0.00001f)
        assertTrue(source[5] == -0.6f)
    }

    @Test
    fun expands_crop_and_preserves_quarter_turn() {
        val source = floatArrayOf(
            0f, 0.7f, 0f, 0f,
            -0.8f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0.9f, 0.1f, 0f, 1f,
        )
        val expected = floatArrayOf(
            0f, 1f, 0f, 0f,
            -1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f,
            1f, 0f, 0f, 1f,
        )
        val target = FloatArray(16)
        assertTrue(MirrorTextureTransform.expand(source, target))
        assertArrayEquals(expected, target, 0.00001f)
    }

    @Test
    fun rejects_degenerate_or_nonfinite_matrices() {
        val source = FloatArray(16)
        val target = FloatArray(16)
        assertFalse(MirrorTextureTransform.expand(source, target))
        source[0] = Float.NaN
        source[5] = 1f
        assertFalse(MirrorTextureTransform.expand(source, target))
    }
}
