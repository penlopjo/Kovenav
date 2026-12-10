package es.penlopjo.kovenav

import es.penlopjo.kovenav.kove.SilentAudioPrefs
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The silent-track switch defaults to ON (`kove/SilentAudioPlayer`). Pure JVM: no device.
 *
 * Field evidence (`tmp/field/2026-12-08-teclas-pantalla-apagada/`): with the screen off, a
 * session that plays a silent `USAGE_MEDIA` track owns the media buttons; without it, the keys
 * go to the last PendingIntent (YouTube). The default must stay ON so the rider gets the keys
 * back out of the box; this test is the guard against flipping it by accident.
 */
class SilentAudioPrefsTest {

    @Test
    fun defaultIsOn() {
        assertTrue("el defecto de la pista silenciosa debe ser ON", SilentAudioPrefs.DEFAULT_ON)
        assertTrue("sin valor guardado, resuelve al defecto ON", SilentAudioPrefs.resolve(null))
    }

    @Test
    fun storedValueWins() {
        assertTrue(SilentAudioPrefs.resolve(true))
        assertFalse(SilentAudioPrefs.resolve(false))
    }
}