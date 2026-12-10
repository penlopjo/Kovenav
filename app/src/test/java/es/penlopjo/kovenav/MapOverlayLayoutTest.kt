package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MapOverlayLayout
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * **La regla del mapa como protagonista** (decisión del rider 2026-12-10): todo elemento que se
 * monta sobre el mapa (cartas, píldora, columna de teselas, telemetría) cuelga de los bordes de su
 * superficie con el borde mínimo ([es.penlopjo.kovenav.ui.theme.KoveSpace] `EDGE`), y la franja
 * inferior reparte el ancho entre la carta de ruta y la telemetría **sin solape**: la carta toma
 * lo que queda después del borde, del hueco y de la telemetría medida.
 *
 * Evidencia de campo 2026-12-10 (`C:\Borrar\MapaTelefono.jpg`): con la carta fijada a `0.78` y la
 * telemetría colgada a la derecha, el texto «la carta está vacía: un desti…» desaparecía bajo la
 * tarjeta de telemetría. Y el padding aplicado dos veces (llamada + [BottomCards]) dejaba 24 dp por
 * lado: «casi no queda mapa entre ellas».
 */
class MapOverlayLayoutTest {

    @Test
    fun edge_px_is_the_token_scaled_by_the_density() {
        // 4 dp de borde mínimo: 11 px en el teléfono (2.8125), 8 px en la TFT (2.0).
        assertEquals(11, MapOverlayLayout.edgePx(2.8125f, 4f))
        assertEquals(8, MapOverlayLayout.edgePx(2.0f, 4f))
        // Entradas cero: el borde no puede nacer negativo ni NaN.
        assertEquals(0, MapOverlayLayout.edgePx(0f, 4f))
        assertEquals(0, MapOverlayLayout.edgePx(2.0f, 0f))
    }

    @Test
    fun route_card_takes_what_is_left_after_edge_gap_and_measured_telemetry() {
        // Teléfono 1080 px, telemetría medida 566 px, borde 11, hueco 28: la carta acaba donde
        // empieza el hueco de la telemetría -- solape imposible por construcción.
        val surface = 1080
        val tele = 566
        val edge = 11
        val gap = 28
        val route = MapOverlayLayout.routeWidthPx(surface, tele, edge, gap)
        assertEquals(1080 - 2 * edge - gap - tele, route)
        val routeRight = edge + route
        val teleLeft = surface - edge - tele
        assertEquals(teleLeft - gap, routeRight)
    }

    @Test
    fun without_telemetry_the_card_pays_only_the_two_edges() {
        assertEquals(1080 - 2 * 11, MapOverlayLayout.routeWidthPx(1080, 0, 11, 28))
        // Telemetría medida más ancha que lo que queda: la carta se queda en cero, no en negativo.
        assertEquals(0, MapOverlayLayout.routeWidthPx(300, 290, 11, 28))
    }

    @Test
    fun zero_surface_falls_back_to_zero_and_never_to_negative() {
        assertEquals(0, MapOverlayLayout.routeWidthPx(0, 566, 11, 28))
        assertEquals(0, MapOverlayLayout.routeWidthPx(-5, 0, 11, 28))
        assertEquals(0, MapOverlayLayout.telemetryLeftPx(0, 566, 11))
    }

    @Test
    fun telemetry_hugs_the_right_edge_and_the_card_hugs_the_left_one() {
        // La telemetría cuelga del borde derecho con el borde mínimo: su izquierda es la superficie
        // menos el borde menos su ancho medido.
        assertEquals(1080 - 11 - 566, MapOverlayLayout.telemetryLeftPx(1080, 566, 11))
    }

    @Test
    fun painted_bands_hang_on_the_visible_edges_when_guidance_is_hidden() {
        // Campo 2026-12-10 18:06 (ImagenTFTEncendido.jpg): el chrome del firmware (18:06 / GEAR /
        // RPM) vive FUERA de la ventana de vídeo. Campo 2026-12-10 19:22 (PantallaNoche.jpg): el
        // firmware además recorta bordes del vídeo, así que las bandas cuelgan del área visible
        // (TftVisibleArea), no del borde del lienzo en bruto.
        assertEquals(48, MapOverlayLayout.bandTopPx(1024, false, 0, 8, 48))
        assertEquals(1024 - 48, MapOverlayLayout.bandBottomPx(1024, false, 0, 8, 48))
    }

    @Test
    fun guidance_header_and_footer_still_own_their_strips_when_visible() {
        // Con guidance visible la cabecera cuelga del inset del chrome y mide desde ahí; el pie
        // acaba en el inset inferior: las bandas son la medida real (norma dura 4) dentro del
        // área que el rider ve, no dentro del lienzo recortado.
        assertEquals(48 + 128, MapOverlayLayout.bandTopPx(1024, true, 128, 8, 48))
        assertEquals(1024 - (48 + 256), MapOverlayLayout.bandBottomPx(1024, true, 256, 8, 48))
        // Una cabecera medida más pequena que el borde mínimo no se come el borde visible.
        assertEquals(48 + 4, MapOverlayLayout.bandTopPx(1024, true, 4, 8, 48))
    }

    @Test
    fun painted_bands_on_a_dead_canvas_fall_back_to_zero() {
        assertEquals(0, MapOverlayLayout.bandTopPx(0, false, 128, 8, 48))
        assertEquals(0, MapOverlayLayout.bandBottomPx(0, true, 256, 8, 48))
    }
}