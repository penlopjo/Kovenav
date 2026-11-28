package es.penlopjo.kovenav

import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.core.MirrorPathGate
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
    fun mirror_reconfigures_when_only_the_keyframe_interval_differs() {
        assertTrue(TftBitFactor.needsRestart(3, 5, TftBitFactor.MIRROR, TftBitFactor.MIRROR_KEYFRAMES))
        assertTrue(TftBitFactor.needsRestart(2, 1, TftBitFactor.MIRROR, TftBitFactor.MIRROR_KEYFRAMES))
        assertFalse(TftBitFactor.needsRestart(3, 1, TftBitFactor.MIRROR, TftBitFactor.MIRROR_KEYFRAMES))
    }

    @Test
    fun ventana_usa_parametros_de_kovemirror() {
        assertEquals(3, TftBitFactor.ofPath(MirrorPathGate.VENTANA, GoogleMap.MAP_TYPE_NORMAL))
        assertEquals(1, TftBitFactor.keyframesOfPath(MirrorPathGate.VENTANA))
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

    @Test
    fun la_via_espejo_paga_fotografia_y_keyframe_cada_uno() {
        // La pantalla del teléfono es la app que el rider espeja (DMD2, Google Maps, OsmAnd): una
        // fotografía a 2 bits/px codifica borrosa, y una app ajena repinta su interfaz entera, así que el
        // decoder tiene que poder resincronarse en un cuadro. kovemirror paga `width * height * 3` en sus
        // dos codificadores, y el campo lo midió bien.
        assertEquals(TftBitFactor.PHOTO, TftBitFactor.ofPath(MirrorPathGate.ESPEJO, GoogleMap.MAP_TYPE_NORMAL))
        assertEquals(TftBitFactor.PHOTO, TftBitFactor.ofPath(MirrorPathGate.ESPEJO, GoogleMap.MAP_TYPE_HYBRID))
        assertEquals(1, TftBitFactor.keyframesOfPath(MirrorPathGate.ESPEJO))
    }

    @Test
    fun la_via_pintada_paga_por_capa_y_keyframe_cada_cinco() {
        // El pintado es un mapa de colores planos que cambia poco: el cable del hotspot aguantó 2 bits con
        // P-frames (~2 KB por cuadro a 30 fps) en la mesa, y un keyframe cada 5 deja sitio para los P-frames.
        assertEquals(TftBitFactor.ROAD, TftBitFactor.ofPath(MirrorPathGate.PINTADO, GoogleMap.MAP_TYPE_NORMAL))
        assertEquals(TftBitFactor.PHOTO, TftBitFactor.ofPath(MirrorPathGate.PINTADO, GoogleMap.MAP_TYPE_SATELLITE))
        assertEquals(5, TftBitFactor.keyframesOfPath(MirrorPathGate.PINTADO))
    }

    @Test
    fun cambiar_de_camino_no_cambia_la_superficie_del_codex() {
        // Los dos caminos escriben la misma superficie de 600x1024, así que cambiar de camino cambia el
        // productor, no el códec: stop() + configure() cierra el socket de vídeo de la Kove (la lluvia de
        // parpadeos del bolsillo, `frames=0 bytes=0KB`). La mesa de bits por camino deja la misma
        // anchura y la misma altura en los dos caminos.
        val w = 600
        val h = 1024
        assertEquals(w * h * TftBitFactor.PHOTO, w * h * TftBitFactor.ofPath(MirrorPathGate.ESPEJO, 0))
        assertEquals(w * h * TftBitFactor.ROAD, w * h * TftBitFactor.ofPath(MirrorPathGate.PINTADO, GoogleMap.MAP_TYPE_NORMAL))
    }
}
