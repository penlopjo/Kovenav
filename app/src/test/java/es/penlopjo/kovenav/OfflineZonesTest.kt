package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OfflineZones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T4.1: el catálogo de zonas offline (parte pura). Fija lo medido el 2026-12-23 contra
 *  `data.bbbike.org`: 18 zonas (16 comunidades + Ceuta + Melilla), **sin Canarias** (BBBike no
 *  la pre-genera, y su slug no se inventa), y el patrón de URL del zip y de su `.md5`. Los
 *  tamaños no se prueban aquí: cambian con la regeneración semanal y se piden con HEAD al
 *  descargar (no van en el catálogo). */
class OfflineZonesTest {

    @Test
    fun `the catalog holds the 18 measured zones`() {
        assertEquals(18, OfflineZones.all.size)
    }

    @Test
    fun `slugs are unique`() {
        val slugs = OfflineZones.all.map { it.slug }
        assertEquals(slugs.size, slugs.distinct().size)
    }

    @Test
    fun `castilla y leon resolves to its name`() {
        assertEquals("Castilla y León", OfflineZones.bySlug("castilla-y-leon")?.name)
    }

    @Test
    fun `canarias is not in the catalog`() {
        // Medido 2026-12-23: BBBike no pre-genera Canarias (0 coincidencias en el índice).
        assertNull(OfflineZones.bySlug("canarias"))
    }

    @Test
    fun `the zip url follows the measured pattern`() {
        assertEquals(
            "https://data.bbbike.org/osm/mapsforge/region/europe/spain/castilla-y-leon/" +
                "castilla-y-leon.osm.mapsforge-osm.zip",
            OfflineZones.zipUrl("castilla-y-leon"),
        )
    }

    @Test
    fun `the md5 url accompanies the zip`() {
        assertEquals(OfflineZones.zipUrl("galicia") + ".md5", OfflineZones.md5Url("galicia"))
    }

    @Test
    fun `every zone url hangs from the spain base and carries its slug`() {
        OfflineZones.all.forEach { zone ->
            val url = OfflineZones.zipUrl(zone.slug)
            assertTrue(url.startsWith("https://data.bbbike.org/osm/mapsforge/region/europe/spain/"))
            assertTrue(url.contains("/${zone.slug}/${zone.slug}.osm.mapsforge-osm.zip"))
        }
    }
}