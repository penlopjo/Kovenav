package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OrtoSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrtoSourceTest {

    @Test
    fun `la tesela uno cero cero es el cuadrante noroeste`() {
        // z=1, x=0, y=0: oeste del hemisferio norte, recortado al polo Mercator.
        assertEquals("-180.000000,0.000000,0.000000,85.051129", OrtoSource.tileBBox(1, 0, 0))
    }

    @Test
    fun `la tesela uno uno cubre el cuadrante sureste`() {
        assertEquals("0.000000,-85.051129,180.000000,0.000000", OrtoSource.tileBBox(1, 1, 1))
    }

    @Test
    fun `la url lleva endpoint capa y caja de la tesela`() {
        val url = OrtoSource.tileUrl(14, 8200, 6100)
        assertTrue(url.startsWith(OrtoSource.ENDPOINT))
        assertTrue(url.contains("layers=${OrtoSource.LAYER}"))
        assertTrue(url.contains("bbox=${OrtoSource.tileBBox(14, 8200, 6100)}"))
        assertTrue(url.contains("format=image/jpeg"))
    }

    @Test
    fun `la ruta de la peticion lleva el camino entero del WMS`() {
        // Bug de campo 2026-12-30: con sólo la query, la línea HTTP era inválida y el lienzo
        // quedaba gris; la ruta debe ser `/wms/pnoa-ma?service=…`.
        val path = OrtoSource.tilePath(14, 8200, 6100)
        assertTrue(path.startsWith("/wms/pnoa-ma?"))
        assertFalse(path.startsWith("?"))
    }

    @Test
    fun `la clave de cache es la forma de la cola de prefetch`() {
        assertEquals("14_8200_6100_orto", OrtoSource.tileKey(14, 8200, 6100))
    }
}