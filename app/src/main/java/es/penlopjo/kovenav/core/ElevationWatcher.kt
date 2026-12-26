package es.penlopjo.kovenav.core

import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.nav.OsmRouter
import es.penlopjo.kovenav.ui.Prediction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Todo T3.1: mantiene [KoveRuntime.elevationProfile] al día cuando cambia la ruta de la carta.
 *
 * La regla del perfil es [ElevationProfile] (pura y testeada); esto es el pegamento que la
 * dispara, con el patrón de los watchers existentes (`CurveWatcher`, `TripWatcher`): se muestrean
 * Flows, no hay latido.
 *
 * - **La ruta elegida manda** (pedida del rider 2026-12-26): si hay carretera del SDK
 *   ([KoveState.routeEnvelope], que `previewVariant` refresca al tocar una fila), el perfil se
 *   pide al servidor sobre esa forma muestreada ([ElevationProfile.sampleCoords]) — una pierna de
 *   200 km con una sola parada tiene perfil. Sin carretera, el perfil cae a las paradas como
 *   antes.
 * - **Invalidación al cambiar la ruta**: la firma son las paradas con sus `<ele>` y sus
 *   coordenadas, la fila tocada y el extremo de la carretera; si no cambia, no se recalcula ni se
 *   llama al servidor.
 * - **Coordenadas** (ramal de paradas): [RouteStore.pointsOf] las da en el orden de la carta; si
 *   alguna parada aún no tiene coordenadas (el `FetchPlace` de Places llega una a una), se espera
 *   a la próxima emisión del Flow de coords en vez de dibujar un perfil incompleto.
 * - **Alturas**: si **todas** las paradas traen el `<ele>` del GPX, se usa esa serie (sin red); si
 *   falta una, se llama a Valhalla `/height` con la forma entera — no se mezclarían dos series. La
 *   llamada va en `Dispatchers.IO` y el resultado se publica solo si la firma sigue viva (la ruta
 *   cambió mientras se preguntaba → se descarta).
 * - **Superficie de solo lectura**: no registra clave de anillo (norma dura 2); el perfil se
 *   pinta en «Rutas y tracks» del móvil. La TFT lo pedirá el rider más adelante.
 */
object ElevationWatcher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Puntos de la polyline de la ruta que se le piden al servidor: la gráfica topea en
     *  [ElevationProfile.MAX_POINTS] y pedir más sería facturar de más. */
    private const val ROAD_SAMPLES = 120

    /** La firma del último perfil calculado: sin cambio, no se toca nada. */
    private var signature: String? = null

    /** El contexto del rider (2026-12-26): la altura de cada parada sobre la carretera. La parada
     *  no tiene altura propia — la tiene la carretera por la que pasa —, así que su marca es la
     *  proyección de sus coordenadas sobre la forma con la que se calculó el perfil. */
    private fun withMarks(
        p: ElevationProfile.Profile,
        s: Source,
        shape: List<Pair<Double, Double>>,
    ): ElevationProfile.Profile {
        val marks = s.route.mapNotNull { stop ->
            val c = s.coords[stop.placeId] ?: return@mapNotNull null
            val pr = ElevationProfile.projectOnto(shape, p.samples, c) ?: return@mapNotNull null
            ElevationProfile.Mark(stop.primary, pr.first, pr.second)
        }
        return p.copy(marks = marks)
    }

    fun start() {
        scope.launch {
            combine(
                KoveRuntime.route, RouteStore.coords, KoveState.routeEnvelope, KoveState.selectedRow,
            ) { route, coords, env, sel -> Source(route, coords, env, sel) }
                .collect { recompute(it) }
        }
    }

    /** Las cuatro señales que invalidan el perfil: las paradas, sus coordenadas, la carretera de
     *  la ruta (el polyline del SDK) y la fila que el rider ha tocado. */
    private data class Source(
        val route: List<Prediction>,
        val coords: Map<String, Pair<Double, Double>>,
        val env: List<LatLng>,
        val sel: Int,
    )

    private fun recompute(s: Source) {
        val routeSig = s.route.joinToString("|") { p ->
            val c = s.coords[p.placeId]
            "${p.placeId}:${p.ele ?: ""}:${c?.first ?: "?"},${c?.second ?: "?"}"
        }
        val head = s.env.firstOrNull()?.let { "${it.latitude},${it.longitude}" } ?: "-"
        val tail = s.env.lastOrNull()?.let { "${it.latitude},${it.longitude}" } ?: "-"
        val sig = routeSig + "|" + s.sel + "|" + s.env.size + ":" + head + ":" + tail
        if (sig == signature) return
        signature = sig
        // Pedida del rider 2026-12-26: el perfil se hace con la **ruta seleccionada** (la polyline
        // del SDK, que `previewVariant` refresca al tocar una fila), no con los puntos de paso.
        if (s.env.size >= 2) {
            val sampled =
                ElevationProfile.sampleCoords(s.env.map { it.latitude to it.longitude }, ROAD_SAMPLES)
            KoveRuntime.elevationBusy.value = true
            scope.launch(Dispatchers.IO) {
                val heights = OsmRouter.fetchHeight(sampled)
                KoveRuntime.elevationBusy.value = false
                if (sig != signature) return@launch // la ruta cambió mientras se preguntaba
                if (heights == null) {
                    KoveRuntime.elevationProfile.value = null
                    return@launch // el fetch ya dejó su línea de log
                }
                val p = ElevationProfile.of(sampled, heights)?.let { withMarks(it, s, sampled) }
                KoveRuntime.elevationProfile.value = p
                if (p != null) {
                    KoveLog.add("perfil", "perfil de altitud de la ruta elegida: desde el servidor (${sampled.size} puntos)")
                }
            }
            return
        }
        if (s.route.size < 2) {
            KoveRuntime.elevationProfile.value = null
            return
        }
        val pts = s.route.mapNotNull { s.coords[it.placeId] }
        if (pts.size < 2 || pts.size != s.route.size) return // faltan coords: se espera
        val eles = s.route.map { it.ele }
        if (eles.all { it != null }) {
            // El GPX traía `<ele>` en todas las paradas: la serie es del fichero, sin red.
            KoveRuntime.elevationProfile.value =
                ElevationProfile.of(pts, eles.map { it!! })?.let { withMarks(it, s, pts) }
            KoveLog.add("perfil", "perfil de altitud del track: desde el GPX")
            return
        }
        // Falta `<ele>` en alguna parada: se pregunta la forma entera a Valhalla `/height`.
        KoveRuntime.elevationBusy.value = true
        scope.launch(Dispatchers.IO) {
            val heights = OsmRouter.fetchHeight(pts)
            KoveRuntime.elevationBusy.value = false
            if (sig != signature) return@launch // la ruta cambió mientras se preguntaba
            if (heights == null) {
                KoveRuntime.elevationProfile.value = null
                return@launch // el fetch ya dejó su línea de log
            }
            val p = ElevationProfile.of(pts, heights)?.let { withMarks(it, s, pts) }
            KoveRuntime.elevationProfile.value = p
            if (p != null) KoveLog.add("perfil", "perfil de altitud del track: desde el servidor")
        }
    }
}