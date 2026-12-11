package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.RemoteUiKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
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

    @Test
    fun adjustable_margins_expand_the_picture_and_use_gl_bottom_coordinates() {
        val margins = MirrorFrame.Margins(top = 64, bottom = 128)
        val fit = MirrorFrame.encajeOf(MirrorFrame.FIT, 1080, 2400, margins)
        assertEquals(MirrorFrame.Encaje(113, 128, 374, 832), fit)
        assertFullTexture(fit)
        assertEquals(
            MirrorFrame.Encaje(0, 128, 600, 832),
            MirrorFrame.encajeOf(MirrorFrame.STRETCH, 1080, 2400, margins),
        )
    }

    @Test
    fun every_margin_step_keeps_the_complete_image_inside_the_chosen_band() {
        for (top in 0..MirrorFrame.MARGIN_MAX step MirrorFrame.MARGIN_STEP) {
            for (bottom in 0..MirrorFrame.MARGIN_MAX step MirrorFrame.MARGIN_STEP) {
                for (mode in MirrorFrame.modes) {
                    for ((w, h) in listOf(1080 to 2400, 2400 to 1080, 0 to 0)) {
                        val e = MirrorFrame.encajeOf(mode, w, h, MirrorFrame.Margins(top, bottom))
                        assertTrue(e.y >= bottom)
                        assertTrue(e.y + e.h <= MirrorFrame.PANEL_H - top)
                        assertTrue(e.w > 0 && e.h > 0 && e.x >= 0 && e.x + e.w <= MirrorFrame.PANEL_W)
                        assertFullTexture(e)
                    }
                }
            }
        }
    }

    @Test
    fun margins_are_bounded_snapped_and_remote_steps_wrap() {
        assertEquals(MirrorFrame.Margins(0, 384), MirrorFrame.Margins(-10, 999).normalized())
        assertEquals(128, MirrorFrame.marginOf(130))
        assertEquals(144, MirrorFrame.nextMargin(128))
        assertEquals(0, MirrorFrame.nextMargin(384))
        assertEquals(MirrorFrame.Margins(128, 256), MirrorFrame.Margins())
    }

    @Test
    fun changed_margins_redraw_the_last_frame_even_when_capture_is_idle() {
        assertTrue(MirrorFrame.needsRedraw(newFrame = false, hasFrame = true, changed = true))
        assertTrue(MirrorFrame.needsRedraw(newFrame = true, hasFrame = false, changed = false))
        assertFalse(MirrorFrame.needsRedraw(newFrame = false, hasFrame = false, changed = true))
        assertFalse(MirrorFrame.needsRedraw(newFrame = false, hasFrame = true, changed = false))
    }

    @Test
    fun map_density_is_the_phone_relative_parity() {
        // Field 2026-12-10 (`tmp/bench/2026-12-10-tft-paneles/notes.txt`): the ventana map was built at
        // density 0.86 = phoneDensity * 600/phoneWidth * 0.55 (MAP_UI_SCALE, "calibrate by eye"): the
        // tiles, the blue dot and the marca were 0.55x of the parity `ba4a38c` promised. Parity is the
        // formula without the scale; a zero input falls back to the panel density, never to zero.
        assertEquals(1.5625f, MirrorFrame.mapDensityFor(2.8125f, 1080, 600, 2.0f), 1e-4f)
        assertEquals(1.2f, MirrorFrame.mapDensityFor(2.0f, 1000, 600, 0f), 1e-4f)
        assertEquals(2.0f, MirrorFrame.mapDensityFor(0f, 1080, 600, 2.0f), 0f)
        assertEquals(2.0f, MirrorFrame.mapDensityFor(2.8125f, 0, 600, 2.0f), 0f)
    }

    @Test
    fun awake_tft_sdk_density_is_compact_and_keeps_minimum() {
        assertEquals(20, MirrorFrame.TFT_SDK_REDUCTION_DEFAULT)
        assertEquals(250, MirrorFrame.tftSdkDensityDpi(1.5625f, 0))
        assertEquals(200, MirrorFrame.tftSdkDensityDpi(1.5625f, 20))
        assertEquals(150, MirrorFrame.tftSdkDensityDpi(1.5625f, 40))
        assertEquals(120, MirrorFrame.tftSdkDensityDpi(0.75f, 40))
        assertEquals(0, MirrorFrame.tftSdkReduction(-1))
        assertEquals(40, MirrorFrame.tftSdkReduction(100))
        assertEquals(25, MirrorFrame.tftSdkReduction(23))
        assertEquals(25, MirrorFrame.nextTftSdkReduction(20))
        assertEquals(0, MirrorFrame.nextTftSdkReduction(40))
    }

    private fun assertFullTexture(e: MirrorFrame.Encaje) {
        assertEquals(0f, e.u0, 0f)
        assertEquals(0f, e.v0, 0f)
        assertEquals(1f, e.u1, 0f)
        assertEquals(1f, e.v1, 0f)
    }
}
