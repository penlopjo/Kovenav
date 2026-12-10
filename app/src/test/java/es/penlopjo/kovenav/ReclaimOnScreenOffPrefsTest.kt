package es.penlopjo.kovenav

import es.penlopjo.kovenav.kove.ReclaimOnScreenOffPrefs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The screen-off re-claim switch defaults to ON (`kove/ReclaimOnScreenOffPrefs`). Pure JVM: no
 * device, no clock.
 *
 * MIUI can drop a media session's key ownership while the screen sleeps (field evidence
 * `tmp/field/2026-12-08-teclas-pantalla-apagada/`), so re-claiming on sleep is what gives the
 * rider the QXS-001 keys back. The default must stay ON; this test is the guard against flipping
 * it by accident.
 */
class ReclaimOnScreenOffPrefsTest {

    @Test
    fun defaultIsOn() {
        assertTrue("el defecto del re-claim al apagar debe ser ON", ReclaimOnScreenOffPrefs.DEFAULT_ON)
        assertTrue("sin valor guardado, resuelve al defecto ON", ReclaimOnScreenOffPrefs.resolve(null))
    }

    @Test
    fun storedValueWins() {
        assertTrue(ReclaimOnScreenOffPrefs.resolve(true))
        assertFalse(ReclaimOnScreenOffPrefs.resolve(false))
    }
}