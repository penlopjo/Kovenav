package es.penlopjo.kovenav.core

/**
 * Todo T1.4: **Tiempo en ruta** — el plan **puro**. Muestrea la ruta cada ~30 km (máximo 10 puntos),
 * calcula la hora de paso en cada punto y clasifica el tiempo (lluvia, viento, frío, tormenta).
 *
 * El dato meteorológico llega **ya parseado** desde `WeatherClient` (Open-Meteo, receta D: ver D8 en
 * `Todo.md`); este fichero **no** pide nada a la red: es aritmética de muestreo, hora y clasificación.
 * Puro y testeable; las superficies (móvil y TFT) leen lo que produzca el cliente.
 *
 * **Clasificación** (umbrales de la spec):
 * - **Lluvia**: probabilidad de precipitación ≥ 50 %.
 * - **Viento**: rachas ≥ 50 km/h.
 * - **Frío**: temperatura ≤ 3 °C.
 * - **Tormenta**: código WMO ≥ 95.
 *
 * Un `null` en una variable significa **«sin dato»** (la cabecera no lo mandó o no hay cobertura):
 * **no amenaza** — no es lo mismo «no llueve» que «no se sabe».
 */

/** Las amenazas que el rider debe conocer en un punto de la ruta. */
enum class WeatherThreat { RAIN, WIND, COLD, STORM }

/** La palabra de cada amenaza, en las palabras que lee el rider (norma dura 3: una mesa, dos superficies). */
fun weatherThreatLabel(t: WeatherThreat): String = when (t) {
    WeatherThreat.RAIN -> "lluvia"
    WeatherThreat.WIND -> "viento"
    WeatherThreat.COLD -> "frío"
    WeatherThreat.STORM -> "tormenta"
}

/**
 * El tiempo en un punto de la ruta: el km, la hora de paso estimada y las variables **ya parseadas**
 * (las trae `WeatherClient`). [threats] deriva la clasificación con [WeatherPlan.classify].
 */
data class RouteWeather(
    val km: Double,
    val passTimeMs: Long,
    val rainProb: Int?,
    val gustsKmh: Double?,
    val tempC: Double?,
    val weatherCode: Int?,
) {
    /** Las amenazas de este punto (vacío = sin aviso en este punto). */
    val threats: Set<WeatherThreat> by lazy {
        WeatherPlan.classify(rainProb, gustsKmh, tempC, weatherCode)
    }
}

object WeatherPlan {

    /** Separación objetivo entre muestras (km). */
    const val SAMPLE_KM = 30.0

    /** Máximo de puntos muestreados (siempre incluye el inicio y el final). */
    const val MAX_POINTS = 10

    // Umbrales de clasificación (spec T1.4).
    const val RAIN_PCT = 50      // probabilidad de precipitación ≥ 50 %
    const val GUSTS_KMH = 50.0   // rachas ≥ 50 km/h
    const val COLD_C = 3.0       // temperatura ≤ 3 °C
    const val STORM_CODE = 95    // código WMO de tormenta ≥ 95

    /**
     * Muestrea la ruta en km: cada ~[SAMPLE_KM], máximo [MAX_POINTS] puntos, **incluyendo siempre el
     * inicio (0) y el final ([totalKm])**. Si la separación fija pasara del máximo, la ensancha
     * (reparte parejo). Sin ruta (`totalKm <= 0`), sólo el inicio.
     */
    fun sampleKms(totalKm: Double): List<Double> {
        if (totalKm <= 0.0) return listOf(0.0)
        val maxSeg = MAX_POINTS - 1
        val seg = Math.ceil(totalKm / SAMPLE_KM).toInt().coerceIn(1, maxSeg)
        val step = totalKm / seg
        // 0, step, 2*step, …, (seg-1)*step y el final: seg+1 puntos, repartidos parejos.
        return List(seg) { i -> i * step } + totalKm
    }

    /**
     * Como [sampleKms] pero sobre **lo que queda por delante**: desde el km en el que está el rider
     * ([fromKm]) hasta el destino ([toKm]), cada ~[SAMPLE_KM], máximo [MAX_POINTS] puntos, con los
     * dos extremos. Lo que el rider ya pasó no se muestrea (su tiempo ya pasó). Si no queda ruta
     * ([toKm] <= [fromKm], el destino al alcance), lista vacía: nada por delante que avisar.
     */
    fun sampleRangeKms(fromKm: Double, toKm: Double): List<Double> {
        if (toKm <= fromKm) return emptyList()
        val spanKm = toKm - fromKm
        val maxSeg = MAX_POINTS - 1
        val seg = Math.ceil(spanKm / SAMPLE_KM).toInt().coerceIn(1, maxSeg)
        val step = spanKm / seg
        return List(seg) { i -> fromKm + i * step } + toKm
    }

    /**
     * Hora de paso (epoch ms) en el km [km] de la ruta, saliendo a las [startMs] con velocidad media
     * [avgSpeedKmh]. **Sin velocidad no se puede estimar** (`avgSpeedKmh <= 0`): devuelve [startMs] y
     * la superficie pinta la hora como desconocida, no una hora inventada.
     */
    fun passTimeMs(startMs: Long, avgSpeedKmh: Double, km: Double): Long {
        if (avgSpeedKmh <= 0.0) return startMs
        val hours = km / avgSpeedKmh
        return startMs + (hours * 3_600_000.0).toLong()
    }

    /**
     * Clasifica el tiempo de un punto: el conjunto de amenazas que trae. Un `null` (sin dato) **no
     * amenaza**. El conjunto conserva el orden de las amenazas (lluvia, viento, frío, tormenta) para
     * que la línea de aviso sea determinista.
     */
    fun classify(rainProb: Int?, gustsKmh: Double?, tempC: Double?, weatherCode: Int?): Set<WeatherThreat> {
        val threats = linkedSetOf<WeatherThreat>()
        if (rainProb != null && rainProb >= RAIN_PCT) threats.add(WeatherThreat.RAIN)
        if (gustsKmh != null && gustsKmh >= GUSTS_KMH) threats.add(WeatherThreat.WIND)
        if (tempC != null && tempC <= COLD_C) threats.add(WeatherThreat.COLD)
        if (weatherCode != null && weatherCode >= STORM_CODE) threats.add(WeatherThreat.STORM)
        return threats
    }

    /**
     * Velocidad media (km/h) de lo que queda de ruta, a partir de lo que el SDK dice que queda
     * hasta el destino (`tbt.remainingMeters` / `tbt.remainingSeconds`). `null` si no hay dato o
     * los valores no son positivos: **sin velocidad no se estima la hora de paso** (la superficie
     * pinta la hora como desconocida, no una hora inventada).
     */
    fun avgSpeedKmh(remainingMeters: Int?, remainingSeconds: Int?): Double? {
        if (remainingMeters == null || remainingSeconds == null) return null
        if (remainingMeters <= 0 || remainingSeconds <= 0) return null
        return (remainingMeters / 1000.0) / (remainingSeconds / 3600.0)
    }

    /**
     * La palabra de la condición del código WMO, en las palabras que lee el rider (pedida del
     * rider 2026-12-26: «solo me muestra frío … no es significativo»: la línea tiene que decir si
     * hay niebla, lluvia…).
     */
    fun conditionWord(code: Int?): String = when {
        code == null -> "sin dato"
        code == 0 -> "despejado"
        code <= 2 -> "nubes"
        code == 3 -> "nublado"
        code in 45..48 -> "niebla"
        code in 51..57 -> "llovizna"
        code in 61..65 -> "lluvia"
        code in 66..67 -> "lluvia helada"
        code in 71..77 -> "nieve"
        code in 80..82 -> "chubascos"
        code in 85..86 -> "nieve"
        code >= 95 -> "tormenta"
        else -> "cambio de tiempo"
    }

    /**
     * La línea de un punto de la ruta en las palabras que lee el rider (norma dura 3: el texto lo
     * genera core): kilómetro · hora de paso · temperatura · condición, y detrás las amenazas que
     * la condición no diga ya. Pedida del rider 2026-12-26: «el tiempo en ruta solo me muestra
     * frío … no hay temperatura, si hay niebla, solo o lloviendo....» y, lo mismo el día, «frío es
     * subjetivo, con la temperatura basta»: la amenaza COLD no se pinta, el resto sí.
     */
    fun routeLine(w: RouteWeather): String {
        val temp = w.tempC?.let { "${Math.round(it)}°" } ?: "sin temperatura"
        val cond = conditionWord(w.weatherCode)
        val extra = w.threats.filter { it != WeatherThreat.COLD }
            .map { weatherThreatLabel(it) }.filter { !cond.contains(it) }
        return "km ${w.km.toInt()} · ${hhmm(w.passTimeMs)} · $temp · $cond" +
            (if (extra.isEmpty()) "" else " · " + extra.joinToString(", "))
    }

    private val ISO_HOUR = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

    /**
     * Epoch ms de una hora horaria de Open-Meteo («2026-12-23T01:00», local con `timezone=auto`)
     * en el desplazamiento UTC del punto. `null` si la hora no se puede leer (no se inventa una).
     */
    fun hourlyEpochMs(timeIso: String, utcOffsetSeconds: Int): Long? = try {
        java.time.LocalDateTime.parse(timeIso, ISO_HOUR)
            .toEpochSecond(java.time.ZoneOffset.ofTotalSeconds(utcOffsetSeconds)) * 1000L
    } catch (e: Exception) {
        null
    }

    /**
     * Índice de la hora horaria más cercana a la hora de paso [passMs] (epoch ms), o `null` si la
     * previsión no tiene horas legibles. La hora de paso va en UTC y las horas horarias son
     * locales: se comparan todo en epoch ms con el [HourlyForecast.utcOffsetSeconds] del punto.
     */
    fun nearestHourIndex(fc: HourlyForecast, passMs: Long): Int? {
        var best = -1
        var bestDiff = Long.MAX_VALUE
        fc.hours.forEachIndexed { i, h ->
            val e = hourlyEpochMs(h.timeIso, fc.utcOffsetSeconds) ?: return@forEachIndexed
            val diff = Math.abs(e - passMs)
            if (diff < bestDiff) {
                bestDiff = diff
                best = i
            }
        }
        return if (best >= 0) best else null
    }

    /**
     * El tiempo de un punto muestreado: la hora horaria más cercana a su hora de paso. Sin
     * previsión o sin horas legibles, las variables quedan `null` (sin dato: el punto no amenaza,
     * pero la superficie lo pinta como desconocido).
     */
    fun routeWeatherAt(km: Double, passMs: Long, fc: HourlyForecast?): RouteWeather {
        val h = if (fc == null) null else nearestHourIndex(fc, passMs)?.let { fc.hours.getOrNull(it) }
        return RouteWeather(
            km = km,
            passTimeMs = passMs,
            rainProb = h?.rainProb,
            gustsKmh = h?.gustsKmh,
            tempC = h?.tempC,
            weatherCode = h?.weatherCode,
        )
    }

    /** epoch ms → `HH:mm` local: la hora de paso se pinta con el reloj del rider. Lo comparte la
     *  sección de gestión de tracks y la línea de aviso (carta y TFT): una sola mesa (norma dura 3). */
    fun hhmm(ms: Long): String =
        java.time.Instant.ofEpochMilli(ms)
            .atZone(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))

    /**
     * La línea de aviso de las superficies de solo lectura (la carta del móvil y la TFT pintada): el
     * texto de la amenaza **más próxima**, en la forma `lluvia en km 40 · 14:30`, o `null` si no hay
     * ninguna. Una sola mesa para las dos superficies (norma dura 3): la carta del móvil y la Kove
     * pintada leen el mismo texto, calculado aquí (receta C: la regla y el texto viven en `core/`).
     * La lista viene en km creciente (muestreada de lo que queda por delante), así que el primer
     * punto con amenaza es el más próximo al rider.
     */
    fun threatLine(weather: List<RouteWeather>): String? {
        val t = weather.firstOrNull { it.threats.isNotEmpty() } ?: return null
        val threats = t.threats.joinToString(", ") { weatherThreatLabel(it) }
        return "$threats en km ${t.km.toInt()} · ${hhmm(t.passTimeMs)}"
    }
}
