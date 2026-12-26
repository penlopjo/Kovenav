package es.penlopjo.kovenav.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Todo T1.4: el cargador del **Tiempo en ruta** (receta D, ver D8 en `Todo.md`).
 *
 * **A demanda**: la sección «Tiempo en ruta» llama a [load] al abrirse; **no** se dispara solo al
 * iniciar ruta (ahorra datos y batería y respeta el free tier de Open-Meteo). La caché de 30 min de
 * [WeatherClient] hace que reabrir dentro del TTL no vuelva a gastar peticiones.
 *
 * Lee la mesa que ya usa la línea de ruta: la carretera ([RouteRoad.of] sobre los stops y el
 * envelope), el progreso ([RouteLine.progress] → km actual y total) y lo que queda hasta el destino
 * del TBT para la velocidad media. Sin guía, la velocidad sale de la ruta planificada
 * ([KoveState.routeVariants]); sin ninguna fuente de velocidad **no se estima la hora de paso** y la
 * sección lo dice («sin dato»), no inventa una hora.
 *
 * El resultado se publica en [weather] y [status] (`StateFlow`): la sección de móvil y la línea de
 * aviso de la carta pintan **el mismo** Flow (norma dura 3). La regla pura vive en [WeatherPlan];
 * aquí sólo hay lectura de estado y la llamada a la red.
 */
object WeatherWatcher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Estado de la carga: lo pinta la sección («pidiendo…», «sin ruta», «sin dato», o los puntos). */
    enum class LoadState { IDLE, LOADING, OK, NO_ROUTE, NO_DATA }

    private val _status = MutableStateFlow(LoadState.IDLE)
    val status: StateFlow<LoadState> = _status

    private val _weather = MutableStateFlow<List<RouteWeather>>(emptyList())

    /** Los puntos con su hora de paso y sus amenazas: los pintan la sección y la carta (norma dura 3). */
    val weather: StateFlow<List<RouteWeather>> = _weather

    private val _why = MutableStateFlow("")

    /** La razón del último fallo, en las palabras del log: la sección la pinta para que el «sin
     *  dato» no sea ciego (pedida del rider 2026-12-26). Se limpia en cada carga buena. */
    val why: StateFlow<String> = _why

    /** Momento de la última carga buena: dentro del TTL de la caché no se vuelve a pedir. */
    private var loadedAtMs = 0L

    /**
     * Carga el tiempo de lo que queda por delante de la ruta. La llaman la sección y la carta al
     * mostrarse (a demanda): si ya hay una carga en curso, o los datos tienen menos del TTL de la
     * caché, no hace nada (sin carrera, sin parpadeo y sin gastar petición). Sin ruta, sin carretera
     * o sin fuente de velocidad, publica el estado que le corresponde y la sección lo pinta
     * («sin dato»), nunca un crash.
     */
    /**
     * @param force salta el guard de TTL pero no el de carrera: cuando la **carretera cambia**
     *  (llega la tanda, o el rider toca otra fila de rutas), la previsión anterior describe otra
     *  carretera y hay que pedirla aunque el caché siga caliente.
     */
    fun load(force: Boolean = false) {
        if (_status.value == LoadState.LOADING) return
        if (!force && _status.value == LoadState.OK &&
            System.currentTimeMillis() - loadedAtMs < WeatherClient.CACHE_TTL_MS
        ) return
        scope.launch {
            _status.value = LoadState.LOADING
            val route = KoveRuntime.route.value
            val road = if (route.isNotEmpty()) {
                RouteRoad.of(RouteOps.routePoints(), KoveState.routeEnvelope.value)
            } else emptyList()
            if (road.size < 2) {
                fail(LoadState.NO_ROUTE, "sin ruta: no hay tiempo que pedir")
                return@launch
            }
            val tbt = KoveState.tbt.value
            val pos = KoveState.position.value
            val (kmNow, total) = RouteLine.progress(
                road, KoveState.navRunning.value, tbt.totalMeters, tbt.remainingMeters,
                pos?.latitude, pos?.longitude,
            )
            val from = kmNow ?: 0.0
            val ahead = WeatherPlan.sampleRangeKms(from, total)
            if (ahead.isEmpty()) {
                fail(LoadState.NO_ROUTE, "destino al alcance: nada por delante")
                return@launch
            }
            // Velocidad media: la del TBT mientras se guía; sin guía, la de la ruta planificada.
            val tbtSpeed = if (KoveState.navRunning.value) {
                WeatherPlan.avgSpeedKmh(tbt.remainingMeters, tbt.remainingSeconds)
            } else null
            val speed = tbtSpeed ?: variantSpeedKmh()
            if (speed == null) {
                fail(LoadState.NO_DATA, "sin velocidad: no se puede estimar la hora de paso")
                return@launch
            }
            val cum = RoadPois.cumulative(road)
            val coords = ahead.map { km -> RoadPois.pointAtKm(road, cum, km) }
            val forecasts = WeatherClient.fetch(coords)
            if (forecasts == null) {
                fail(LoadState.NO_DATA, "sin dato del tiempo")
                return@launch
            }
            val now = System.currentTimeMillis()
            val points = ahead.mapIndexed { i, km ->
                val passMs = WeatherPlan.passTimeMs(now, speed, km - from)
                WeatherPlan.routeWeatherAt(km, passMs, forecasts.getOrNull(i))
            }
            _weather.value = points
            _status.value = LoadState.OK
            _why.value = ""
            loadedAtMs = System.currentTimeMillis()
            KoveLog.add("tiempo", "tiempo en ruta: ${points.size} puntos")
        }
    }

    /** Velocidad de respaldo sin guía: la ruta planificada ([KoveState.routeVariants]), la primera
     *  con distancia y duración. Es una estimación (las variantes son alternativas), pero mejor que
     *  inventar una velocidad o dejar la hora sin dato cuando hay una ruta calculada. */
    private fun variantSpeedKmh(): Double? {
        val v = KoveState.routeVariants.value.firstOrNull { it.meters > 0 && it.seconds > 0 } ?: return null
        return WeatherPlan.avgSpeedKmh(v.meters, v.seconds)
    }

    private fun fail(state: LoadState, why: String) {
        _weather.value = emptyList()
        _status.value = state
        _why.value = why
        KoveLog.add("tiempo", why)
    }
}
