package es.penlopjo.kovenav

import es.penlopjo.kovenav.mirror.cappedQueue
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The queue budget, pinned in the JVM. The bank (`tmp/bench/2026-11-26-bank4c`) measured
 * `cola max: 50` against the promise `cola < 40`: a whole screen at high zoom asks for 50
 * tiles, and the dispatcher queued them all. The cap is center-first, so the tiles that fall
 * are the far edges — the next pan asks for them again.
 */
class QueueCapTest {
    @Test
    fun `the cap takes the first 40 of the center-first screen`() {
        val need = (0 until 50).map { "12_${20 + it}_30" }
        val add = cappedQueue(need, emptySet(), 0, 40)
        assertEquals(40, add.size)
        assertEquals(need.take(40), add)
    }

    @Test
    fun `cached tiles do not consume the budget`() {
        val need = (0 until 50).map { "12_${20 + it}_30" }
        val cached = need.take(15).toSet()
        val add = cappedQueue(need, cached, 0, 40)
        assertEquals(35, add.size)
        assertEquals(need.drop(15).take(35), add)
    }

    @Test
    fun `a queue already full takes nothing`() {
        val need = (0 until 10).map { "12_${20 + it}_30" }
        val add = cappedQueue(need, emptySet(), 40, 40)
        assertEquals(0, add.size)
    }

    @Test
    fun `room left in the queue is the budget minus what is queued`() {
        val need = (0 until 30).map { "12_${20 + it}_30" }
        val add = cappedQueue(need, emptySet(), 12, 40)
        assertEquals(28, add.size)
        assertEquals(need.take(28), add)
    }

    /** **La cola de prefetcho entra por el mismo tope que la pantalla.** El banco midió `cola max 51` con
     *  la meta `<= 40` (`tmp/bench/2026-11-27-bank7/`): el dispatcher encapaba la pantalla y después
     *  encolaba **el plan entero** de `MapPrefetch` (`budget = 40`), así que 9 + 40 = 49. El presupuesto
     *  de `MapPrefetch.plan` es el plan, no el permiso: una cola, un tope.
     */
    @Test
    fun `the prefetch plan is capped by the same budget as the screen`() {
        val plan = (0 until 40).map { "13_${300 + it}_200" }
        val add = cappedQueue(plan, emptySet(), 9, 40)
        assertEquals(31, add.size)
        assertEquals(plan.take(31), add)
        // La línea del prefetcho topado nombra lo que cae, y el field la lee.
        assertEquals(40 - 31, plan.size - add.size)
    }
}
