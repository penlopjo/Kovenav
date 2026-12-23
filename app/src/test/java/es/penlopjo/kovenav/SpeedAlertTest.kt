package es.penlopjo.kovenav

import com.google.android.libraries.navigation.SpeedAlertSeverity
import es.penlopjo.kovenav.core.SpeedAlert
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Todo T2.6: la regla pura del aviso de velocidad. El SDK llama continuamente (porcentaje por
 *  encima del límite + severidad); la regla sólo avisa en escalada y `NONE` reinicia. Los
 *  umbrales (15 % / 30 % / 20 s) se ajustan en campo ([campo]). */
class SpeedAlertTest {

    @Test
    fun `none never warns`() {
        assertFalse(SpeedAlert.shouldWarn(SpeedAlertSeverity.NONE, SpeedAlertSeverity.NONE))
        assertFalse(SpeedAlert.shouldWarn(SpeedAlertSeverity.NONE, SpeedAlertSeverity.MINOR))
    }

    @Test
    fun `warns once per escalation`() {
        assertTrue(SpeedAlert.shouldWarn(SpeedAlertSeverity.MINOR, SpeedAlertSeverity.NONE))
        assertFalse(SpeedAlert.shouldWarn(SpeedAlertSeverity.MINOR, SpeedAlertSeverity.MINOR))
        assertTrue(SpeedAlert.shouldWarn(SpeedAlertSeverity.MAJOR, SpeedAlertSeverity.MINOR))
        assertTrue(SpeedAlert.shouldWarn(SpeedAlertSeverity.MAJOR, SpeedAlertSeverity.NONE))
        assertFalse(SpeedAlert.shouldWarn(SpeedAlertSeverity.MAJOR, SpeedAlertSeverity.MAJOR))
        // Sin vuelta atrás: un `MINOR` después de un `MAJOR` no vuelve a avisar.
        assertFalse(SpeedAlert.shouldWarn(SpeedAlertSeverity.MINOR, SpeedAlertSeverity.MAJOR))
    }

    @Test
    fun `words in the rider's words`() {
        assertEquals("leve", SpeedAlert.word(SpeedAlertSeverity.MINOR))
        assertEquals("grave", SpeedAlert.word(SpeedAlertSeverity.MAJOR))
        assertEquals("Límite de velocidad superado", SpeedAlert.voice(SpeedAlertSeverity.MINOR))
        assertEquals("Exceso de velocidad grave", SpeedAlert.voice(SpeedAlertSeverity.MAJOR))
    }
}