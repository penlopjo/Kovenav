package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.WeatherClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Todo T1.4 (receta D): las puertas **puras** del cliente del tiempo. La red ([WeatherClient.fetch])
 * no se prueba en JVM (no hay servidor), así que se prueban la construcción de la URL (coordenadas a
 * 2 decimales, varios puntos en una petición) y el parseo de la respuesta (un punto, varios, datos
 * que faltan y respuesta rota).
 */
class WeatherClientTest {

    @Test fun url_rounds_coordinates_to_two_decimals() {
        val url = WeatherClient.urlFor(listOf(40.12345 to -4.98765))
        // 40.12345 → 40.12 y -4.98765 → -4.99 (redondeo a 2 decimales, sin coma de locale).
        assertTrue(url.contains("latitude=40.12"))
        assertTrue(url.contains("longitude=-4.99"))
        // Sin trampa de locale: el separador decimal es punto, nunca coma.
        assertTrue(!url.contains("latitude=40,12"))
    }

    @Test fun url_carries_the_route_in_a_single_request() {
        val pts = listOf(40.0 to -4.0, 41.5 to -3.25, 42.0 to -2.75)
        val url = WeatherClient.urlFor(pts)
        // Varios puntos en una sola petición: coordenadas separadas por comas, en orden.
        assertTrue(url.contains("latitude=40.0,41.5,42.0"))
        assertTrue(url.contains("longitude=-4.0,-3.25,-2.75"))
        // Las variables y la ventana horaria de la receta D.
        assertTrue(url.contains("hourly=precipitation_probability,wind_gusts_10m,temperature_2m,weather_code"))
        assertTrue(url.contains("forecast_days=2"))
        assertTrue(url.contains("timezone=auto"))
    }

    @Test fun parse_reads_a_single_point_reply() {
        val json = """
            {"latitude":40.0,"longitude":-4.0,"timezone":"Europe/Madrid",
             "hourly":{"time":["2026-12-23T01:00","2026-12-23T02:00"],
             "precipitation_probability":[10,60],
             "wind_gusts_10m":[12.5,55.0],
             "temperature_2m":[7.2,2.5],
             "weather_code":[1,95]}}
        """.trimIndent()
        val fc = WeatherClient.parseHourly(json)
        assertEquals(1, fc?.size)
        val hours = fc!![0].hours
        assertEquals(2, hours.size)
        assertEquals("2026-12-23T01:00", hours[0].timeIso)
        assertEquals(10, hours[0].rainProb)
        assertEquals(12.5, hours[0].gustsKmh!!, 1e-9)
        assertEquals(7.2, hours[0].tempC!!, 1e-9)
        assertEquals(1, hours[0].weatherCode)
        assertEquals(60, hours[1].rainProb)
        assertEquals(95, hours[1].weatherCode)
    }

    @Test fun parse_reads_a_multi_point_reply_in_order() {
        // Con varios puntos, `hourly` viene como array (uno por punto), en el orden pedido.
        val json = """
            {"hourly":[
              {"time":["2026-12-23T01:00"],"precipitation_probability":[10],
               "wind_gusts_10m":[5.0],"temperature_2m":[8.0],"weather_code":[1]},
              {"time":["2026-12-23T01:00"],"precipitation_probability":[90],
               "wind_gusts_10m":[60.0],"temperature_2m":[-1.0],"weather_code":[96]}
            ]}
        """.trimIndent()
        val fc = WeatherClient.parseHourly(json)
        assertEquals(2, fc?.size)
        assertEquals(10, fc!![0].hours[0].rainProb)
        assertEquals(90, fc[1].hours[0].rainProb)
        assertEquals(96, fc[1].hours[0].weatherCode)
    }

    @Test fun parse_reads_the_real_multi_point_reply() {
        // La forma que Open-Meteo responde de verdad con varias coordenadas (campo 2026-12-26):
        // un **array de raíz**, una previsión entera por punto, no `hourly` como array.
        val json = """
            [{"latitude":41.6,"longitude":-4.8,"utc_offset_seconds":3600,"timezone":"Europe/Madrid",
              "hourly":{"time":["2026-12-26T01:00"],"precipitation_probability":[10],
               "wind_gusts_10m":[5.0],"temperature_2m":[8.0],"weather_code":[1]}},
             {"latitude":41.6,"longitude":-4.7,"utc_offset_seconds":3600,"timezone":"Europe/Madrid",
              "hourly":{"time":["2026-12-26T01:00"],"precipitation_probability":[90],
               "wind_gusts_10m":[60.0],"temperature_2m":[-1.0],"weather_code":[96]}}]
        """.trimIndent()
        val fc = WeatherClient.parseHourly(json)
        assertEquals(2, fc?.size)
        assertEquals(10, fc!![0].hours[0].rainProb)
        assertEquals(90, fc[1].hours[0].rainProb)
        assertEquals(3600, fc[0].utcOffsetSeconds)
    }

    @Test fun missing_values_stay_null_not_zero() {
        // Open-Meteo responde `null` cuando no tiene dato: «sin dato» no es «cero».
        val json = """
            {"hourly":{"time":["2026-12-23T01:00"],
             "precipitation_probability":[null],
             "wind_gusts_10m":[null],
             "temperature_2m":[null],
             "weather_code":[null]}}
        """.trimIndent()
        val h = WeatherClient.parseHourly(json)?.first()?.hours?.first()
        assertEquals("2026-12-23T01:00", h?.timeIso)
        assertNull(h?.rainProb)
        assertNull(h?.gustsKmh)
        assertNull(h?.tempC)
        assertNull(h?.weatherCode)
    }

    @Test fun broken_or_missing_replies_answer_null() {
        // Una página de error HTML no es una previsión.
        assertNull(WeatherClient.parseHourly("<html><body>error 502</body></html>"))
        // Sin la clave `hourly` (por ejemplo un objeto de error de Open-Meteo).
        assertNull(WeatherClient.parseHourly("""{"reason":{"message":"x"}}"""))
        // JSON roto.
        assertNull(WeatherClient.parseHourly("""{"hourly":{"time":["2026-12-23T01:00""""))
    }
}
