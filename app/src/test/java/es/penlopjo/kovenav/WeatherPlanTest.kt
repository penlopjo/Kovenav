package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.HourlyForecast
import es.penlopjo.kovenav.core.HourlySlice
import es.penlopjo.kovenav.core.RouteWeather
import es.penlopjo.kovenav.core.WeatherPlan
import es.penlopjo.kovenav.core.WeatherThreat
import es.penlopjo.kovenav.core.weatherThreatLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test fun sampling_ahead_starts_at_the_rider_and_ends_at_the_destination() {
        // El rider va en el km 10 de una ruta de 100: se muestrea 10..100 (lo pasado no).
        val ahead = WeatherPlan.sampleRangeKms(10.0, 100.0)
        assertEquals(10.0, ahead.first(), 1e-9)
        assertEquals(100.0, ahead.last(), 1e-9)
        assertTrue(ahead.none { it < 10.0 })
        // Desde el km 0 coincide con el muestreo de la ruta entera.
        assertEquals(WeatherPlan.sampleKms(100.0), WeatherPlan.sampleRangeKms(0.0, 100.0))
        // Destino al alcance (no queda ruta): nada por delante.
        assertTrue(WeatherPlan.sampleRangeKms(50.0, 50.0).isEmpty())
        assertTrue(WeatherPlan.sampleRangeKms(60.0, 50.0).isEmpty())
        // Máximo 10 puntos también por delante.
        assertEquals(10, WeatherPlan.sampleRangeKms(0.0, 400.0).size)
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

    @Test fun avg_speed_comes_from_what_the_sdk_says_remains() {
        // 90 km en 3600 s (1 h) = 90 km/h; 45 km en 1800 s (0,5 h) = 90 km/h.
        assertEquals(90.0, WeatherPlan.avgSpeedKmh(90_000, 3600)!!, 1e-9)
        assertEquals(90.0, WeatherPlan.avgSpeedKmh(45_000, 1800)!!, 1e-9)
        // Sin dato o valores no positivos: no se estima (la hora de paso queda desconocida).
        assertNull(WeatherPlan.avgSpeedKmh(null, 3600))
        assertNull(WeatherPlan.avgSpeedKmh(90_000, null))
        assertNull(WeatherPlan.avgSpeedKmh(0, 3600))
        assertNull(WeatherPlan.avgSpeedKmh(90_000, 0))
        assertNull(WeatherPlan.avgSpeedKmh(-1, -1))
    }

    @Test fun hourly_epoch_uses_the_point_offset() {
        // La misma hora local en dos husos: 01:00 en UTC+1 es una hora antes (en UTC) que 01:00 en UTC+0.
        val utc0 = WeatherPlan.hourlyEpochMs("2026-12-23T01:00", 0)!!
        val utc1 = WeatherPlan.hourlyEpochMs("2026-12-23T01:00", 3600)!!
        assertEquals(utc0 - 3_600_000L, utc1)
        // Una hora ilegible no se inventa.
        assertNull(WeatherPlan.hourlyEpochMs("no-es-una-hora", 0))
    }

    @Test fun nearest_hour_picks_the_closest_pass_time() {
        val fc = HourlyForecast(
            hours = listOf(
                HourlySlice("2026-12-23T00:00", 10, 5.0, 8.0, 1),
                HourlySlice("2026-12-23T01:00", 60, 55.0, 2.0, 95),
                HourlySlice("2026-12-23T02:00", 20, 10.0, 5.0, 2),
            ),
            utcOffsetSeconds = 0,
        )
        // 01:10 → la más cercana es 01:00 (índice 1); 02:50 → 02:00 (índice 2).
        val pass = WeatherPlan.hourlyEpochMs("2026-12-23T01:10", 0)!!
        assertEquals(1, WeatherPlan.nearestHourIndex(fc, pass))
        val pass2 = WeatherPlan.hourlyEpochMs("2026-12-23T02:50", 0)!!
        assertEquals(2, WeatherPlan.nearestHourIndex(fc, pass2))
        // Sin horas legibles: null.
        assertNull(WeatherPlan.nearestHourIndex(HourlyForecast(emptyList(), 0), pass))
    }

    @Test fun route_weather_takes_the_values_of_its_hour() {
        val fc = HourlyForecast(
            hours = listOf(HourlySlice("2026-12-23T01:00", 60, 55.0, 2.0, 95)),
            utcOffsetSeconds = 0,
        )
        val pass = WeatherPlan.hourlyEpochMs("2026-12-23T01:05", 0)!!
        val w = WeatherPlan.routeWeatherAt(km = 30.0, passMs = pass, fc = fc)
        assertEquals(30.0, w.km, 1e-9)
        assertEquals(60, w.rainProb)
        assertEquals(55.0, w.gustsKmh!!, 1e-9)
        assertEquals(2.0, w.tempC!!, 1e-9)
        assertEquals(95, w.weatherCode)
        // Trae las cuatro amenazas (lluvia, viento, frío y tormenta).
        assertEquals(4, w.threats.size)
        // Sin previsión: sin dato (null), no amenaza.
        val noData = WeatherPlan.routeWeatherAt(km = 0.0, passMs = pass, fc = null)
        assertNull(noData.rainProb)
        assertTrue(noData.threats.isEmpty())
    }

    @Test fun threat_line_is_the_nearest_threat_or_null() {
        // Sin puntos, o sin amenaza: no hay línea que avisar (la carta y la TFT no la pintan).
        assertNull(WeatherPlan.threatLine(emptyList()))
        val calm = RouteWeather(km = 0.0, passTimeMs = 0L, rainProb = 10, gustsKmh = 5.0, tempC = 20.0, weatherCode = 1)
        assertNull(WeatherPlan.threatLine(listOf(calm)))
        // El primer punto con amenaza es el más próximo (la lista viene en km creciente): lluvia en
        // el km 30, no la tormenta del km 60. La hora va después de la medio (el huso no se asserta).
        val rain = RouteWeather(km = 30.0, passTimeMs = 0L, rainProb = 70, gustsKmh = 5.0, tempC = 20.0, weatherCode = 1)
        val storm = RouteWeather(km = 60.0, passTimeMs = 0L, rainProb = 10, gustsKmh = 5.0, tempC = 20.0, weatherCode = 96)
        val line = WeatherPlan.threatLine(listOf(calm, rain, storm))
        assertTrue(line!!.startsWith("lluvia en km 30"))
        assertTrue(line.contains("·"))
        // Varias amenazas en el mismo punto, en el orden determinista de la mesa.
        val multi = RouteWeather(km = 10.0, passTimeMs = 0L, rainProb = 70, gustsKmh = 60.0, tempC = -1.0, weatherCode = 1)
        assertTrue(WeatherPlan.threatLine(listOf(multi))!!.startsWith("lluvia, viento, frío en km 10"))
    }

    @Test fun condition_words_say_fog_rain_or_storm() {
        // Pedida del rider 2026-12-26: la línea del tiempo tiene que decir la condición (niebla,
        // lluvia…), no sólo la amenaza.
        assertEquals("despejado", WeatherPlan.conditionWord(0))
        assertEquals("nubes", WeatherPlan.conditionWord(2))
        assertEquals("niebla", WeatherPlan.conditionWord(45))
        assertEquals("niebla", WeatherPlan.conditionWord(48))
        assertEquals("lluvia", WeatherPlan.conditionWord(61))
        assertEquals("nieve", WeatherPlan.conditionWord(71))
        assertEquals("tormenta", WeatherPlan.conditionWord(96))
        assertEquals("sin dato", WeatherPlan.conditionWord(null))
    }

    @Test fun route_line_says_temperature_and_condition_not_only_the_threat() {
        val rain = RouteWeather(km = 17.4, passTimeMs = 0L, rainProb = 60, gustsKmh = 10.0, tempC = 6.2, weatherCode = 61)
        val line = WeatherPlan.routeLine(rain)
        assertTrue(line, line.contains("km 17"))
        assertTrue(line, line.contains("6° · lluvia"))
        // La amenaza que la condición ya dice no se repite; la que no dice, sí.
        assertFalse(line, line.contains("lluvia, "))
        val cold = RouteWeather(km = 30.0, passTimeMs = 0L, rainProb = 5, gustsKmh = 5.0, tempC = 1.0, weatherCode = 0)
        // «frío» no se pinta (subjetivo, pedida del rider 2026-12-26): la temperatura ya lo dice.
        assertTrue(WeatherPlan.routeLine(cold).contains("1° · despejado"))
        assertFalse(WeatherPlan.routeLine(cold).contains("frío"))
        val noTemp = RouteWeather(km = 0.0, passTimeMs = 0L, rainProb = null, gustsKmh = null, tempC = null, weatherCode = null)
        assertTrue(WeatherPlan.routeLine(noTemp).contains("sin temperatura · sin dato"))
    }
}
