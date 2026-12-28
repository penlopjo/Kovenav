package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MapTrack
import es.penlopjo.kovenav.core.MapTracks
import es.penlopjo.kovenav.core.TrackAlpha
import es.penlopjo.kovenav.core.TrackColor
import es.penlopjo.kovenav.core.TrackStyle
import es.penlopjo.kovenav.core.TrackWidth
import es.penlopjo.kovenav.core.colorWord
import es.penlopjo.kovenav.core.widthWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Todo Fase D, D5 — el gestor GPX multi-fichero en código **puro**: los interruptores (visible,
 * dirección), los ciclos de estilo, la regla de nombre (la misma mesa que la biblioteca), el
 * envolvente para encuadrar y la ida y vuelta del JSON. El fichero corrupto es lista vacía y un
 * token desconocido es el defecto: leer es generoso, escribir estricto.
 */
class MapTracksTest {

    private fun track(
        id: String = "t1",
        name: String = "Casa",
        pts: List<Pair<Double, Double>> = listOf(40.0 to -4.0, 40.1 to -4.1),
        visible: Boolean = true,
        inverted: Boolean = false,
        style: TrackStyle = TrackStyle(),
    ) = MapTrack(id, name, pts, visible, inverted, style)

    @Test
    fun laTrackPorDefectoSeVe() {
        val t = track()
        assertTrue(t.visible)
        assertFalse(t.inverted)
        assertEquals(TrackStyle(TrackColor.ROAD, TrackWidth.ROAD, TrackAlpha.SOLID), t.style)
        assertEquals(1, MapTracks.visible(listOf(t)).size)
    }

    @Test
    fun elInterruptorDeVisibilidadSacaYDevuelve() {
        val t = track()
        val off = MapTracks.withVisible(t, false)
        assertFalse(off.visible)
        // La lista tiene dos: la visible se queda, la apagada sale.
        assertEquals(1, MapTracks.visible(listOf(t, off)).size)
        // La visibilidad no toca los puntos ni el estilo.
        assertEquals(t.points, MapTracks.drawnPoints(off))
    }

    @Test
    fun invertirDaLaVueltaALaLinea() {
        val t = track(pts = listOf(40.0 to -4.0, 40.1 to -4.1, 40.2 to -4.2))
        val inv = MapTracks.withInverted(t, true)
        assertEquals(listOf(40.2 to -4.2, 40.1 to -4.1, 40.0 to -4.0), MapTracks.drawnPoints(inv))
        // Doble vuelta: la línea original.
        assertEquals(t.points, MapTracks.drawnPoints(MapTracks.withInverted(inv, false)))
    }

    @Test
    fun elCicloDeColorDaLaVuelta() {
        var t = track()
        val esperado = listOf(TrackColor.ACCENT, TrackColor.ALERT, TrackColor.INK, TrackColor.EARTH, TrackColor.ROAD)
        for (e in esperado) {
            t = MapTracks.cycleColor(t)
            assertEquals(e, t.style.color)
        }
    }

    @Test
    fun elCicloDeGrosorYTransparenciaDanLaVuelta() {
        var t = track()
        t = MapTracks.cycleWidth(t)
        assertEquals(TrackWidth.BOLD, t.style.width)
        t = MapTracks.cycleWidth(t)
        assertEquals(TrackWidth.THIN, t.style.width)
        t = MapTracks.cycleAlpha(t)
        assertEquals(TrackAlpha.SOFT, t.style.alpha)
        t = MapTracks.cycleAlpha(t)
        assertEquals(TrackAlpha.GHOST, t.style.alpha)
        t = MapTracks.cycleAlpha(t)
        assertEquals(TrackAlpha.SOLID, t.style.alpha)
    }

    @Test
    fun importarConNombreRepiteSustituyeYQuedaLaId() {
        val t1 = track("t1", "Casa")
        val nueva = MapTracks.add(listOf(t1), track("t2", "Trabajo"))
        assertEquals(2, nueva.size)
        // «CASA » es la misma track que «Casa» (la mesa de nombres de la biblioteca): sustituye
        // puntos y estilo, y se queda su id y su nombre originales.
        val restyled = MapTrack("cualquiera", "CASA ", listOf(41.0 to -5.0), style = TrackStyle(TrackColor.ALERT))
        val sust = MapTracks.add(nueva, restyled)
        assertEquals(2, sust.size)
        assertEquals("t1", sust[0].id)
        assertEquals("Casa", sust[0].name)
        assertEquals(listOf(41.0 to -5.0), sust[0].points)
        assertEquals(TrackColor.ALERT, sust[0].style.color)
    }

    @Test
    fun quitarPorIdSacaLaTrack() {
        val lista = listOf(track("t1"), track("t2", "Trabajo"))
        assertEquals(1, MapTracks.remove(lista, "t1").size)
        // Quitar una id que no está deja la lista igual.
        assertEquals(2, MapTracks.remove(lista, "no-existe").size)
    }

    @Test
    fun elEnvolventeCubreLasVisibles() {
        val a = track("t1", "Casa", listOf(40.0 to -4.0, 40.2 to -4.2))
        val b = track("t2", "Trabajo", listOf(41.0 to -5.0), visible = false)
        val env = MapTracks.bounds(listOf(a, b))
        assertEquals(40.0, env!!.minLat, 1e-9)
        assertEquals(40.2, env.maxLat, 1e-9)
        assertEquals(-4.2, env.minLng, 1e-9)
        assertEquals(-4.0, env.maxLng, 1e-9)
        // Sin tracks visibles no hay envolvente.
        assertNull(MapTracks.bounds(listOf(b)))
        assertNull(MapTracks.bounds(emptyList()))
    }

    @Test
    fun laTrackInvertidaDaElMismoEnvolvente() {
        val a = track("t1", "Casa", listOf(40.0 to -4.0, 40.2 to -4.2))
        val inv = MapTracks.withInverted(a, true)
        assertEquals(MapTracks.bounds(listOf(a)), MapTracks.bounds(listOf(inv)))
    }

    @Test
    fun idaYVueltaDelJson() {
        val lista = listOf(
            track("t1", "Casa", listOf(40.0 to -4.0, 40.1 to -4.1)),
            MapTrack("t2", "Trabajo", listOf(41.0 to -5.0), visible = false, inverted = true,
                style = TrackStyle(TrackColor.ALERT, TrackWidth.BOLD, TrackAlpha.GHOST)),
        )
        val leidas = MapTracks.decode(MapTracks.encode(lista))
        assertEquals(lista, leidas)
    }

    @Test
    fun elFicheroCorruptoEsListaVacia() {
        assertEquals(emptyList<MapTrack>(), MapTracks.decode(""))
        assertEquals(emptyList<MapTrack>(), MapTracks.decode("   "))
        assertEquals(emptyList<MapTrack>(), MapTracks.decode("{basura sin cerrar"))
        assertEquals(emptyList<MapTrack>(), MapTracks.decode("[1,2,3]"))
    }

    @Test
    fun leerEsGeneroso() {
        // Track sin estilo ni interruptores: defectos (visible, estilo por defecto).
        val sinEstilo = """{"tracks":[{"id":"t1","name":"Casa","points":[[40.0,-4.0]]}]}"""
        val t = MapTracks.decode(sinEstilo).single()
        assertTrue(t.visible)
        assertFalse(t.inverted)
        assertEquals(TrackStyle(), t.style)
        // Token desconocido (un fichero de una versión futura): el defecto, no un crash.
        val raro = """{"tracks":[{"id":"t1","name":"Casa","points":[[40.0,-4.0]],
            "style":{"color":"ARCOIRIS","width":"GORDO","alpha":13}}]}"""
        val t2 = MapTracks.decode(raro).single()
        assertEquals(TrackColor.ROAD, t2.style.color)
        assertEquals(TrackWidth.ROAD, t2.style.width)
        assertEquals(TrackAlpha.SOLID, t2.style.alpha)
        // Un par de puntos roto se salta; el resto se queda.
        val roto = """{"tracks":[{"id":"t1","name":"Casa","points":[[40.0],[40.1,-4.1]]}]}"""
        assertEquals(listOf(40.1 to -4.1), MapTracks.decode(roto).single().points)
    }

    @Test
    fun `las palabras que lee el rider cubren la mesa entera`() {
        // La mesa de palabras (norma dura 5): el log y el chip leen la misma, y ningún token
        // (`ROAD`, `THIN`) llega a los ojos del rider.
        assertEquals(
            listOf("amarilla de carretera", "cian de acento", "roja de alerta", "tinta clara", "tierra"),
            TrackColor.entries.map { colorWord(it) },
        )
        assertEquals(listOf("fina", "mediana", "gruesa"), TrackWidth.entries.map { widthWord(it) })
    }
}