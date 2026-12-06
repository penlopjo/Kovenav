package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.core.AndroidAutoFrameFit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class H264AccessUnitsTest {
    private val sps = byteArrayOf(0x67, 0x11)
    private val pps = byteArrayOf(0x68, 0x22)
    private val idr = byteArrayOf(0x65, 0x80.toByte())
    private val otherSlice = byteArrayOf(0x65, 0x40)
    private val next = byteArrayOf(0x41, 0x80.toByte())

    private fun annex(vararg nals: ByteArray): ByteArray = ByteArrayOutputStream().apply {
        nals.forEach { write(byteArrayOf(0, 0, 0, 1)); write(it) }
    }.toByteArray()

    @Test
    fun arbitrary_tcp_fragmentation_preserves_multi_slice_pictures() {
        val stream = annex(sps, pps, idr, otherSlice, next, next, next)
        val expected = annex(sps, pps, sps, pps, idr, otherSlice)
        for (chunk in 1..stream.size) {
            val parser = H264AccessUnits()
            val pictures = mutableListOf<ByteArray>()
            stream.asList().chunked(chunk).forEach { parser.feed(it.toByteArray(), it.size, pictures::add) }
            assertEquals(2, pictures.size)
            assertArrayEquals(expected, pictures[0])
            assertArrayEquals(annex(next), pictures[1])
        }
    }

    @Test
    fun joins_midstream_only_after_parameter_sets_and_idr() {
        val stream = annex(next, sps, pps, next, idr, next, next)
        val pictures = mutableListOf<ByteArray>()
        H264AccessUnits().feed(stream, stream.size, pictures::add)
        assertEquals(1, pictures.size)
        assertArrayEquals(annex(sps, pps, idr), pictures.single())
    }

    @Test
    fun mixed_start_codes_and_emulation_prevention_are_preserved() {
        val stream = annex(sps, pps, idr) + byteArrayOf(0, 0, 1) +
            byteArrayOf(0x41, 0x80.toByte(), 0, 0, 3, 1) + annex(next, next)
        val pictures = mutableListOf<ByteArray>()
        H264AccessUnits().feed(stream, stream.size, pictures::add)
        assertEquals(2, pictures.size)
        assertArrayEquals(annex(byteArrayOf(0x41, 0x80.toByte(), 0, 0, 3, 1)), pictures[1])
    }

    @Test
    fun portrait_panel_fits_entire_landscape_frame() {
        val fit = AndroidAutoFrameFit.calculate(800, 480, 600, 1024)
        assertEquals(0f, fit.left, 0.001f)
        assertEquals(332f, fit.top, 0.001f)
        assertEquals(600f, fit.right, 0.001f)
        assertEquals(692f, fit.bottom, 0.001f)
        assertTrue(fit.bottom < 1024)
    }

    @Test
    fun cover_fills_the_portrait_panel_and_crops_the_landscape_excess_centered() {
        // 800x480 -> 600x1024: escala 2,133x, altura exacta, el excedente de ancho cae fuera
        // por los dos lados (campo 2026-12-06: la TFT pide pantalla completa, sin bandas).
        val cover = AndroidAutoFrameFit.cover(800, 480, 600, 1024)
        assertEquals(0f, cover.top, 0.001f)
        assertEquals(1024f, cover.bottom, 0.001f)
        assertEquals(-553.333f, cover.left, 0.01f)
        assertEquals(1153.333f, cover.right, 0.01f)
        assertTrue(cover.left < 0f && cover.right > 600f)
    }
}
