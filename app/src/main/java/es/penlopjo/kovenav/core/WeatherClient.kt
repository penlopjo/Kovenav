package es.penlopjo.kovenav.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Todo T1.4 (receta D, ver D8 en `Todo.md`): el cliente del tiempo (Open-Meteo).
 *
 * Las dos puertas **puras** —[urlFor] y [parseHourly]— se prueban en JVM (sin red ni Android);
 * [fetch] es lo único que toca la red: `Dispatchers.IO`, caché **solo en memoria de 30 min** y
 * coordenadas **redondeadas a 2 decimales** (aciertos de caché y privacidad: el proveedor no recibe
 * la posición exacta). Sin red o con error → `null` + una línea de log `tiempo:`; la superficie
 * pinta «sin dato», **nunca** un crash.
 *
 * Open-Meteo no pide clave (uso personal no comercial, D2) y con varios puntos responde **una sola
 * vez** (`hourly` viene como array, uno por punto), así que la ruta entera se pide en una petición.
 */

/** Una hora de previsión, ya parseada. Las variables son **nullables**: Open-Meteo responde `null`
 *  cuando no tiene dato, y «sin dato» no es lo mismo que «cero» (lo ve [WeatherPlan.classify]). */
data class HourlySlice(
    val timeIso: String,
    val rainProb: Int?,
    val gustsKmh: Double?,
    val tempC: Double?,
    val weatherCode: Int?,
)

/** La previsión horaria de un punto de la ruta, en el orden en que se pidió. [utcOffsetSeconds] es
 *  el desplazamiento UTC del punto (lo trae Open-Meteo con `timezone=auto`): hace falta para casar la
 *  **hora de paso** (epoch ms, UTC) con las horas horarias (locales, «2026-12-23T01:00»). */
data class HourlyForecast(val hours: List<HourlySlice>, val utcOffsetSeconds: Int = 0)

object WeatherClient {

    private const val HOST = "https://api.open-meteo.com"
    private const val HOURLY = "precipitation_probability,wind_gusts_10m,temperature_2m,weather_code"

    /** Caché en memoria: 30 min (receta D). Al reabrir la app se vuelve a pedir. */
    const val CACHE_TTL_MS = 30 * 60 * 1000L

    /** Receta D: ventana horaria, tope 48 h. */
    const val FORECAST_DAYS = 2

    // ----------------------------------------------------------------- puertas puras

    /**
     * La URL de Open-Meteo para [points], con las coordenadas **redondeadas a 2 decimales**. Varios
     * puntos van en una sola petición (separados por comas) y `timezone=auto` para que las horas
     * sean las locales del punto (la hora de paso se compara con ellas).
     */
    fun urlFor(points: List<Pair<Double, Double>>, days: Int = FORECAST_DAYS): String {
        val lats = points.joinToString(",") { r2(it.first) }
        val lngs = points.joinToString(",") { r2(it.second) }
        return "$HOST/v1/forecast?latitude=$lats&longitude=$lngs&hourly=$HOURLY" +
                "&forecast_days=$days&timezone=auto"
    }

    /** Redondeo a 2 decimales **sin trampas de locale**: `Double.toString` siempre usa punto,
     *  mientras que `String.format` con el locale español respondería «40,00» y Open-Meteo lo
     *  rechazaría. El redondeo da además el acierto de caché de la receta D. */
    private fun r2(v: Double): String = (Math.round(v * 100.0) / 100.0).toString()

    /**
     * La respuesta de Open-Meteo → la previsión horaria de **cada punto pedido, en el mismo
     * orden**. Con una coordenada `hourly` es un objeto; con varias, un array (uno por punto).
     * `null` si el JSON está roto (una página de error HTML no es una previsión) y cada variable
     * queda `null` cuando Open-Meteo responde `null` (sin dato).
     */
    fun parseHourly(text: String): List<HourlyForecast>? {
        val root = JsonSmall.parse(text)
        val objRoot = root as? Json.Obj
        // Con una coordenada la raíz es un objeto y `hourly` es su bloque; con varias, Open-Meteo
        // responde un **array de raíz** (una previsión entera por punto, cada una con su `hourly`):
        // la forma medida en campo el 2026-12-26, y la razón de que la sección se quedara sin datos
        // en el móvil del rider (HTTP 200 + «respuesta no entendida»).
        // Cada entrada es el bloque `hourly` con su objeto hermano (del que sale el offset UTC).
        val entries: List<Pair<Json.Obj, Json.Obj>> = if (objRoot != null) {
            when (val hourly = objRoot.o("hourly")) {
                is Json.Arr -> hourly.v.mapNotNull { it as? Json.Obj }.map { objRoot to it }
                is Json.Obj -> listOf(objRoot to hourly)
                else -> return null
            }
        } else when (root) {
            is Json.Arr -> root.v.mapNotNull { e ->
                val pre = e as? Json.Obj ?: return@mapNotNull null
                val hourly = pre.o("hourly") as? Json.Obj ?: return@mapNotNull null
                pre to hourly
            }
            else -> return null
        }
        if (entries.isEmpty()) return null
        // El desplazamiento UTC: con una coordenada es un número en la raíz; con varias, cada
        // previsión lleva el suyo. Una ruta rara vez cruza husos, así que tomamos el primero.
        val offset = if (objRoot != null) {
            when (val o = objRoot.o("utc_offset_seconds")) {
                is Json.Num -> o.v.toInt()
                is Json.Arr -> (o.v.firstOrNull() as? Json.Num)?.v?.toInt() ?: 0
                else -> 0
            }
        } else {
            (entries.first().first.o("utc_offset_seconds") as? Json.Num)?.v?.toInt() ?: 0
        }
        return entries.map { parseBlock(it.second, offset) }
    }

    private fun parseBlock(h: Json.Obj, utcOffsetSeconds: Int): HourlyForecast {
        val times = h.a("time").mapNotNull { (it as? Json.Str)?.v }
        val rain = h.a("precipitation_probability").map { (it as? Json.Num)?.v?.toInt() }
        val gusts = h.a("wind_gusts_10m").map { (it as? Json.Num)?.v }
        val temp = h.a("temperature_2m").map { (it as? Json.Num)?.v }
        val code = h.a("weather_code").map { (it as? Json.Num)?.v?.toInt() }
        val hours = times.mapIndexed { i, t ->
            HourlySlice(
                timeIso = t,
                rainProb = rain.getOrNull(i),
                gustsKmh = gusts.getOrNull(i),
                tempC = temp.getOrNull(i),
                weatherCode = code.getOrNull(i),
            )
        }
        return HourlyForecast(hours, utcOffsetSeconds)
    }

    // ----------------------------------------------------------------- red (IO + caché)

    /** Clave = coordenadas redondeadas; valor = previsión + momento de la petición. */
    private val cache = HashMap<String, Pair<List<HourlyForecast>, Long>>()

    /**
     * Pide la previsión horaria de [points]. Caché en memoria de 30 min (receta D): repetir las
     * mismas coordenadas dentro del TTL no gasta datos. `null` si no hay red o hay error (logueado
     * como `tiempo:`); la superficie pinta «sin dato», nunca un crash.
     */
    suspend fun fetch(points: List<Pair<Double, Double>>): List<HourlyForecast>? =
        withContext(Dispatchers.IO) {
            if (points.isEmpty()) return@withContext null
            val key = points.joinToString("|") { "${r2(it.first)},${r2(it.second)}" }
            val now = System.currentTimeMillis()
            cache[key]?.let { (fc, at) -> if (now - at < CACHE_TTL_MS) return@withContext fc }
            val text = request(urlFor(points)) ?: run {
                KoveLog.add("tiempo", "sin respuesta del tiempo")
                return@withContext null
            }
            val fc = parseHourly(text)
            if (fc == null) {
                KoveLog.add("tiempo", "respuesta no entendida")
                return@withContext null
            }
            cache[key] = fc to now
            KoveLog.add("tiempo", "tiempo pedido: ${points.size} puntos")
            fc
        }

    private fun request(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 20000
        c.requestMethod = "GET"
        // Los servidores públicos dan 403 al User-Agent de Java por defecto (receta D).
        c.setRequestProperty("User-Agent", "KoveNav/1.0 (rider app; contact: penlopjo.es)")
        val code = c.responseCode
        if (code != 200) {
            KoveLog.add("tiempo", "el tiempo respondió $code")
            null
        } else {
            c.inputStream.bufferedReader().readText()
        }
    } catch (e: Exception) {
        KoveLog.add("tiempo", "el tiempo no respondió: ${e.message}")
        null
    }
}
