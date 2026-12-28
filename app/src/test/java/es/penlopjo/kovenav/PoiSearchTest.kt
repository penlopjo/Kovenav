package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.PoiSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Todo Fase D, D3 — las reglas puras de la búsqueda de POI offline ([PoiSearch]): categorías por
 * tags OSM, radio, orden, duplicados y tiles. Todo en JVM: la app camina este mismo código (la
 * regla de [GpxKml]).
 */
class PoiSearchTest {

    private fun raw(lat: Double, lng: Double, name: String, vararg tags: Pair<String, String>) =
        PoiSearch.Raw(lat, lng, name, tags.toList())

    @Test
    fun laCategoriaSaleDeLosTagsOsm() {
        assertEquals(PoiSearch.Cat.FUEL, PoiSearch.categoryOf(listOf("amenity" to "fuel")))
        assertEquals(PoiSearch.Cat.FOOD, PoiSearch.categoryOf(listOf("amenity" to "restaurant")))
        assertEquals(PoiSearch.Cat.FOOD, PoiSearch.categoryOf(listOf("amenity" to "cafe")))
        assertEquals(PoiSearch.Cat.FOOD, PoiSearch.categoryOf(listOf("amenity" to "bar")))
        assertEquals(PoiSearch.Cat.LODGING, PoiSearch.categoryOf(listOf("tourism" to "hotel")))
        assertEquals(PoiSearch.Cat.LODGING, PoiSearch.categoryOf(listOf("tourism" to "hostel")))
        // El orden FUEL > FOOD > LODGING: un bar con habitaciones es comida.
        assertEquals(
            PoiSearch.Cat.FOOD,
            PoiSearch.categoryOf(listOf("amenity" to "bar", "tourism" to "hotel")),
        )
        // Un tag que no es de las tres no hay categoría.
        assertEquals(null, PoiSearch.categoryOf(listOf("amenity" to "bench")))
        assertEquals(null, PoiSearch.categoryOf(emptyList()))
    }

    @Test
    fun nearbyFiltraCategoriaRadioYOrden() {
        val cerca = raw(41.6600, -4.7200, "Repsol", "amenity" to "fuel") // ~0,8 km
        val lejos = raw(41.7500, -4.7200, "Campsa", "amenity" to "fuel") // ~10 km
        val comida = raw(41.6550, -4.7250, "Bar Plaza", "amenity" to "bar")
        val lista = PoiSearch.nearby(
            listOf(lejos, comida, cerca), 41.6539, -4.7245, cat = PoiSearch.Cat.FUEL,
        )
        assertEquals("sólo las gasolineras del radio", listOf("Repsol"), lista.map { it.name })
        // Con radio grande entran las dos, ordenadas por distancia.
        val dos = PoiSearch.nearby(
            listOf(lejos, cerca), 41.6539, -4.7245, radiusM = 50_000.0, cat = PoiSearch.Cat.FUEL,
        )
        assertEquals(listOf("Repsol", "Campsa"), dos.map { it.name })
        assertTrue("la distancia viaja", dos[0].meters < dos[1].meters)
    }

    @Test
    fun nearbyDescartaSinNombreYDuplicados() {
        val sinNombre = raw(41.6600, -4.7200, "", "amenity" to "fuel")
        val dup1 = raw(41.6600, -4.7200, "Repsol", "amenity" to "fuel")
        val dup2 = raw(41.6600, -4.7201, "repsol", "amenity" to "fuel") // otro tile, el mismo
        val lista = PoiSearch.nearby(listOf(sinNombre, dup1, dup2), 41.6539, -4.7245, cat = PoiSearch.Cat.FUEL)
        assertEquals("una vez por POI", listOf("Repsol"), lista.map { it.name })
    }

    @Test
    fun nearbyRespetaElMaximo() {
        val muchos = (1..30).map { raw(41.65 + it * 0.001, -4.72, "Gas $it", "amenity" to "fuel") }
        assertEquals(PoiSearch.MAX_RESULTS, PoiSearch.nearby(muchos, 41.6539, -4.7245, cat = PoiSearch.Cat.FUEL).size)
    }

    @Test
    fun laLineaDelRiderLlevaGlifoNombreYDistancia() {
        val lejos = PoiSearch.Found(PoiSearch.Cat.FUEL, "Repsol", 41.66, -4.72, 1234.0)
        // La coma decimal la pone el locale de la máquina (como `WaypointBearing.label`): la
        // prueba fija la estructura (glifo, nombre, separador, unidad), no el separador.
        val km = "%.1f".format(1.234)
        assertEquals("⛽ Repsol · ${km} km", PoiSearch.lineFor(lejos))
        val cerca = PoiSearch.Found(PoiSearch.Cat.FOOD, "Bar", 41.654, -4.724, 350.0)
        assertEquals("🍴 Bar · 350 m", PoiSearch.lineFor(cerca))
    }

    @Test
    fun tilesAroundCaeElTileConocido() {
        // (0,1°N, 0,1°E) en zoom 1 es el tile deslizante (1, 0): el este del ecuador.
        val tiles = PoiSearch.tilesAround(0.1, 0.1, radiusM = 1000.0, zoom = 1)
        assertTrue("el tile conocido cae", tiles.contains(PoiSearch.TileBox(1, 0, 1)))
    }

    @Test
    fun tilesAroundCubreElRadioYRespetaElTope() {
        val tiles = PoiSearch.tilesAround(41.6539, -4.7245, radiusM = 5000.0, zoom = 14)
        assertTrue("no se queda vacío", tiles.isNotEmpty())
        assertTrue("como máximo MAX_TILES", tiles.size <= PoiSearch.MAX_TILES)
        // El tile del rider cae: el punto está dentro del cuadro que cubren los tiles.
        val n = 1 shl 14
        val x = (((-4.7245 + 180.0) / 360.0 * n).toInt())
        val s = kotlin.math.asinh(tan(Math.toRadians(41.6539)))
        val y = (((1.0 - s / Math.PI) / 2.0 * n).toInt())
        assertTrue("el tile del rider cae", tiles.contains(PoiSearch.TileBox(x, y, 14)))
        // Cada tile casa con el cuadro del rider (ida y vuelta del mapa deslizante).
        val dLat = 5000.0 / 111_320.0
        val dLng = 5000.0 / (111_320.0 * kotlin.math.cos(Math.toRadians(41.6539)))
        for (t in tiles) {
            val lngL = t.x.toDouble() / n * 360.0 - 180.0
            val lngR = (t.x + 1).toDouble() / n * 360.0 - 180.0
            val latT = Math.toDegrees(atan(sinh(Math.PI * (1.0 - 2.0 * t.y / n))))
            val latB = Math.toDegrees(atan(sinh(Math.PI * (1.0 - 2.0 * (t.y + 1) / n))))
            val overlap = lngL <= -4.7245 + dLng && lngR >= -4.7245 - dLng &&
                latB <= 41.6539 + dLat && latT >= 41.6539 - dLat
            assertTrue("el tile $t toca el cuadro", overlap)
        }
        // Un radio enorme se recorta al tope (no 400 tiles).
        assertTrue(PoiSearch.tilesAround(41.6539, -4.7245, radiusM = 500_000.0).size <= PoiSearch.MAX_TILES)
        assertFalse("un radio cero sigue dando el tile del rider",
            PoiSearch.tilesAround(41.6539, -4.7245, radiusM = 0.0).isEmpty())
    }
}