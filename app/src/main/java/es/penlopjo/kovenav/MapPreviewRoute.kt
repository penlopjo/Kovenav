package es.penlopjo.kovenav
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.location.Geocoder
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapsInitializer
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.FollowMyLocationOptions
import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.navigation.ForceNightMode
import com.google.android.libraries.navigation.NavigationView
import com.google.android.libraries.navigation.RoadSnappedLocationProvider
import com.google.android.libraries.navigation.SpeedometerUiOptions
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RouteRoad
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RadarWatch
import es.penlopjo.kovenav.core.RouteDraw
import es.penlopjo.kovenav.core.RouteDrawAction
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.mirror.MapRouteOverlay
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.nav.invalidateVariants
import es.penlopjo.kovenav.nav.navigate
import es.penlopjo.kovenav.nav.OsmNav
import es.penlopjo.kovenav.nav.OsmRouter
import es.penlopjo.kovenav.ui.PhoneMapScreen
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.RemoteUiScreen
import es.penlopjo.kovenav.ui.coordPin
import es.penlopjo.kovenav.ui.isManualPin
import es.penlopjo.kovenav.ui.theme.KoveNavTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import java.util.Locale
import kotlinx.coroutines.launch
    /** The corridor search with the current route and the ticked categories. */
    internal fun MapPreviewActivity.refreshRoadPois() {
        val cats = KoveRuntime.roadPoiCats.value
        val search = KoveRuntime.search
        // la carretera es la del SDK cuando la hay (la sonda de `Calcular` publica la poligonal antes
        // de guiar, y la ruta guiada la mantiene), y la poligonal recta de las paradas cuando no: con
        // **una sola parada** la recta es un punto, y los círculos se pagan alrededor de ese punto, no
        // de la carretera, así que ningún gas ni radar cae dentro y la carta pintaba 0 marcas
        val pts = RouteRoad.of(routePoints(), KoveState.routeEnvelope.value)
        // The radar tick is answered by the census, not by Places: the corridor is the
        // same polyline, so the radar list follows the route in the same beat.
        if (cats.contains("radar")) {
            RadarStore.refresh(this, pts) { list ->
                KoveRuntime.radars.value = list
                RadarWatch.setRoute(pts, list)
            }
        } else {
            KoveRuntime.radars.value = emptyList()
            RadarWatch.setRoute(pts, emptyList())
        }
        if (cats.filter { it != "radar" }.isEmpty() || search == null) {
            KoveRuntime.roadPois.value = emptyList()
            return
        }
        // The circles are centred on the rider's own position, which is what makes the
        // closest POI part of the answer. With no route the rider is the whole corridor,
        // and the list is `cerca de mí` (Google Maps), not an empty card.
        val me = lastLoc?.let { it.latitude to it.longitude }
        poiCenter = me
        RoadPois.refresh(pts, cats, me, search) { list -> KoveRuntime.roadPois.value = list }
    }

    /** The centre the last corridor search was run on. */
    internal var poiCenter: Pair<Double, Double>? = null

    /** The route as ordered `(lat,lng)` pairs. A waypoint whose coordinate is still
     *  unknown cannot take part in the corridor, so it is skipped: the corridor is then
     *  the line the map overlay draws, which is what the rider sees. */
    internal fun MapPreviewActivity.routePoints(): List<Pair<Double, Double>> =
        KoveRuntime.route.value.mapNotNull { p -> RouteStore.coords.value[p.placeId] }

    /** `▲`/`▼` from the route card: la **misma** puerta de `RouteOps` (`moveWp`), así que la carta del
     *  teléfono, la carta pintada de la Kove y el panel Ajustes escriben la ruta por una sola puerta y
     *  dejan la misma línea en el log. El paneo de la ruta sigue la nueva fila por sí mismo, porque
     *  va por el Flow de la ruta. */
    internal fun MapPreviewActivity.moveWaypoint(p: Prediction, delta: Int) {
        RouteOps.moveWp(this, p, delta)
    }

    /** Google Maps' compass button: the camera goes back to north-up and flat, keeping
     *  the centre it is on (the SDK's recenter button does the same with the bearing). */
    /** The route card → SDK destinations: Places places go by place id (the SDK resolves
     *  them on the road), a map pin carries its own coordinates. */
    internal fun MapPreviewActivity.destinationsOf(route: List<Prediction>) = route.map {
        NavDestination(
            title = it.primary,
            placeId = if (it.isManualPin()) null else it.placeId,
            latLng = it.coordPin(),
        )
    }

    /** `Seguir` from the route card: the SDK paints the route over the roads.
     *  Con la **guía del router** encendida (P6) la puerta es otra: el SDK no guía una
     *  carretera que Google no ha calculado, así que la guía son los pasos del router, y el
     *  latido de 1 Hz escribe la tarjeta, la voz y la cámara. Si el router no ha contestado,
     *  se pide el camino y `Seguir` se vuelve a tocar: una guía sin pasos no tiene
     *  maniobra que decir, y arrancar a ciegas pintaría una tarjeta vacía. */
    internal fun MapPreviewActivity.startGuidance(closeCard: Boolean = true) {
        val route = KoveRuntime.route.value
        if (route.isEmpty()) return
        if (RouteFamily.engineOf(KoveState.legalPathsOnly.value) == RouteFamily.Engine.OSM) {
            val plan = KoveState.osmPlan.value
            if (plan == null) {
                KoveLog.add("guia-osm", "el router no ha contestado: se pide el camino, y `Seguir` se toca otra vez")
                OsmRouter.request(waypointsOfRoute(route), KoveState.osmRouterHost.value)
                return
            }
            OsmNav.start(plan)
            KoveRuntime.nav?.startOsmRide()
            KoveState.navRunning.value = true
            if (closeCard) {
                KoveState.routeCardOpen.value = false
                KoveState.routesOpen.value = false
                KoveLog.add("ruta", "la carta de ruta se cierra al arrancar la guía")
            }
            KoveLog.add("guia-osm", "Seguir con el router: ${plan.steps.size} pasos, ${plan.totalMeters} m")
            KoveLog.add("guía", "la guía del router arranca: `navRunning` es true, así que `■` está en la columna")
            return
        }
        KoveRuntime.nav?.navigate(destinationsOf(route), simulate = false, speedKmh = 60f)
        KoveState.navRunning.value = true
        if (closeCard) {
            KoveState.routeCardOpen.value = false
            KoveState.routesOpen.value = false
            KoveLog.add("ruta", "la carta de ruta se cierra al arrancar la guía")
        }
        KoveLog.add("map", "guiando ${route.size} waypoint(s) desde el preview")
        KoveLog.add("guía", "la guía arranca: `navRunning` es true, así que `■` está en la columna")
    }

    /**
     * The stops as (lat, lng) for the router ask. A stop whose coordinates are not known
     * (`FetchPlace` pending) is skipped: a gap in the waypoints routes between the neighbours,
     * and the log names it, so the rider reads why a station did not enter the road.
     */
    internal fun waypointsOfRoute(route: List<Prediction>): List<Pair<Double, Double>> {
        val out = route.mapNotNull { p ->
            p.coordPin()?.let { it.latitude to it.longitude } ?: RouteStore.coords.value[p.placeId]
        }
        if (out.size < route.size) {
            KoveLog.add("guia-osm", "${route.size - out.size} parada(s) sin coordenadas no entran en la petición al router")
        }
        return out
    }

    /** `Ver ruta`: frame the whole route when planning, the SDK overview when guiding. */
    internal fun MapPreviewActivity.overview() {
        if (KoveState.navRunning.value) {
            navStep("showRouteOverview") { navView?.showRouteOverview() }
        } else {
            overlay?.frameNow()
        }
    }

    /** El encuadre **automático** (bandas medidas, cambios de ruta al abrir el mapa): cede la
     *  cámara a la petición de track del rider mientras la carta la lleve visible sin carretera
     *  calculada ([MapCentre.holdsTrackFrame]); la puerta explícita («Ver ruta») no pasa por aquí. */
    internal fun MapPreviewActivity.overviewAuto() {
        // La regla vive en la capa ([MapRouteOverlay.trackFrameHolds] → [MapCentre.holdsTrackFrame]):
        // el dibujo de paradas y las bandas preguntan a la misma fuente y no derivan.
        if (overlay?.trackFrameHolds() == true) {
            KoveLog.add("route", "la carta lleva la track y la última petición fue encuadrarla: la puerta automática no roba la cámara")
            return
        }
        overview()
    }

    /** A place picked from the results / the map goes into the route (last = destination).
     *  Two identical stops **next to each other** are refused: pressing the same result
     *  twice with gloves adds one stop, not a duplicate that doubles the route and sends
     *  the rider back to the same place. */
    internal fun MapPreviewActivity.addToRoute(p: Prediction) {
        val cur = KoveRuntime.route.value
        val next = RouteStore.appendUnique(cur, p)
        if (next === cur) {
            KoveLog.add("map", "waypoint repetido: '${p.primary}' ya es el último, no se añade")
            return
        }
        KoveRuntime.route.value = next
        RouteStore.save(this, next)
        KoveRuntime.nav?.invalidateVariants()
        // A map-dropped pin already has its coordinates; FetchPlace would fail on the
        // synthetic place id, so it is skipped.
        if (p.isManualPin()) {
            KoveLog.add("map", "pin del mapa con coordenadas propias: ${p.primary}")
            return
        }
        KoveRuntime.search?.placeCoord(p.placeId) { lat, lng ->
            RouteStore.save(this, KoveRuntime.route.value)
            runCatching {
                mapRef?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lng), 16f))
            }
        }
        KoveLog.add("map", "waypoint añadido: ${p.primary}")
    }

    /**
     * The Google Maps drop-a-pin: a long press on the map adds that point as a stop.
     * The address comes from the reverse geocoder in the background, so the pin gets
     * a readable name (the rider can rename it in the phone panel later).
     */
    /** Waypoints with known coordinates, in order, as line + numbered pins. */
    internal fun MapPreviewActivity.drawRoute(route: List<Prediction> = KoveRuntime.route.value) {
        val o = overlay ?: return
        val plan = RouteDraw.plan(route, RouteStore.coords.value)
        if (plan.action == RouteDrawAction.CLEAR) {
            o.clear()
            KoveLog.add("map", "la ruta del preview no tiene coordenadas (${route.size} waypoint(s)): el gráfico se limpia")
            return
        }
        o.draw(plan.points, plan.names)
    }
