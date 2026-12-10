package es.penlopjo.kovenav

import es.penlopjo.kovenav.mirror.PanelTraceGate
import es.penlopjo.kovenav.mirror.PanelTraceSig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * La huella del panel pintado: una línea cuando cambia algo que el campo lee y un latido cada
 * 3 s cuando nada cambia. Evidencia de campo del 2026-12-10: la foto de la TFT encendida
 * (`tftEncendida2.jpg`, 18:49) no casaba con el log porque la única línea de la guía era la
 * transición de visibilidad de cabecera y pie; el recorte de la botonera y del raíl es de
 * **geometría**, y la geometría no se escribía en ningún sitio.
 */
class PanelTraceTest {

    private fun sig(
        headerVis: Boolean = true,
        headerH: Int = 88,
        footerVis: Boolean = true,
        footerY: Int = 976,
        tilesW: Int = 96,
        railH: Int = 400,
        teleW: Int = 120,
        bandTop: Int = 8,
        bandBottom: Int = 1016,
        navRunning: Boolean = true,
        tbt: String = "Gira a la derecha",
    ) = PanelTraceSig(
        headerVis = headerVis,
        headerW = 600,
        headerH = headerH,
        footerVis = footerVis,
        footerW = 600,
        footerH = 48,
        footerY = footerY,
        tilesW = tilesW,
        railH = railH,
        teleW = teleW,
        bandTop = bandTop,
        bandBottom = bandBottom,
        navRunning = navRunning,
        tbt = tbt,
    )

    @Test
    fun `la primera firma sale con la medida de todas las piezas`() {
        PanelTraceGate.reset()
        val line = PanelTraceGate.line(sig(), nowMs = 0)
        assertNotNull(line)
        assertEquals(
            "huella del panel: cab 600x88@0 vis 1 · pie 600x48@976 vis 1 · " +
                "botonera 96px · raíl 400px · telemetría 120px · bandas 8..1016 · " +
                "nav 1 · turno «Gira a la derecha»",
            line,
        )
    }

    @Test
    fun `una firma repetida dentro de los 3 s no escribe nada`() {
        PanelTraceGate.reset()
        assertNotNull(PanelTraceGate.line(sig(), nowMs = 0))
        assertNull(PanelTraceGate.line(sig(), nowMs = 1_000))
        assertNull(PanelTraceGate.line(sig(), nowMs = 2_999))
    }

    @Test
    fun `la firma repetida al tercer segundo es el latido`() {
        PanelTraceGate.reset()
        assertNotNull(PanelTraceGate.line(sig(), nowMs = 0))
        assertNull(PanelTraceGate.line(sig(), nowMs = 2_999))
        assertNotNull(PanelTraceGate.line(sig(), nowMs = 3_000))
    }

    @Test
    fun `cualquier pieza que cambia escribe la huella al instante`() {
        val pieces: List<PanelTraceSig> = listOf(
            sig(headerVis = false),
            sig(headerH = 92),
            sig(footerVis = false),
            sig(footerY = 980),
            sig(tilesW = 88),
            sig(railH = 380),
            sig(teleW = 132),
            sig(bandTop = 12),
            sig(bandBottom = 1008),
            sig(navRunning = false),
            sig(tbt = "Continúa recto"),
        )
        pieces.forEach { next ->
            PanelTraceGate.reset()
            assertNotNull(PanelTraceGate.line(sig(), nowMs = 0))
            assertNotNull("la pieza medida debe cambiar la línea: $next", PanelTraceGate.line(next, nowMs = 100))
        }
    }
}