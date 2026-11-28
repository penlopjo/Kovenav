package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.RemoteUiKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MirrorFrameTest {
    @Test
    fun display_preserves_phone_aspect() {
        assertEquals(600 to 1333, MirrorFrame.displayOf(1080, 2400))
        assertEquals(600 to 600, MirrorFrame.displayOf(1080, 1080))
        assertEquals(600 to 1024, MirrorFrame.displayOf(0, 0))
    }

    @Test
    fun only_two_modes_are_available_and_old_preferences_migrate() {
        assertEquals(listOf(MirrorFrame.FIT, MirrorFrame.STRETCH), MirrorFrame.modes)
        assertEquals(MirrorFrame.FIT, MirrorFrame.modeOf(null))
        assertEquals(MirrorFrame.FIT, MirrorFrame.modeOf("recorta"))
        assertEquals(MirrorFrame.FIT, MirrorFrame.modeOf("invalid"))
        assertEquals(MirrorFrame.FIT, MirrorFrame.modeOf(MirrorFrame.FIT))
        assertEquals(MirrorFrame.STRETCH, MirrorFrame.modeOf(MirrorFrame.STRETCH))
        assertEquals(MirrorFrame.modes.map { listOf(RemoteUiKeys.settingsMirrorMode(it)) }, RemoteUiKeys.rowsOfMirrorMode())
    }

    @Test
    fun fit_centers_full_picture_without_distortion() {
        val e = MirrorFrame.encajeOf(MirrorFrame.FIT, 1080, 2400)
        assertEquals(MirrorFrame.Encaje(156, 256, 288, 640), e)
        assertFullTexture(e)
        assertTrue(kotlin.math.abs(e.w.toFloat() / 600 - e.h.toFloat() / 1333) < 0.002f)
    }

    @Test
    fun fit_also_handles_wide_screens() {
        val e = MirrorFrame.encajeOf(MirrorFrame.FIT, 2400, 1080)
        assertEquals(MirrorFrame.Encaje(0, 441, 600, 270), e)
        assertFullTexture(e)
    }

    @Test
    fun fit_uses_resized_capture_aspect() {
        val (w, h) = MirrorFrame.displayOf(1080, 1920)
        assertEquals(600 to 1067, w to h)
        val e = MirrorFrame.encajeOf(MirrorFrame.FIT, w, h)
        assertEquals(MirrorFrame.Encaje(120, 256, 360, 640), e)
        assertFullTexture(e)
    }

    @Test
    fun stretch_maps_all_four_corners_to_visible_band() {
        for ((w, h) in listOf(1080 to 2400, 2400 to 1080)) {
            val e = MirrorFrame.encajeOf(MirrorFrame.STRETCH, w, h)
            assertEquals(MirrorFrame.Encaje(0, 256, 600, 640), e)
            assertFullTexture(e)
        }
    }

    @Test
    fun all_modes_keep_the_complete_image_inside_the_reserved_bands() {
        for (mode in MirrorFrame.modes) {
            for ((w, h) in listOf(1080 to 2400, 2400 to 1080, 1080 to 1080, 0 to 0)) {
                val e = MirrorFrame.encajeOf(mode, w, h)
                assertTrue(e.x >= 0 && e.x + e.w <= MirrorFrame.PANEL_W)
                assertTrue(e.y >= MirrorFrame.BOTTOM_RESERVED)
                assertTrue(e.y + e.h <= MirrorFrame.PANEL_H - MirrorFrame.TOP_RESERVED)
                assertFullTexture(e)
            }
        }
    }

    @Test
    fun retired_mode_cannot_crop_the_picture() {
        assertEquals(
            MirrorFrame.encajeOf(MirrorFrame.FIT, 1080, 2400),
            MirrorFrame.encajeOf("recorta", 1080, 2400),
        )
    }

    private fun assertFullTexture(e: MirrorFrame.Encaje) {
        assertEquals(0f, e.u0, 0f)
        assertEquals(0f, e.v0, 0f)
        assertEquals(1f, e.u1, 0f)
        assertEquals(1f, e.v1, 0f)
    }
}
