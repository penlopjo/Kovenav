package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.RouteWeather
import es.penlopjo.kovenav.core.WeatherPlan
import es.penlopjo.kovenav.core.WeatherThreat
import es.penlopjo.kovenav.core.weatherThreatLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Todo T1.4: el plan de tiempo en ruta. La aritmética es pura (sin Android ni red), así que se prueba
 * directa: el muestreo (~30 km, máx. 10, con inicio y final), la hora de paso, la clasificación (con
 * sus umbrales y los «sin dato») y las etiquetas.
 */
class WeatherPlanTest {

    @Test fun sampling_includes_start_and_end_and_spreads_evenly() {
        // 100 km: ceil(100/30)=4 tramos → 5 puntos parejos de 25 km, con inicio y final.
        val pts = WeatherPlan.sampleKms(100.0)
        assertEquals(5, pts.size)
        assertEquals(0.0, pts.first(), 1e-9)
        assertEquals(100.0, pts.last(), 1e-9)
        // Reparto parejo: la separación es constante.
        val step = pts[1] - pts[0]
        for (i in 1 until pts.size) assertEquals(step, pts[i] - pts[i - 1], 1e-9)
    }

    @Test fun sampling_caps_at_ten_points_and_widens_the_step() {
        // 300 km a 30 km serían 11 puntos; el tope es 10, así que el paso se ensancha (~33,3 km).
        val pts = WeatherPlan.sampleKms(300.0)
        assertEquals(10, pts.size)
        assertEquals(0.0, pts.first(), 1e-9)
        assertEquals(300.0, pts.last(), 1e-9)
        // Ningún punto se pasa del máximo.
        assertTrue(pts.all { it in 0.0..300.0 })
    }

    @Test fun short_routes_get_start_and_end_only() {
        // 10 km < 30: sólo inicio y final.
        assertEquals(listOf(0.0, 10.0), WeatherPlan.sampleKms(10.0))
        // 30 km exactos: inicio, 30 y final (que coincide con 30) → [0, 30].
        assertEquals(listOf(0.0, 30.0), WeatherPlan.sampleKms(30.0))
        // Sin ruta: sólo el inicio.
        assertEquals(listOf(0.0), WeatherPlan.sampleKms(0.0))
        assertEquals(listOf(0.0), WeatherPlan.sampleKms(-5.0))
    }

    @Test fun pass_time_advances_with_distance_and_speed() {
        val start = 1_000_000L
        // 60 km a 60 km/h = 1 h = 3 600 000 ms.
        assertEquals(start + 3_600_000L, WeatherPlan.passTimeMs(start, 60.0, 60.0))
        // 30 km a 60 km/h = 0,5 h.
        assertEquals(start + 1_800_000L, WeatherPlan.passTimeMs(start, 60.0, 30.0))
        // A más velocidad, antes: 60 km a 120 km/h = 0,5 h.
        assertEquals(start + 1_800_000L, WeatherPlan.passTimeMs(start, 120.0, 60.0))
    }

    @Test fun without_speed_the_pass_time_is_not_invented() {
        val start = 1_000_000L
        // Sin velocidad (0 o negativa) no se estima: devuelve la hora de salida (la superficie pinta
        // la hora como desconocida, no una hora inventada).
        assertEquals(start, WeatherPlan.passTimeMs(start, 0.0, 60.0))
        assertEquals(start, WeatherPlan.passTimeMs(start, -10.0, 60.0))
    }

    @Test fun classification_uses_the_spec_thresholds() {
        // En los umbrales exactos: lluvia 50 %, racha 50 km/h, 3 °C, código 95 → todos amenazan.
        val at = WeatherPlan.classify(rainProb = 50, gustsKmh = 50.0, tempC = 3.0, weatherCode = 95)
        assertEquals(setOf(WeatherThreat.RAIN, WeatherThreat.WIND, WeatherThreat.COLD, WeatherThreat.STORM), at)
        // Por debajo de cada umbral: none.
        val below = WeatherPlan.classify(rainProb = 49, gustsKmh = 49.9, tempC = 3.1, weatherCode = 94)
        assertTrue(below.isEmpty())
        // Un punto puede traer varias a la vez.
        val mixed = WeatherPlan.classify(rainProb = 80, gustsKmh = 20.0, tempC = 1.0, weatherCode = 0)
        assertEquals(setOf(WeatherThreat.RAIN, WeatherThreat.COLD), mixed)
    }

    @Test fun missing_data_does_not_threaten() {
        // Todo null (sin dato): no amenaza. «No se sabe» no es «no llueve», pero tampoco avisa.
        assertTrue(WeatherPlan.classify(null, null, null, null).isEmpty())
        // Un dato presente amenaza, los null no.
        val only = WeatherPlan.classify(rainProb = 90, gustsKmh = null, tempC = null, weatherCode = null)
        assertEquals(setOf(WeatherThreat.RAIN), only)
    }

    @Test fun route_weather_derives_its_threats_and_labels_are_the_rider_word() {
        val w = RouteWeather(km = 30.0, passTimeMs = 0L, rainProb = 70, gustsKmh = 60.0, tempC = -1.0, weatherCode = 96)
        assertEquals(setOf(WeatherThreat.RAIN, WeatherThreat.WIND, WeatherThreat.COLD, WeatherThreat.STORM), w.threats)
        // La palabra que lee el rider en la línea de aviso.
        assertEquals("lluvia", weatherThreatLabel(WeatherThreat.RAIN))
        assertEquals("viento", weatherThreatLabel(WeatherThreat.WIND))
        assertEquals("frío", weatherThreatLabel(WeatherThreat.COLD))
        assertEquals("tormenta", weatherThreatLabel(WeatherThreat.STORM))
        // Sin amenaza, conjunto vacío (la carta no avisa en ese punto).
        val calm = RouteWeather(km = 0.0, passTimeMs = 0L, rainProb = 10, gustsKmh = 5.0, tempC = 20.0, weatherCode = 1)
        assertTrue(calm.threats.isEmpty())
        assertFalse(calm.threats.contains(WeatherThreat.RAIN))
    }
}
