package es.penlopjo.kovenav.mirror

import org.junit.Assert.assertEquals
import org.junit.Test

class TileCachePolicyTest {
    @Test
    fun keepsVisibleTilesDespiteOldAccessOrder() {
        val entries = listOf("visible" to 10, "prefetch-a" to 10, "prefetch-b" to 10)
        assertEquals(listOf("prefetch-a"), tileEvictions(entries, setOf("visible"), 20))
    }

    @Test
    fun honorsLimitEvenWhenVisibleTilesAloneExceedIt() {
        val entries = listOf("visible-a" to 10, "prefetch" to 10, "visible-b" to 10)
        assertEquals(listOf("prefetch", "visible-a"),
            tileEvictions(entries, setOf("visible-a", "visible-b"), 10))
    }

    @Test
    fun noEvictionBelowLimit() {
        assertEquals(emptyList<String>(), tileEvictions(listOf("visible" to 10), setOf("visible"), 10))
    }
}
