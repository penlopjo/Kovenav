package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.shouldAlert
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Todo T0.5: las reglas puras del avisador común de voz y vibración ([RideAlerter],
 * extraído de `RadarWatch` sin cambiar el comportamiento del radar).
 *
 * - **El interruptor de voz manda**: con [es.penlopjo.kovenav.core.KoveState.voiceGuidance]
 *   apagado no se habla (el buecer no mira el interruptor, eso lo fija el radar).
 * - **Cada aviso nuevo se dice una vez por episodio**: el key de episodio ya dicho no se
 *   repite; un episodio nuevo sí se dice.
 *
 * El TTS y el vibrador necesitan Android; la decisión de hablar es la que se camina aquí.
 */
class RideAlerterTest {

    @Test fun with_the_voice_switch_off_nothing_is_spoken() {
        assertFalse(shouldAlert(false, emptySet(), "radar:7:500"))
    }

    @Test fun a_new_episode_is_spoken_with_the_voice_on() {
        assertTrue(shouldAlert(true, emptySet(), "radar:7:500"))
        // El key de un aviso nuevo (otra banda, otro radar, otra curva) se dice.
        assertTrue(shouldAlert(true, setOf("radar:7:500"), "radar:7:200"))
        assertTrue(shouldAlert(true, setOf("radar:7:500"), "curva:12"))
    }

    @Test fun an_episode_is_spoken_only_once() {
        val said = mutableSetOf("radar:7:500")
        // La misma vez que el episodio se dijo: no se repite (el radar avisa una vez por
        // banda por viaje; repetir es ruido en una moto).
        assertFalse(shouldAlert(true, said, "radar:7:500"))
        // Y el episodio que no está, sí.
        assertTrue(shouldAlert(true, said, "radar:7:200"))
    }

    @Test fun the_episode_memory_goes_when_the_route_changes() {
        // El mismo radar en otra ruta es un episodio nuevo: `resetEpisodes` cae la memoria
        // y el aviso vuelve a decirse (comportamiento que ya tenía el radar con `announced`).
        val said = mutableSetOf("radar:7:500", "radar:7:200")
        assertFalse(shouldAlert(true, said, "radar:7:500"))
        said.clear()
        assertTrue(shouldAlert(true, said, "radar:7:500"))
    }
}