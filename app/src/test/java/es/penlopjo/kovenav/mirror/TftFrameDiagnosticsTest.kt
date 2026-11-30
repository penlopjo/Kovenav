package es.penlopjo.kovenav.mirror

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TftFrameDiagnosticsTest {
    @Test
    fun reportsRealPaintedFramesSeparatelyFromEncoderOutput() {
        val diag = TftFrameDiagnostics()
        val producer = Any()
        assertNull(diag.sample(TftFrameSample(1000, "pintado", 100, 1000, 10, producer)))
        assertEquals(TftFrameInterval(5000, 150, 4000, 12),
            diag.sample(TftFrameSample(6000, "pintado", 250, 5000, 22, producer)))
    }

    @Test
    fun doesNotComparePaintAcrossTransitionsOrCounterResets() {
        val diag = TftFrameDiagnostics()
        val producer = Any()
        diag.sample(TftFrameSample(1000, "ventana", 100, 1000, null))
        assertEquals(TftFrameInterval(5000, 50, 0, null),
            diag.sample(TftFrameSample(6000, "pintado", 150, 1000, 5, producer)))
        assertEquals(TftFrameInterval(5000, 50, 0, null),
            diag.sample(TftFrameSample(11000, "pintado", 200, 1000, 8, Any())))
        assertNull(diag.sample(TftFrameSample(16000, "ventana", 1, 0, null)))
    }

    @Test
    fun resetStartsANewSession() {
        val diag = TftFrameDiagnostics()
        diag.sample(TftFrameSample(1, "pintado", 10, 10, 1))
        diag.reset()
        assertNull(diag.sample(TftFrameSample(2, "pintado", 20, 20, 2)))
    }

    @Test
    fun doesNotCompareResetPaintCounterOrInvalidTime() {
        val diag = TftFrameDiagnostics()
        val producer = Any()
        diag.sample(TftFrameSample(1000, "pintado", 10, 10, 20, producer))
        assertEquals(TftFrameInterval(1000, 10, 10, null),
            diag.sample(TftFrameSample(2000, "pintado", 20, 20, 1, producer)))
        assertNull(diag.sample(TftFrameSample(2000, "pintado", 30, 30, 2, producer)))
        assertEquals(TftFrameInterval(1000, 10, 10, 1),
            diag.sample(TftFrameSample(3000, "pintado", 40, 40, 3, producer)))
    }
}
