package es.penlopjo.kovenav.core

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
 * - **Invalidación al cambiar la ruta** (checklist de T3.1): la firma es la lista de paradas con
 *   sus `<ele>` y sus coordenadas; si no cambia, no se recalcula ni se llama al servidor.
 * - **Coordenadas**: [RouteStore.pointsOf] las da en el orden de la carta; si alguna parada aún
 *   no tiene coordenadas (el `FetchPlace` de Places llega una a una), se espera a la próxima
 *   emisión del Flow de coords en vez de dibujar un perfil incompleto.
 * - **Alturas**: si **todas** las paradas traen el `<ele>` del GPX, se usa esa serie (sin red);
 *   si falta una, se llama a Valhalla `/height` con la forma entera — no se mezclarían dos
 *   series. La llamada va en `Dispatchers.IO` y el resultado se publica solo si la firma sigue
 *   viva (la ruta cambió mientras se preguntaba → se descarta).
 * - **Superficie de solo lectura**: no registra clave de anillo (norma dura 2); el perfil se
 *   pinta en «Gestión de tracks» del móvil. La TFT lo pedirá el rider más adelante.
 */
object ElevationWatcher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** La firma del último perfil calculado: sin cambio, no se toca nada. */
    private var signature: String? = null

    fun start() {
        scope.launch {
            combine(KoveRuntime.route, RouteStore.coords) { route, coords -> route to coords }
                .collect { (route, coords) -> recompute(route, coords) }
        }
    }

    private fun recompute(route: List<Prediction>, coords: Map<String, Pair<Double, Double>>) {
        val sig = route.joinToString("|") { p ->
            val c = coords[p.placeId]
            "${p.placeId}:${p.ele ?: ""}:${c?.first ?: "?"},${c?.second ?: "?"}"
        }
        if (sig == signature) return
        signature = sig
        if (route.size < 2) {
            KoveRuntime.elevationProfile.value = null
            return
        }
        val pts = route.mapNotNull { coords[it.placeId] }
        if (pts.size < 2 || pts.size != route.size) return // faltan coords: se espera
        val eles = route.map { it.ele }
        if (eles.all { it != null }) {
            // El GPX traía `<ele>` en todas las paradas: la serie es del fichero, sin red.
            KoveRuntime.elevationProfile.value = ElevationProfile.of(pts, eles.map { it!! })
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
            val p = ElevationProfile.of(pts, heights)
            KoveRuntime.elevationProfile.value = p
            if (p != null) KoveLog.add("perfil", "perfil de altitud del track: desde el servidor")
        }
    }
}