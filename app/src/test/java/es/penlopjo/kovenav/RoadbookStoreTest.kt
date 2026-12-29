package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.OpenRally
import es.penlopjo.kovenav.core.RoadbookStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Lote 2c de T4.2: la mesa compartida del avance (GPS + corrección manual). */
class RoadbookStoreTest {
    private fun book() = OpenRally.Book(
        units = "metric",
        total = 2.0,
        rows = listOf(
            OpenRally.Row(0.0, 40.0, -3.0),
            OpenRally.Row(1.0, 40.009, -3.0),
            OpenRally.Row(2.0, 40.018, -3.0),
        ),
    )

    @Test
    fun `el GPS avanza fila a fila sólo al llegar a la siguiente`() {
        RoadbookStore.publish(book())
        RoadbookStore.feedPosition(40.0, -3.0)
        assertEquals(0, RoadbookStore.gpsIndex.value)
        RoadbookStore.feedPosition(40.009, -3.0)
        assertEquals(1, RoadbookStore.gpsIndex.value)
        RoadbookStore.feedPosition(40.5, -3.0)
        assertEquals(1, RoadbookStore.gpsIndex.value)
    }

    @Test
    fun `la corrección manual se borra cuando el GPS alcanza la fila elegida`() {
        RoadbookStore.publish(book())
        RoadbookStore.shiftManual(1)
        assertEquals(1, RoadbookStore.manualOffset.value)
        RoadbookStore.feedPosition(40.009, -3.0)
        assertEquals(1, RoadbookStore.gpsIndex.value)
        assertEquals(0, RoadbookStore.manualOffset.value)
    }

    @Test
    fun `publish reinicia la tira y la deja vacía o cargada`() {
        RoadbookStore.publish(book())
        RoadbookStore.feedPosition(40.009, -3.0)
        RoadbookStore.shiftManual(1)
        RoadbookStore.publish(null)
        assertEquals(0, RoadbookStore.gpsIndex.value)
        assertEquals(0, RoadbookStore.manualOffset.value)
        assertNull(RoadbookStore.book.value)
    }
}