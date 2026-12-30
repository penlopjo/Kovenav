package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OrtoSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrtoSourceTest {

    @Test
    fun `la url es un GetTile WMTS con capa rejilla y coordenada de tesela`() {
        val url = OrtoSource.tileUrl(14, 7975, 6100)
        assertTrue(url.startsWith(OrtoSource.ENDPOINT))
        assertTrue(url.contains("request=GetTile"))
        assertTrue(url.contains("layer=${OrtoSource.LAYER}"))
        assertTrue(url.contains("tilematrixset=${OrtoSource.TILE_MATRIX_SET}"))
        assertTrue(url.contains("tilematrix=14&tilerow=6100&tilecol=7975"))
        assertTrue(url.contains("format=image/jpeg"))
    }

    @Test
    fun `la ruta de la peticion lleva el camino entero del WMTS`() {
        // Bug de campo 2026-12-30: con sólo la query, la línea HTTP era inválida y el lienzo
        // quedaba gris; la ruta debe ser `/wmts/pnoa-ma?service=…`.
        val path = OrtoSource.tilePath(14, 7975, 6100)
        assertTrue(path.startsWith("/wmts/pnoa-ma?"))
        assertFalse(path.startsWith("?"))
        // Y la ruta es la query de la URL con el camino delante: las dos puertas no se separan.
        assertEquals("/" + urlAfterHost(OrtoSource.tileUrl(14, 7975, 6100)), path)
    }

    @Test
    fun `la clave de cache es la forma de la cola de prefetch`() {
        assertEquals("14_7975_6100_orto", OrtoSource.tileKey(14, 7975, 6100))
    }

    private fun urlAfterHost(url: String): String = url.substringAfter("://").substringAfter('/')
}