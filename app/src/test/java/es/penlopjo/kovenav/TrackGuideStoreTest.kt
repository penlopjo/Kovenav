package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.TrackGuideStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Lote G2 de §3.2: la mesa de «Seguir track» arranca, alimenta y se para. */
class TrackGuideStoreTest {

    private val lShape = listOf(
        41.0 to 0.0,
        41.0090 to 0.0,
        41.0090 to 0.0090,
    )

    @Test
    fun `sin track activa no hay paso aunque lleguen posiciones`() {
        TrackGuideStore.stop()
        TrackGuideStore.feedPosition(41.002, 0.0)
        assertNull(TrackGuideStore.step.value)
        assertNull(TrackGuideStore.activeId.value)
    }

    @Test
    fun `una track activa publica el giro que viene y pararla borra la mesa`() {
        TrackGuideStore.start("la-l", lShape)
        assertEquals("la-l", TrackGuideStore.activeId.value)
        TrackGuideStore.feedPosition(41.002, 0.0)
        assertEquals(1, TrackGuideStore.step.value?.turnIndex)
        TrackGuideStore.stop()
        assertNull(TrackGuideStore.step.value)
        assertNull(TrackGuideStore.activeId.value)
        TrackGuideStore.feedPosition(41.002, 0.0)
        assertNull(TrackGuideStore.step.value)
    }

    @Test
    fun `un track de menos de tres puntos no arranca`() {
        TrackGuideStore.stop()
        TrackGuideStore.start("corta", listOf(41.0 to 0.0, 41.0090 to 0.0))
        assertNull(TrackGuideStore.activeId.value)
    }
}