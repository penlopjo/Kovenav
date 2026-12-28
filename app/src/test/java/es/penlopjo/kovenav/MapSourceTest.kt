package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MapSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T4.1 (P4b): la regla pura del conmutador de cartografía. [MapSource] es la elección del rider
 *  entre Google (en línea, el defecto) y OSM descargado con Mapsforge; la parte pura — la clave que
 *  viaja en las prefs y el aviso contextual de «OSM sin zona» — se prueba aquí, y el pegamento
 *  (SharedPreferences, UI) no. */
class MapSourceTest {

    @Test
    fun `the stored key round-trips`() {
        MapSource.entries.forEach { source ->
            assertEquals(source, MapSource.fromKey(source.key))
        }
    }

    @Test
    fun `an unknown stored key falls back to google`() {
        // La preferencia corrupta o de una versión vieja no puede dejar la app sin cartografía.
        assertEquals(MapSource.Google, MapSource.fromKey("raster-de-otro-mundo"))
        assertEquals(MapSource.Google, MapSource.fromKey(""))
    }

    @Test
    fun `osm without a downloaded zone warns`() {
        assertTrue(MapSource.warnsNoZone(MapSource.Osm, downloadedZones = 0))
    }

    @Test
    fun `osm with a zone does not warn`() {
        assertFalse(MapSource.warnsNoZone(MapSource.Osm, downloadedZones = 1))
    }

    @Test
    fun `google never warns about zones`() {
        // Google es en línea: no necesita zona descargada, nunca avisa.
        assertFalse(MapSource.warnsNoZone(MapSource.Google, downloadedZones = 0))
    }

    // --- La oferta contextual OFFROAD → OSM (T4.1, punto 5 del diseño) ---

    @Test
    fun `the osm offer shows on an offroad route with google`() {
        assertTrue(MapSource.offerVisible(legalPathsOnly = true, source = MapSource.Google, dismissed = false))
    }

    @Test
    fun `the osm offer stays hidden when osm is already the map`() {
        // Si el rider ya escogió OSM, no hay nada que ofrecer: la oferta sólo existe sobre Google.
        assertFalse(MapSource.offerVisible(legalPathsOnly = true, source = MapSource.Osm, dismissed = false))
    }

    @Test
    fun `the osm offer stays hidden on a road route`() {
        // ONROAD (el SDK de Google) no es camino OSM: no se ofrece nada.
        assertFalse(MapSource.offerVisible(legalPathsOnly = false, source = MapSource.Google, dismissed = false))
    }

    @Test
    fun `a dismissed offer stays hidden until the family changes`() {
        // «Ahora no» se respeta hasta que cambia la familia de caminos (memoria de sesión).
        assertFalse(MapSource.offerVisible(legalPathsOnly = true, source = MapSource.Google, dismissed = true))
    }
}