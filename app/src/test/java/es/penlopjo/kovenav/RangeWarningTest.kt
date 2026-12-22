package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RangeWarning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Todo T1.3: la regla del aviso de autonomía en código puro: con ruta y sin ruta, la histéresis
 * que evita el parpadeo en el borde y el descarte de las lecturas viejas (la moto apagada no
 * predice el repostaje). El muestreo (posición, ruta, voz) necesita Android y se ve en campo por
 * su línea de log (`autonomía:`).
 */
class RangeWarningTest {

    private fun state(
        range: Double?,
        age: Long = 0L,
        remaining: Double? = null,
        reserve: Double = RangeWarning.DEFAULT_RESERVE_KM,
        was: Boolean = false,
    ) = RangeWarning.evaluate(range, age, remaining, reserve, was)

    @Test fun without_a_route_the_warning_is_the_tank_at_the_reserve() {
        // Autonomía 200 km, reserva 30: tranquilo.
        assertEquals(RangeWarning.State.OK, state(range = 200.0))
        // En la reserva exacta: ya avisa (la regla es `<=`).
        assertEquals(RangeWarning.State.WARN, state(range = 30.0))
        // Bajo la reserva: avisa.
        assertEquals(RangeWarning.State.WARN, state(range = 10.0))
        // Un kilómetro por encima de la reserva: tranquilo (sin histéresis todavía).
        assertEquals(RangeWarning.State.OK, state(range = 31.0))
    }

    @Test fun with_a_route_the_warning_is_route_minus_range_minus_reserve() {
        // Autonomía 200, reserva 30 → el margen es 170 km de ruta.
        // Faltan 171: ya no llega con la reserva → avisa.
        assertEquals(RangeWarning.State.WARN, state(range = 200.0, remaining = 171.0))
        // Faltan 170: llega justo → tranquilo.
        assertEquals(RangeWarning.State.OK, state(range = 200.0, remaining = 170.0))
        // Faltan 50: sobra → tranquilo.
        assertEquals(RangeWarning.State.OK, state(range = 200.0, remaining = 50.0))
        // Autonomía baja con ruta: 40 de autonomía y 20 de ruta → 40-30 = 10 < 20 → avisa.
        assertEquals(RangeWarning.State.WARN, state(range = 40.0, remaining = 20.0))
    }

    @Test fun hysteresis_keeps_the_warning_on_until_the_margin_recovers() {
        // Encendido el aviso (faltan 180 con autonomía 200 y reserva 30), volver justo al borde
        // (faltan 170) NO lo apaga: la histéresis exige recuperar 5 km de margen.
        assertEquals(
            RangeWarning.State.WARN,
            state(range = 200.0, remaining = 170.0, was = true),
        )
        // Faltan 166 (margen recuperado de 4 km): sigue encendido (faltan 1 km para la hysteresis).
        assertEquals(
            RangeWarning.State.WARN,
            state(range = 200.0, remaining = 166.0, was = true),
        )
        // Faltan 164 (margen recuperado de 6 km > 5): se apaga.
        assertEquals(
            RangeWarning.State.OK,
            state(range = 200.0, remaining = 164.0, was = true),
        )
        // Sin ruta, encendido: la autonomía 34 (reserva 30, +4) sigue encendida; la 36 (+6) se apaga.
        assertEquals(RangeWarning.State.WARN, state(range = 34.0, was = true))
        assertEquals(RangeWarning.State.OK, state(range = 36.0, was = true))
    }

    @Test fun stale_or_missing_readings_are_no_data_and_drop_the_warning() {
        // Sin lectura (la cabecera nunca llegó): no hay nada que predecir.
        assertEquals(RangeWarning.State.NO_DATA, state(range = null))
        // Lectura vigente pero vieja (la moto apagada hace horas): se descarta.
        val stale = RangeWarning.MAX_READING_AGE_MS + 1
        assertEquals(RangeWarning.State.NO_DATA, state(range = 200.0, age = stale))
        // ...aunque el aviso estuviera encendido: la moto apagada cae el aviso.
        assertEquals(RangeWarning.State.NO_DATA, state(range = 10.0, age = stale, was = true))
        // En el borde exacto (10 minutos) la lectura sigue vigente.
        assertEquals(
            RangeWarning.State.OK,
            state(range = 200.0, age = RangeWarning.MAX_READING_AGE_MS),
        )
    }

    @Test fun the_reserve_is_adjustable_and_changes_the_answer() {
        // Con reserva 50 en vez de 30, la misma ruta de 160 km ya no llega.
        assertEquals(RangeWarning.State.OK, state(range = 200.0, remaining = 160.0, reserve = 30.0))
        assertEquals(RangeWarning.State.WARN, state(range = 200.0, remaining = 160.0, reserve = 50.0))
    }

    @Test fun the_banner_and_the_voice_say_only_when_there_is_a_warning() {
        val ok = RangeWarning.Status(RangeWarning.State.OK, 200.0, 50.0)
        val noData = RangeWarning.Status(RangeWarning.State.NO_DATA, null, null)
        assertNull(RangeWarning.bannerText(ok))
        assertNull(RangeWarning.bannerText(noData))
        assertNull(RangeWarning.voiceText(ok))
        assertNull(RangeWarning.voiceText(noData))

        val warnRoute = RangeWarning.Status(RangeWarning.State.WARN, 200.0, 180.0)
        val banner = RangeWarning.bannerText(warnRoute)
        assertEquals(true, banner != null && banner.startsWith("Repostaje:"))
        val voice = RangeWarning.voiceText(warnRoute)
        assertEquals(true, voice != null && voice.startsWith("Aviso de repostaje"))

        val warnTank = RangeWarning.Status(RangeWarning.State.WARN, 20.0, null)
        val tankBanner = RangeWarning.bannerText(warnTank)
        assertEquals(true, tankBanner != null && tankBanner.contains("reserva"))
        // Sin autonomía no hay texto que pintar, ni con el estado encendido.
        assertNull(RangeWarning.bannerText(RangeWarning.Status(RangeWarning.State.WARN, null, 10.0)))
    }
}