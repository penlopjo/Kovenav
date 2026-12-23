package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.NightPreference
import es.penlopjo.kovenav.core.SunTimes
import es.penlopjo.kovenav.core.effectiveNight
import es.penlopjo.kovenav.core.nextNightPreference
import es.penlopjo.kovenav.core.nightPreferenceLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.GregorianCalendar
import java.util.TimeZone

/**
 * Todo T1.5: el cálculo solar puro con fechas y coordenadas conocidas — día y noche en el ecuador,
 * los **casos polares** (sol de medianoche y noche polar) sin error, y la regla del modo efectivo
 * (`DÍA`/`NOCHE`/`AUTO`). El modo automático (el bucle de 60 s y la posición) necesita Android y se
 * ve en campo.
 */
class SunTimesTest {

    /** Epoch millis de una fecha/hora **UTC** (el cálculo solar es absoluto; la zona no manda). */
    private fun utc(year: Int, month: Int, day: Int, hour: Int): Long {
        val cal = GregorianCalendar(TimeZone.getTimeZone("UTC"))
        cal.clear()
        cal.set(year, month - 1, day, hour, 0, 0)
        return cal.timeInMillis
    }

    @Test fun at_the_equator_noon_is_day_and_midnight_is_night() {
        // Ecuinoccio de marzo (declinación ~0): al mediodía el sol cae casi a cenit, a medianoche
        // está en el antípoda. Latitud 0, longitud 0 (mediodía UTC = mediodía solar local).
        assertTrue(SunTimes.isDay(0.0, 0.0, utc(2026, 3, 20, 12)))
        assertFalse(SunTimes.isDay(0.0, 0.0, utc(2026, 3, 20, 0)))
    }

    @Test fun the_midnight_sun_is_day_even_at_midnight() {
        // Solsticio de junio en el círculo polar ártico (78° N): el sol no se pone. La elevación
        // mínima (culminación inferior) es lat + decl − 90 = 78 + 23.4 − 90 ≈ 11.4° > 0: de día.
        assertTrue(SunTimes.isDay(78.0, 0.0, utc(2026, 6, 21, 0)))
        // Y al mediodía también (claro que sí).
        assertTrue(SunTimes.isDay(78.0, 0.0, utc(2026, 6, 21, 12)))
    }

    @Test fun the_polar_night_is_night_even_at_noon() {
        // Solsticio de diciembre en 78° N: el sol no sale. La elevación máxima (mediodía) es
        // 90 − |lat − decl| = 90 − |78 + 23.4| ≈ −11.4° < 0: de noche.
        assertFalse(SunTimes.isDay(78.0, 0.0, utc(2026, 12, 21, 12)))
    }

    @Test fun the_south_polar_summer_is_day_at_the_south_midnight() {
        // Solsticio de diciembre (verano austral) en 78° S: sol de medianoche austral. A medianoche
        // (H = 180°) la culminación inferior queda en |lat| + |decl| − 90 = 78 + 23.4 − 90 ≈ 11.4°
        // > 0: de día aun a medianoche (el sol rodea el horizonte sin ponerse).
        assertTrue(SunTimes.isDay(-78.0, 0.0, utc(2026, 12, 21, 0)))
    }

    @Test fun no_latitude_or_hour_ever_throws_and_the_elevation_stays_in_range() {
        // Casos polares y extremos: ningún (latitud, hora) lanza error, y la elevación se queda en
        // [-90, 90] (la fórmula la acota; los polos y los círculos polares no fallan).
        var lat = -90.0
        while (lat <= 90.0) {
            var hour = 0
            while (hour <= 23) {
                val t = utc(2026, 6, 21, hour)
                // No lanza: si llegamos aquí, bien.
                SunTimes.isDay(lat, 0.0, t)
                val elev = SunTimes.solarElevationDeg(lat, 0.0, t)
                assertTrue("elevación $elev fuera de rango en lat $lat hora $hour", elev in -90.0..90.0)
                hour += 3
            }
            lat += 15.0
        }
    }

    @Test fun the_mode_rule_fixes_the_palette_and_auto_follows_the_sun() {
        // DÍA nunca de noche; NOCHE siempre de noche; AUTO sigue al sol.
        assertFalse(effectiveNight(NightPreference.DIA, isDay = true))
        assertFalse(effectiveNight(NightPreference.DIA, isDay = false))
        assertTrue(effectiveNight(NightPreference.NOCHE, isDay = true))
        assertTrue(effectiveNight(NightPreference.NOCHE, isDay = false))
        assertFalse(effectiveNight(NightPreference.AUTO, isDay = true))
        assertTrue(effectiveNight(NightPreference.AUTO, isDay = false))
    }

    @Test fun the_control_cycles_dia_noche_auto_and_comes_back_to_dia() {
        // El `🌙` cicla Día → Noche → Auto → Día (misma clave, tres estados; Todo T1.5).
        assertEquals(NightPreference.NOCHE, nextNightPreference(NightPreference.DIA))
        assertEquals(NightPreference.AUTO, nextNightPreference(NightPreference.NOCHE))
        assertEquals(NightPreference.DIA, nextNightPreference(NightPreference.AUTO))
        // Tres pulsaciones dan la vuelta completa.
        var m = NightPreference.DIA
        repeat(3) { m = nextNightPreference(m) }
        assertEquals(NightPreference.DIA, m)
    }

    @Test fun the_mode_label_is_the_rider_word_on_both_surfaces() {
        // La etiqueta que pintan el `🌙` de móvil y el chip de la TFT (una mesa, dos superficies).
        assertEquals("Día", nightPreferenceLabel(NightPreference.DIA))
        assertEquals("Noche", nightPreferenceLabel(NightPreference.NOCHE))
        assertEquals("Auto", nightPreferenceLabel(NightPreference.AUTO))
    }
}
