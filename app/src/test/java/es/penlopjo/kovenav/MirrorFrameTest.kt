package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MirrorFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * La geometría de la vía espejo, medida sobre el teléfono del bolsillo (1080x2400 a 450 dpi, el Xiaomi
 * 24117RN76E de la tanda del 2026-11-28, `wm density` = 450, `pantalla TFT OFF` y el espejo **estirado**
 * el 2026-11-24) y sobre la panel de la Kove (600x1024, la superficie del encoder, a 320 dpi).
 *
 * kovemirror (`ProjectionEncoder.createVirtualDisplay`) crea la display con el **aspect del teléfono**, y la
 * app la crea con el de la panel: una display de aspect de panel reproduce la pantalla del teléfono
 * desproporcionada, y el shader la estira contra la superficie. Los tests fijan los números de la mesa para
 * que la display y el recorte no puedan volver atrás.
 *
 * **La conversión del pad es la que el campo midió mal el 2026-11-28**: la mesa pasaba los mm del pad con la
 * dpi de la panel (320), y el pad se pide en mm de la pantalla del teléfono, cuya densidad medida es 450.
 * `23.0 mm` salía como `290 px de display`; con la densidad del teléfono y la escala de la display
 * (600/1080) son 407 px del teléfono y 226 px de la display. Los tests fijan las dos conversiones.
 */
class MirrorFrameTest {

    private val phoneW = 1080
    private val phoneH = 2400
    /** La densidad medida del teléfono (`wm density`), la unidad en la que el rider pide el pad. */
    private val phoneDpi = 450
    /** La dpi que `MirrorService` da a la display virtual, la que fija el suelo de la letra en mm de panel. */
    private val tftDpi = 320

    @Test
    fun la_display_hace_el_aspect_del_telefono() {
        // El Xiaomi: 600 · 2400/1080 = 1333. La display del teléfono, no la de la panel.
        assertEquals(600 to 1333, MirrorFrame.displayOf(phoneW, phoneH))
        assertEquals(600 to 1300, MirrorFrame.displayOf(1080, 2340))
        // Un teléfono cuadrado da la panel; sin medidas del teléfono la mesa cae a la panel.
        assertEquals(600 to 600, MirrorFrame.displayOf(1080, 1080))
        assertEquals(600 to 1024, MirrorFrame.displayOf(0, 0))
    }

    @Test
    fun la_superficie_del_encoder_no_cambia() {
        // La display hace siempre 600 px de ancho, el ancho de la panel: cambiar de camino no cambia la
        // superficie del códec, y un códec que se reconfigura cierra el socket de vídeo de la Kove.
        assertTrue(MirrorFrame.displayOf(phoneW, phoneH).first == MirrorFrame.PANEL_W)
        assertTrue(MirrorFrame.displayOf(1440, 3200).first == MirrorFrame.PANEL_W)
        assertEquals(600, MirrorFrame.PANEL_W)
        assertEquals(1024, MirrorFrame.PANEL_H)
    }

    @Test
    fun estira_y_encaja_no_cortan_nada() {
        // Los dos modos que muestran la pantalla entera no cortan franja: `estira` llena la panel y
        // `encaja` encaja con bandas de negro.
        assertEquals(0, MirrorFrame.cropOf(MirrorFrame.STRETCH, phoneW, phoneH, phoneDpi, tftDpi, 850, 1900, 0f, 0f).topPx)
        assertEquals(0, MirrorFrame.cropOf(MirrorFrame.STRETCH, phoneW, phoneH, phoneDpi, tftDpi, 850, 1900, 0f, 0f).bottomPx)
        assertEquals(0, MirrorFrame.cropOf(MirrorFrame.FIT, phoneW, phoneH, phoneDpi, tftDpi, 850, 1900, 0f, 0f).topPx)
    }

    @Test
    fun la_banda_de_arriba_recorta_lo_que_midio_el_panel_de_capas() {
        // La banda medida en px de la raíz del teléfono (850 px, `MapTopBand.bandPx` de la tanda del
        // panel de capas) pasa a px de la display con el factor de la display (1333/2400 = 0,555).
        val cut = MirrorFrame.cropOf(MirrorFrame.CROP, phoneW, phoneH, phoneDpi, tftDpi, 850, -1, 0f, 0f)
        // 850 · 1333/2400 = 472 px de display.
        assertEquals(472, cut.topPx)
    }

    @Test
    fun la_banda_de_abajo_recorta_la_carta_de_ruta_y_el_footer() {
        // `MapBottomBand.topPx` es el borde de **arriba** de la carta de ruta y del footer del SDK: la
        // franja que se corta es la pantalla menos ese borde.
        val cut = MirrorFrame.cropOf(MirrorFrame.CROP, phoneW, phoneH, phoneDpi, tftDpi, 850, 1900, 0f, 0f)
        // 850 → 472 px de display arriba, (2400-1900)=500 → 278 px de display abajo.
        assertEquals(472, cut.topPx)
        assertEquals(278, cut.bottomPx)
        assertEquals(1333 - cut.topPx - cut.bottomPx, cut.stripH(1333))
    }

    @Test
    fun la_banda_vacia_de_abajo_es_cero_y_no_la_pantalla() {
        // `-1` es la banda vacía: nada cuelga del borde de abajo, así que el hueco es 0, no la pantalla entera.
        val cut = MirrorFrame.cropOf(MirrorFrame.CROP, phoneW, phoneH, phoneDpi, tftDpi, 0, -1, 0f, 0f)
        assertEquals(0, cut.bottomPx)
        assertEquals(0, cut.topPx)
        assertEquals(1333, cut.stripH(1333))
    }

    @Test
    fun el_pad_del_rider_sube_el_corte_por_encima_de_la_banda() {
        // El pad se pide en mm de la pantalla del teléfono, con la densidad **medida** del teléfono (450), y
        // se escala a la display con 600/1080. Lo que el campo midió mal el 2026-11-28: `23.0 mm` dado como
        // `290 px` con la dpi de la panel. Lo correcto: 23 mm = 407 px del teléfono = 226 px de display.
        assertEquals(407, MirrorFrame.mmToPhonePx(23f, phoneDpi))
        assertEquals(226, MirrorFrame.phonePxToDisplayPx(407, phoneH, 1333))
        // Un pad de 60 mm (1063 px del teléfono, 590 de display) pasa por encima de la banda medida de 472,
        // y un pad de 10 mm (177 px del teléfono, 98 de display) queda por debajo de la banda.
        assertEquals(1063, MirrorFrame.mmToPhonePx(60f, phoneDpi))
        assertEquals(590, MirrorFrame.cropOf(MirrorFrame.CROP, phoneW, phoneH, phoneDpi, tftDpi, 850, -1, 60f, 0f).topPx)
        assertEquals(472, MirrorFrame.cropOf(MirrorFrame.CROP, phoneW, phoneH, phoneDpi, tftDpi, 850, -1, 10f, 0f).topPx)
    }

    @Test
    fun el_suelo_de_la_letra_no_deja_franja_por_debajo_de_la_carta() {
        // El pad del rider puede comerse la pantalla, y el corte se detiene en el suelo de la letra (22 mm de
        // la panel de la Kove, 277 px de display): una franja cortada por debajo de la carta de letras es una
        // carta que el rider no lee a 60 km/h.
        val floor = MirrorFrame.stripFloorPx(tftDpi)
        assertEquals(277, floor)
        val pad = MirrorFrame.cropOf(MirrorFrame.CROP, phoneW, phoneH, phoneDpi, tftDpi, 0, -1, 60f, 60f)
        assertEquals(floor, pad.stripH(1333))
        val soft = MirrorFrame.cropOf(MirrorFrame.CROP, phoneW, phoneH, phoneDpi, tftDpi, 0, -1, 30f, 30f)
        assertTrue(soft.stripH(1333) > floor)
    }

    @Test
    fun el_paso_del_mando_sube_y_al_techo_vuelve_a_cero() {
        // La misma regla del slider de transparencia: `●` sube 1 mm y al techo vuelve a 0.
        assertEquals(1f, MirrorFrame.stepUpMm(0f))
        assertEquals(MirrorFrame.PAD_MIN_MM, MirrorFrame.stepUpMm(MirrorFrame.PAD_MAX_MM))
    }

    @Test
    fun el_corte_no_corta_mas_de_lo_que_hay() {
        // Una banda que ocupa toda la pantalla (700 px de una display de 700) no puede dejar franja de 0: el
        // corte se detiene en el suelo, y la franja que queda es el suelo.
        val cut = MirrorFrame.cropOf(MirrorFrame.CROP, 600, 700, phoneDpi, tftDpi, 700, 0, 0f, 0f)
        val floor = MirrorFrame.stripFloorPx(tftDpi)
        assertEquals(700 - floor, cut.topPx)
        assertEquals(0, cut.bottomPx)
        assertEquals(floor, cut.stripH(700))
    }

    @Test
    fun encaja_deja_bandas_de_negro_a_los_lados_y_recorta_no() {
        // `encaja`: la escala es la mínima (600/600 = 1, 1024/1333 = 0,768), y el sobrante de ancho se
        // reparte a los dos lados. `recorta` y `estira` no dejan banda: llenan el ancho.
        assertEquals(70, MirrorFrame.letterboxPx(MirrorFrame.FIT, phoneW, phoneH))
        assertEquals(0, MirrorFrame.letterboxPx(MirrorFrame.CROP, phoneW, phoneH))
        assertEquals(0, MirrorFrame.letterboxPx(MirrorFrame.STRETCH, phoneW, phoneH))
    }

    @Test
    fun el_encaje_de_estira_llena_la_panel_y_no_recorta() {
        val e = MirrorFrame.encajeOf(MirrorFrame.STRETCH, phoneW, phoneH, MirrorFrame.Cut(0, 0))
        assertEquals(0, e.x)
        assertEquals(0, e.y)
        assertEquals(600, e.w)
        assertEquals(1024, e.h)
        assertEquals(0f, e.v0, 0.0001f)
        assertEquals(1f, e.v1, 0.0001f)
    }

    @Test
    fun el_encaje_de_encaja_deja_bandas_a_los_lados_y_no_deforma() {
        // La escala es la mínima (600/600 = 1, 1024/1333 = 0,768), así que el alto llena la panel y el ancho
        // sobra a los dos lados: la letra del teléfono se ve igual que en el teléfono.
        val e = MirrorFrame.encajeOf(MirrorFrame.FIT, phoneW, phoneH, MirrorFrame.Cut(0, 0))
        assertEquals(461, e.w)
        assertEquals(1024, e.h)
        assertEquals(69, e.x)
        assertEquals(0, e.y)
        assertEquals(0f, e.v0, 0.0001f)
        assertEquals(1f, e.v1, 0.0001f)
    }

    @Test
    fun el_encaje_de_recorta_pinta_la_franja_a_su_tamano_natural() {
        // La franja entre las bandas medidas (472 px de display arriba, 278 abajo, de una display de 1333)
        // son 583 px de franja. La escala es la mínima (600/600 = 1, 1024/583 = 1,76), así que la franja
        // entra a su tamaño natural: **la mesa no estira**, y las bandas de negro (220 px arriba y abajo) son
        // el sitio que la panel no usa. La línea de la franja en el teléfono de 1,8 mm sigue midiendo
        // 1,8 mm en la TFT, que es lo que el rider pide.
        val cut = MirrorFrame.cropOf(MirrorFrame.CROP, phoneW, phoneH, phoneDpi, tftDpi, 850, 1900, 0f, 0f)
        val e = MirrorFrame.encajeOf(MirrorFrame.CROP, phoneW, phoneH, cut)
        assertEquals(600, e.w)
        assertEquals(583, e.h)
        assertEquals(0, e.x)
        assertEquals(220, e.y)
        // La textura que se muestrea es la franja: v de 472/1333 a (1333-278)/1333, las dos bandas fuera.
        assertEquals(472f / 1333f, e.v0, 0.0001f)
        assertEquals(1055f / 1333f, e.v1, 0.0001f)
        // La escala nunca pasa de 1: `recorta` no puede estirar la letra del teléfono.
        assertTrue(e.w <= 600 && e.h <= 1333)
    }

    @Test
    fun recorta_sin_bandas_es_encaja_y_no_llena_la_panel() {
        // Una display de 1333 en una panel de 1024 no puede llenar la panel sin estirar: sin corte la franja
        // es la pantalla entera, la escala es 1024/1333 = 0,768, y el encaje es el mismo de `encaja`.
        val e = MirrorFrame.encajeOf(MirrorFrame.CROP, phoneW, phoneH, MirrorFrame.Cut(0, 0))
        assertEquals(461, e.w)
        assertEquals(1024, e.h)
        assertEquals(69, e.x)
    }

    @Test
    fun la_linea_de_estado_lee_lo_que_el_rider_ve() {
        val cut = MirrorFrame.cropOf(MirrorFrame.CROP, phoneW, phoneH, phoneDpi, tftDpi, 850, 1900, 23f, 0f)
        val line = MirrorFrame.stateLine(MirrorFrame.CROP, phoneW, phoneH, phoneDpi, tftDpi, cut, 23f, 0f)
        assertTrue(line.contains("600x1333"))
        assertTrue(line.contains("0.450"))
        assertTrue(line.contains("recorta"))
        assertTrue(line.contains("franja recortada ${cut.topPx}+${cut.bottomPx} px"))
        assertTrue(line.contains("${cut.stripH(1333)} px de pantalla"))
        // El pad se lee en la unidad que el rider pidió (mm de la pantalla del teléfono), y la densidad con
        // la que se convirtió está en la línea, para poder comprobar la conversión desde el log de campo.
        assertTrue(line.contains("pad pedido 23.0 mm arriba"))
        assertTrue(line.contains("densidad del teléfono 450"))
    }
}
