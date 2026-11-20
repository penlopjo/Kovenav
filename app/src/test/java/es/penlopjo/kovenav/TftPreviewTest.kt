package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.TftPreview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Publishing the painted frame to the phone UI is a copy, and the copy is the cost the pocket pays.
 * The rule is the gate: only when the rider opened the preview, one beat of every ten, half the
 * canvas. A preview that publishes every frame spends 36 MB/s on a picture the rider is watching
 * in a card, and a preview that publishes only when open is the pocket path staying free.
 */
class TftPreviewTest {

    @Test
    fun the_phone_does_not_pay_a_copy_in_the_pocket_when_the_preview_is_closed() {
        // The asleep paint path runs with the phone in the pocket; closed preview = no copy, ever.
        assertFalse(TftPreview.publish(false, 0L))
        assertFalse(TftPreview.publish(false, 10L))
        assertFalse(TftPreview.publish(false, 300L))
    }

    @Test
    fun the_preview_pays_one_beat_of_every_ten() {
        // The paint loop is 30 fps (33 ms); a preview beat every 10 frames is ~330 ms, which answers
        // the question the rider asks (pan, panel, tile screen) at ten times less cost.
        assertTrue(TftPreview.publish(true, 10L))
        assertFalse(TftPreview.publish(true, 11L))
        assertFalse(TftPreview.publish(true, 19L))
        assertTrue(TftPreview.publish(true, 20L))
        assertTrue(TftPreview.publish(true, 300L))
    }

    @Test
    fun the_first_beat_publishes_the_frame_immediately() {
        // The rider opens the preview and the box answers on the same beat, not ten beats later.
        // `frames` is the encoder counter, and a fresh guide starts it at 0.
        assertTrue(TftPreview.publish(true, 0L))
    }

    @Test
    fun the_preview_box_is_the_canvas_of_the_kove() {
        // 600x1024: the Kove canvas is portrait, and a phone card drawn with a landscape ratio would
        // letterbox the frame the bike screen receives. The number is the canvas, not a layout guess.
        assertEquals(600f / 1024f, TftPreview.ASPECT, 0.0001f)
        assertTrue(TftPreview.ASPECT < 1f)
    }
}
