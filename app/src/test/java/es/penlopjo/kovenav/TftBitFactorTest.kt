package es.penlopjo.kovenav

import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.core.TftBitFactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The encoder bits per pixel are chosen by the layer, and the factor is read when the codec is
 * configured. A layer change alone gives the rider the tiles of the new layer with the bitrate of the
 * old one: the photograph encodes blocky at 2 bits, and a roads map at 3 bits spends 1.5× the wire of
 * the hotspot. The rule of the restart is what the paint loop asks every beat, so the function must
 * answer false when the two layers pay the same.
 */
class TftBitFactorTest {

    @Test
    fun the_photograph_pays_more_bits_than_the_road() {
        // Satellite and hybrid are the photo (the hybrid is the photo with labels on top); roadmap and
        // terrain are flat colours. The measured wire numbers are 2 bits for roads and 3 for photo.
        assertEquals(TftBitFactor.PHOTO, TftBitFactor.of(GoogleMap.MAP_TYPE_SATELLITE))
        assertEquals(TftBitFactor.PHOTO, TftBitFactor.of(GoogleMap.MAP_TYPE_HYBRID))
        assertEquals(TftBitFactor.ROAD, TftBitFactor.of(GoogleMap.MAP_TYPE_NORMAL))
        assertEquals(TftBitFactor.ROAD, TftBitFactor.of(GoogleMap.MAP_TYPE_TERRAIN))
    }

    @Test
    fun a_layer_that_pays_the_same_does_not_restart_the_encoder() {
        // The paint loop asks this every 33 ms; a restart every beat would reconfigure the codec 30
        // times a second, and the head unit never locks onto the stream.
        assertFalse(TftBitFactor.needsRestart(TftBitFactor.PHOTO, TftBitFactor.of(GoogleMap.MAP_TYPE_HYBRID)))
        assertFalse(TftBitFactor.needsRestart(TftBitFactor.ROAD, TftBitFactor.of(GoogleMap.MAP_TYPE_TERRAIN)))
    }

    @Test
    fun changing_between_photo_and_road_restarts_the_encoder() {
        assertTrue(TftBitFactor.needsRestart(TftBitFactor.ROAD, TftBitFactor.PHOTO))
        assertTrue(TftBitFactor.needsRestart(TftBitFactor.PHOTO, TftBitFactor.ROAD))
    }

    @Test
    fun the_photo_factor_is_the_number_the_bitrate_is_built_with() {
        // The bitrate is `width * height * bitFactor`: the photo is 1.5× the wire of the road, and the
        // field check reads `KB/s entregados` with `tools/fps.ps1` (the photo must not go under the wire
        // it can pay, and the road must not pay for pixels it does not have).
        val w = 600
        val h = 1024
        assertEquals(w * h * TftBitFactor.ROAD, w * h * TftBitFactor.of(GoogleMap.MAP_TYPE_NORMAL))
        assertEquals(3.0 / 2.0, (w * h * TftBitFactor.PHOTO) / (w * h * TftBitFactor.ROAD).toDouble(), 0.0001)
    }
}
