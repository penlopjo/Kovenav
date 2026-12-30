package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MapSource
import es.penlopjo.kovenav.core.MapViewKind
import es.penlopjo.kovenav.core.MapViews
import org.junit.Assert.assertEquals
import org.junit.Test

class MapViewsTest {

    @Test
    fun `google tiene las cuatro vistas de siempre`() {
        assertEquals(
            listOf(MapViewKind.NORMAL, MapViewKind.SATELLITE, MapViewKind.HYBRID, MapViewKind.TERRAIN),
            MapViews.viewsOf(MapSource.Google),
        )
    }

    @Test
    fun `osm tiene su vista y la ortofoto, no las cuatro de google`() {
        // Rider 2026-12-30: los iconos de Mapa/Foto/Híbrida/Relieve no tienen sentido en OSM;
        // la ortofoto (PNOA) sí: es la foto del rider sobre la carta OSM (lote 2).
        assertEquals(listOf(MapViewKind.OSM, MapViewKind.ORTO), MapViews.viewsOf(MapSource.Osm))
    }

    @Test
    fun `la fila de google es la misma tabla que pinta la tarjeta`() {
        assertEquals(MapViews.googleOnly, MapViews.viewsOf(MapSource.Google))
    }
}