package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.TripMeter
import es.penlopjo.kovenav.core.TripSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Todo T2.1: los parciales A/B. La aritmética es pura (sin Android), así que se prueba directamente:
 * acumulación desde `bike.trip`, la base de la primera lectura, los saltos hacia atrás, el respaldo
 * GPS, el cambio de fuente sin mezclar y los reinicios.
 */
class TripMeterTest {

    @Test fun the_first_bike_reading_sets_the_base_and_does_not_add_distance() {
        // La primera lectura de cabecera fija la base; no hay delta que sumar (aún no hay dos
        // valores entre los que restar).
        val m = TripMeter()
        m.update(bikeTripRaw = 1000) // 100,0 km
        assertEquals(0.0, m.kmA, 1e-9)
        assertEquals(0.0, m.kmB, 1e-9)
        assertEquals(TripSource.BIKE, m.source)
    }

    @Test fun bike_deltas_accumulate_into_both_partials() {
        val m = TripMeter()
        m.update(bikeTripRaw = 1000) // base 100,0 km
        m.update(bikeTripRaw = 1050) // +5,0 km
        m.update(bikeTripRaw = 1120) // +7,0 km
        // 5,0 + 7,0 = 12,0 km en cada parcial.
        assertEquals(12.0, m.kmA, 1e-9)
        assertEquals(12.0, m.kmB, 1e-9)
    }

    @Test fun negative_and_zero_readings_are_ignored() {
        val m = TripMeter()
        m.update(bikeTripRaw = -1) // sin dato: no fija base ni acumula
        assertNull(m.source)
        assertEquals(0.0, m.kmA, 1e-9)
        m.update(bikeTripRaw = 0) // sospechoso: se ignora
        assertNull(m.source)
        assertEquals(0.0, m.kmA, 1e-9)
        // Con dato llega, acumula desde cero.
        m.update(bikeTripRaw = 2000) // base 200,0 km
        m.update(bikeTripRaw = 2030) // +3,0 km
        assertEquals(3.0, m.kmA, 1e-9)
    }

    @Test fun a_backward_jump_does_not_lose_kilometres() {
        val m = TripMeter()
        m.update(bikeTripRaw = 1000) // base 100,0 km
        m.update(bikeTripRaw = 1050) // +5,0 km
        m.update(bikeTripRaw = 900) // la cabecera reinició: salto hacia atrás, se ignora
        // El parcial se queda en 5,0 km (no baja), y la base avanza al valor nuevo para el
        // próximo delta desde ahí.
        assertEquals(5.0, m.kmA, 1e-9)
        m.update(bikeTripRaw = 950) // +5,0 km desde la base 90,0 km
        assertEquals(10.0, m.kmA, 1e-9)
    }

    @Test fun gps_is_the_fallback_when_the_head_unit_has_no_trip() {
        val m = TripMeter()
        // Sin cabecera (-1): acumula los pasos GPS precisos.
        m.update(bikeTripRaw = -1, gpsStepKm = 0.25, gpsAccurate = true)
        m.update(bikeTripRaw = -1, gpsStepKm = 0.50, gpsAccurate = true)
        assertEquals(0.75, m.kmA, 1e-9)
        assertEquals(0.75, m.kmB, 1e-9)
        assertEquals(TripSource.GPS, m.source)
        // Un fix impreciso no acumula.
        m.update(bikeTripRaw = -1, gpsStepKm = 1.0, gpsAccurate = false)
        assertEquals(0.75, m.kmA, 1e-9)
    }

    @Test fun changing_source_does_not_mix_the_two() {
        val m = TripMeter()
        m.update(bikeTripRaw = 1000) // fuente BIKE, base 100,0 km
        m.update(bikeTripRaw = 1050) // +5,0 km (BIKE)
        // Cambia a GPS: el tramo es nuevo, la base de cabecera se descarta. Un paso GPS grande no
        // debe sumarse como si fuera un delta de cabecera.
        m.update(bikeTripRaw = -1, gpsStepKm = 0.10, gpsAccurate = true)
        assertEquals(5.10, m.kmA, 1e-9)
        assertEquals(TripSource.GPS, m.source)
        // Vuelve la cabecera: base nueva, sin delta espurio por el cambio.
        m.update(bikeTripRaw = 5000) // fuente BIKE, base 500,0 km (sin delta)
        m.update(bikeTripRaw = 5020) // +2,0 km
        assertEquals(7.10, m.kmA, 1e-9)
    }

    @Test fun reset_a_keeps_b_running_and_reset_b_keeps_a() {
        val m = TripMeter()
        m.update(bikeTripRaw = 1000)
        m.update(bikeTripRaw = 1050) // +5,0 km ambos
        m.resetA()
        assertEquals(0.0, m.kmA, 1e-9)
        assertEquals(5.0, m.kmB, 1e-9)
        m.update(bikeTripRaw = 1100) // +5,0 km: A desde su reinicio, B sigue
        assertEquals(5.0, m.kmA, 1e-9)
        assertEquals(10.0, m.kmB, 1e-9)
    }

    @Test fun restore_sets_the_partials_and_the_next_reading_does_not_add_a_spurious_delta() {
        val m = TripMeter()
        m.restore(kmA = 42.0, kmB = 7.5)
        assertEquals(42.0, m.kmA, 1e-9)
        assertEquals(7.5, m.kmB, 1e-9)
        // La base se descartó: la primera lectura tras restaurar sólo fija base.
        m.update(bikeTripRaw = 3000)
        assertEquals(42.0, m.kmA, 1e-9)
        m.update(bikeTripRaw = 3010) // +1,0 km
        assertEquals(43.0, m.kmA, 1e-9)
        assertEquals(8.5, m.kmB, 1e-9)
    }
}
