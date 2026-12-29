package es.penlopjo.kovenav.nav

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.location.Location
import android.os.Handler
import android.os.Looper
import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.navigation.AlternateRoutesStrategy
import com.google.android.libraries.navigation.AudioGuidanceSettings
import com.google.android.libraries.navigation.NavigationApi
import com.google.android.libraries.navigation.NavigationUpdatesOptions
import com.google.android.libraries.navigation.Navigator
import com.google.android.libraries.navigation.RoutingOptions
import com.google.android.libraries.navigation.RoadSnappedLocationProvider
import com.google.android.libraries.navigation.SpeedAlertSeverity
import com.google.android.libraries.navigation.SimulationOptions
import com.google.android.libraries.navigation.Waypoint
import es.penlopjo.kovenav.BuildConfig
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OsmSimState
import es.penlopjo.kovenav.core.RadarWatch
import es.penlopjo.kovenav.core.RideAlerter
import es.penlopjo.kovenav.core.RouteRecalcUi
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.core.RoutingFlags
import es.penlopjo.kovenav.core.SpeedAlert
import es.penlopjo.kovenav.core.TbtInfo
import es.penlopjo.kovenav.kove.HandlebarKey
import es.penlopjo.kovenav.kove.HandlebarKeyManager
import es.penlopjo.kovenav.kove.KoveProtocol
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * One destination of a route: a Places API (New) place id (address) or raw
 * coordinates.
 */
data class NavDestination(
    val title: String,
    val placeId: String? = null,
    val latLng: LatLng? = null,
)

/**
 * Google Navigation SDK controller: terms, navigator lifecycle, waypoints,
 * guidance, listeners and the 1 Hz turn-by-turn feed sent to the Kove TFT.
 *
 * The Navigation SDK exposes no public maneuver API. Step data (distance to
 * the next step, road name, maneuver) is delivered by the SDK to
 * [StepsDataService], which updates [KoveState.tbt]. The loop here merges it
 * with the navigator's remaining time/distance and sends the Kove NAVI JSON
 * over the control port.
 */
class NavCoordinator(private val app: Application) {

    companion object {
        const val APP_NAME = "KoveNav"
    }

    @Volatile internal var navigator: Navigator? = null

    /** El aviso de velocidad (Todo T2.6): el scope que mantiene vivo el interruptor (un colector
     *  por navegador), el job cancelable al reconfigurar, y la última severidad avisada — un
     *  aviso por escalada; `NONE` reinicia ([SpeedAlert.shouldWarn]). */
    private val speedScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var speedJob: Job? = null

    @Volatile private var lastSpeedSeverity = SpeedAlertSeverity.NONE

    /**
     * The road-snapped location source: once the SDK has a route, the position it
     * reports sits **on the road** (the blue dot of Google Maps, not the raw GPS in a
     * parking or a tree-shaded street). It is what keeps the camera glued to the road
     * at speed, and what the phone map uses as its own position.
     */
    var roadSnapped: RoadSnappedLocationProvider? = null
        private set

    @Volatile var hasRoadSnappedListener = false
        private set
    private val locationHandler = Handler(Looper.getMainLooper())
    private val navigationLocationListener = RoadSnappedLocationProvider.LocationListener { loc ->
        val location = Location(loc)
        locationHandler.post {
            // La carrera simulada manda: si `Simular` está ON, el GPS real no pisa el punto que
            // escribe [es.penlopjo.kovenav.core.OsmSimWatcher] (banco sin moto, campo 2026-12-29).
            if (hasRoadSnappedListener && !KoveState.osmRiding.value && !OsmSimState.running.value) {
                KoveState.position.value = LatLng(location.latitude, location.longitude)
                CameraMirror.navigationLocation(location)
            }
        }
    }

    /** The points the rider has already driven (Google Maps' gray line). */
    fun traveledRoute(): List<LatLng> =
        runCatching { navigator?.traveledRoute.orEmpty() }.getOrDefault(emptyList())

    /**
     * The road the SDK drew for the route it has **just** computed: `Navigator.routeSegments` is a
     * public API (the TBT payload publishes no polyline, and the `Route` object of the SDK is not
     * public), and each segment carries its own `latLngs` — the road, not the straight line between
     * stops. Guarded: the SDK throws `ApiIllegalStateException` when there is no route, and the
     * segments can lag one beat behind the `RouteStatus` answer, so an empty list is a legal answer
     * and the framing falls back to the stops.
     */
    fun routeEnvelopeOf(nav: Navigator? = navigator): List<LatLng> =
        runCatching { nav?.routeSegments?.flatMap { it.latLngs } ?: emptyList() }
            .getOrDefault(emptyList())

    /** Publishes the envelope of the route the SDK just answered, and logs the count: a route that
     *  "never gets framed" reads in the field log as 0 points (segments not ready) or N points. */
    internal fun publishEnvelope(nav: Navigator, reason: String) {
        val pts = routeEnvelopeOf(nav)
        KoveState.routeEnvelope.value = pts
        KoveLog.add("ruta", "envelope de $reason: ${pts.size} punto(s) de los segmentos del SDK")
    }

    /**
     * The Google Maps voice guidance, tuned for a bike: turn-by-turn voice **and** the
     * alerts, normal volume, the haptic buzz (the rider wears gloves and the phone is
     * in a pocket, so the buzz is what gets noticed), and the audio sent to the
     * Bluetooth the rider listens to (helmet comms, the Kove). With the phone switch
     * off the guidance is silent: the visual cards and the Kove HUD (the NAVI JSON)
     * keep running, which is what the rider wants at night in a town.
     */
    fun applyAudioGuidance(nav: Navigator? = navigator) {
        val n = nav ?: return
        val on = KoveState.voiceGuidance.value
        runCatching {
            n.setAudioGuidanceSettings(
                AudioGuidanceSettings.builder()
                    .setGuidanceMode(
                        if (on) {
                            AudioGuidanceSettings.GuidanceMode.VOICE_ALERTS_AND_GUIDANCE
                        } else {
                            AudioGuidanceSettings.GuidanceMode.SILENT
                        },
                    )
                    .setVolumeLevel(AudioGuidanceSettings.VolumeLevel.NORMAL)
                    .setVibrationEnabled(on)
                    .setBluetoothAudioEnabled(on)
                    .build(),
            )
            KoveLog.add("nav", "guía de voz ${if (on) "con voz y vibración" else "silenciosa"}")
        }.onFailure { e -> KoveLog.add("nav", "AudioGuidanceSettings rechazado: ${e.message}") }
    }
    private val navigatorRequested = AtomicBoolean(false)
    /** Blocks that need a Navigator (the map's blue dot + follow camera). */
    private val readyCallbacks = mutableListOf<() -> Unit>()
    private val tbtRunning = AtomicBoolean(false)
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

    /** Voice guidance is muted while mirroring; the bike's A2DP carries sound. */
    @Volatile private var mutedForTft = true

    /**
     * The last destinations navigation was started with, kept so the **same** trip can be
     * re-computed with other knobs (the alternatives sweep, picking a variant). They are
     * the SDK waypoints, not the app route: the route card can change while guiding, and a
     * stale list would compute routes to stops the rider has removed, so the card clears
     * the variant list when the route changes ([invalidateVariants]).
     */
    @Volatile internal var lastWaypoints: List<Waypoint> = emptyList()

    init {
        KoveRuntime.nav = this
        KoveRuntime.tbtSender = { sendTbtNow() }
        HandlebarKeyManager.addListener { key ->
            // ENTER toggles the voice guidance: the bike's A2DP carries the voice, and
            // the rider can silence it from the handlebar without touching the phone.
            if (key == HandlebarKey.ENTER) toggleGuidanceMute()
        }
    }

    /** Shows Google's navigation terms dialog if needed, then loads the navigator. */
    fun ensureTerms(activity: Activity) {
        if (NavigationApi.areTermsAccepted(app)) {
            KoveLog.add("nav", "Terms already accepted")
            requestNavigator()
            return
        }
        NavigationApi.showTermsAndConditionsDialog(activity, APP_NAME) { accepted ->
            KoveLog.add("nav", "Terms dialog result: accepted=$accepted")
            if (accepted) requestNavigator()
        }
    }

    /**
     * Runs [block] once a Navigator exists (immediately if it already does), asking
     * for terms when they are not accepted. `followMyLocation` throws
     * `ApiIllegalStateException: Navigator must be initialized to follow location`
     * when called before the navigator is built, so the map config must go through
     * here.
     */
    fun onNavigatorReady(block: () -> Unit) {
        navigator?.let {
            runCatching(block).onFailure { e ->
                KoveLog.add("nav", "navigator callback failed: ${e.message}")
            }
            return
        }
        synchronized(readyCallbacks) { readyCallbacks.add(block) }
        if (NavigationApi.areTermsAccepted(app)) {
            KoveLog.add("nav", "Navigator requested by the map")
            requestNavigator()
        } else {
            KoveLog.add("nav", "Terms not accepted: navigator not requested")
        }
    }

    private fun requestNavigator() {
        if (!navigatorRequested.compareAndSet(false, true)) return
        NavigationApi.getNavigator(
            app,
            object : NavigationApi.NavigatorListener {
                override fun onNavigatorReady(nav: Navigator) {
                    KoveLog.add("nav", "Navigator ready (SDK ${NavigationApi.getNavSDKVersion()})")
                    navigator = nav
                    KoveState.navStatus.value = "Navigator ready"
                    //terms aceptados de sobra: el navigator no llega listo sin ellos (pedida del rider
                    //2026-12-26: fuera el botón que ya no tiene objeto).
                    KoveState.sdkReady.value = true
                    configure(nav)
                    val pending = synchronized(readyCallbacks) {
                        readyCallbacks.toList().also { readyCallbacks.clear() }
                    }
                    pending.forEach { b ->
                        runCatching(b).onFailure { e ->
                            KoveLog.add("nav", "navigator callback failed: ${e.message}")
                        }
                    }
                }

                override fun onError(errorCode: Int) {
                    KoveLog.add("nav", "getNavigator error code=$errorCode")
                    KoveState.navStatus.value = "Navigator error $errorCode"
                    navigatorRequested.set(false)
                }
            },
        )
    }

    private fun configure(nav: Navigator) {
        // The road-snapped position is shared: it goes into [KoveState.position] once, so
        // the radar watch measures distance **along the road** the rider runs, not as the
        // crow flies (a radar on a parallel service road is not 200 m away). Each SDK call
        // is guarded: the SDK throws `ApiIllegalStateException` without a route.
        val provider = runCatching { NavigationApi.getRoadSnappedLocationProvider(app) }
            .onFailure { e -> KoveLog.add("nav", "proveedor road-snapped rechazado: ${e.message}") }
            .getOrNull()
        roadSnapped = provider
        if (provider == null) {
            KoveLog.add("nav", "sin proveedor road-snapped: la cámara de la TFT usará GPS")
        } else {
            runCatching { provider.addLocationListener(navigationLocationListener) }
                .onSuccess {
                    hasRoadSnappedListener = true
                    KoveLog.add("nav", "el servicio escucha la posición road-snapped para la TFT")
                }
                .onFailure { e ->
                    KoveLog.add("nav", "addLocationListener(road-snapped) rechazado: ${e.message} · la TFT usará GPS")
                }
        }
        nav.addArrivalListener { event ->
            KoveLog.add(
                "nav",
                "Arrived: ${event.waypoint.title}" + if (event.isFinalDestination) " (final)" else "",
            )
            if (!event.isFinalDestination) {
                val next = nav.continueToNextDestination()
                KoveLog.add("nav", "Continuing to ${next?.title}")
            }
        }
        nav.addRouteChangedListener {
            val dec = RouteRecalcUi.decide(
                "el SDK ha cambiado la ruta",
                guiding = KoveState.navRunning.value,
                cardOpen = KoveState.routeCardOpen.value,
                routesOpen = KoveState.routesOpen.value,
            )
            KoveLog.add("ruta", dec.log)
            if (dec.hideCard) {
                KoveState.routeCardOpen.value = false
                KoveState.routesOpen.value = false
            }
            if (dec.publishEnvelope) publishEnvelope(nav, "ruta recalculada")
        }
        nav.addReroutingListener {
            val dec = RouteRecalcUi.decide(
                "el SDK recalcula sin que el rider lo pida",
                guiding = KoveState.navRunning.value,
                cardOpen = KoveState.routeCardOpen.value,
                routesOpen = KoveState.routesOpen.value,
            )
            KoveLog.add("ruta", dec.log)
            if (dec.hideCard) {
                KoveState.routeCardOpen.value = false
                KoveState.routesOpen.value = false
            }
        }
        nav.addRemainingTimeOrDistanceChangedListener(100, 300) {
            val t = nav.getCurrentTimeAndDistance()
            KoveState.tbt.update { previous ->
                previous.copy(
                    remainingMeters = t?.meters?.toInt() ?: -1,
                    remainingSeconds = t?.seconds?.toInt() ?: -1,
                )
            }
        }
        nav.addNavigationSessionListener {
            KoveLog.add("nav", "New navigation session")
            KoveLog.add(
                "ruta",
                "sesión nueva: la línea de ruta se pinta sobre la carretera de esta sesión, la carta sigue cerrada",
            )
        }
        nav.setTaskRemovedBehavior(Navigator.TaskRemovedBehavior.QUIT_SERVICE)
        // El aviso de velocidad (Todo T2.6): el interruptor manda sobre los umbrales (`null`
        // apaga los avisos del SDK); el listener sólo avisa en escalada (la regla vive en
        // `SpeedAlert`). Sólo con guía del SDK; con caminos legales el ajuste lo dice.
        nav.setSpeedingListener { percentage, severity -> onSpeedingUpdate(percentage, severity) }
        speedJob?.cancel()
        speedJob = speedScope.launch {
            KoveState.speedAlertEnabled.collect { on ->
                nav.setSpeedAlertOptions(if (on) SpeedAlert.options() else null)
            }
        }
        applyAudioSettings(nav)
        try {
            val registered = nav.registerServiceForNavUpdates(
                app.packageName,
                StepsDataService::class.java.name,
                NavigationUpdatesOptions.builder()
                    .setNumNextStepsToPreview(3)
                    // The phone and TFT use the SDK arrow; the Kove NAVI JSON uses guessed ids.
                    .setGeneratedStepImagesType(NavigationUpdatesOptions.GeneratedStepImagesType.BITMAP)
                    .setDisplayMetrics(app.resources.displayMetrics)
                    .build(),
            )
            KoveLog.add("steps", if (registered) "servicio de maniobras registrado" else "el SDK no registró el servicio de maniobras")
        } catch (e: SecurityException) {
            KoveLog.add("steps", "registro del servicio de maniobras rechazado: ${e.message}")
        }
    }

    /** El callback de velocidad (Todo T2.6): interruptor apagado → nada; `NONE` → reinicia (el
     *  exceso terminó o el límite es desconocido); escalada → voz + buecer + una línea de log
     *  (norma dura 5). El porcentaje que manda el SDK es el de **por encima del límite** (-1 =
     *  límite o velocidad desconocidos, sin número en el log). */
    private fun onSpeedingUpdate(percentage: Float, severity: SpeedAlertSeverity) {
        if (!KoveState.speedAlertEnabled.value) return
        if (severity == SpeedAlertSeverity.NONE) {
            lastSpeedSeverity = SpeedAlertSeverity.NONE
            return
        }
        if (!SpeedAlert.shouldWarn(severity, lastSpeedSeverity)) return
        lastSpeedSeverity = severity
        val pct = if (percentage >= 0f) " al ${percentage.toInt()}% por encima del límite" else ""
        if (RideAlerter.speak(SpeedAlert.voice(severity), "velocidad:${severity.name}")) {
            RideAlerter.buzz()
            KoveLog.add("velocidad", "exceso de velocidad ${SpeedAlert.word(severity)}$pct")
        }
    }

    private fun applyAudioSettings(nav: Navigator) {
        nav.setAudioGuidanceSettings(
            AudioGuidanceSettings.builder()
                .setGuidanceMode(
                    if (mutedForTft) AudioGuidanceSettings.GuidanceMode.SILENT
                    else AudioGuidanceSettings.GuidanceMode.VOICE_ALERTS_AND_GUIDANCE,
                )
                .setBluetoothAudioEnabled(true)
                .build(),
        )
    }

    fun toggleGuidanceMute() {
        mutedForTft = !mutedForTft
        navigator?.let { applyAudioSettings(it) }
        KoveLog.add("nav", "Guidance " + if (mutedForTft) "muted" else "unmuted")
    }

    /**
     * Starts navigation (driving). Guidance begins once the route is computed.
     * [simulate] runs the SDK simulator so the ride can be tested off the bike.
     */
    /** The two avoids of the route type the rider chose in the Ajustes form (see [RouteType]). */
    internal fun currentFlags() = KoveState.routeType.value.flags

    /** The SDK waypoints of a destination list (one press = one stop, in order). */
    internal fun waypointsOf(destinations: List<NavDestination>): List<Waypoint> =
        destinations.mapNotNull { d ->
            try {
                // `setPreferSameSideOfRoad`: the SDK picks the stop on the side of the
                // road the rider is approaching from. A Places pin usually sits on the
                // opposite side of the road, and without this the route sends the bike
                // to a U-turn (on a autovía that is the dangerous kind of turn).
                val b = Waypoint.Builder().setTitle(d.title).setPreferSameSideOfRoad(true)
                if (d.placeId != null) b.setPlaceIdString(d.placeId)
                if (d.latLng != null) b.setLatLng(d.latLng.latitude, d.latLng.longitude)
                b.build()
            } catch (e: Exception) {
                KoveLog.add("nav", "Waypoint rejected '${d.title}': ${e.message}")
                null
            }
        }

    /**
     * `RoutingOptions` for one route type: the two avoids of [RouteType], always `DRIVING`.
     * The two-wheeler travel mode is not asked: `TWO_WHEELER` answers `NO_ROUTE_FOUND` outside
     * the US, and this app rides in Spain, so the travel-mode knob is retired (see [RouteType]).
     * The choice is logged with the avoids, so a route that reads odd can be understood in the
     * log afterwards.
     *
     * `alternateRoutesStrategy` is the SDK's own word for the alternates: `SHOW_ALL` asks for
     * every route Google Maps can find, drawn as the gray lines next to the route being
     * followed; `SHOW_NONE` is the plain single-route map. The SDK picks the best of them for
     * guidance, and the **stats** of the alternates are not published, which is why this app
     * computes the candidates itself (see [sweepVariants]).
     */
    internal fun routingOptions(flags: RoutingFlags, showAll: Boolean): RoutingOptions =
        RoutingOptions()
            .travelMode(RoutingOptions.TravelMode.DRIVING)
            .avoidHighways(flags.avoidHighways)
            .avoidTolls(flags.avoidTolls)
            .avoidFerries(true)
            // The SDK reports the remaining distance at these thresholds, which is what
            // Google Maps uses for the "5 km, then..." voice alerts and the HUD marks.
            .targetDistancesMeters(listOf(5000, 2000, 500))
            .locationTimeoutMs(3000)
            .alternateRoutesStrategy(if (showAll) AlternateRoutesStrategy.SHOW_ALL else AlternateRoutesStrategy.SHOW_NONE)

    fun stopNavigation() {
        KoveState.navRunning.value = false
        KoveState.navStatus.value = "Stopped"
        KoveState.tbt.value = TbtInfo()
        tbtRunning.set(false)
        // La guía del router se para aquí: el router no es el SDK, así que `stopGuidance`
        // no lo toca, y la tarjeta del router no debe quedar viva después de `■`.
        OsmNav.stop()
        // Each SDK call is guarded: the SDK throws ApiIllegalStateException from its
        // own state machine, and a crash on the bike means no log and a dead app.
        runCatching { navigator?.stopGuidance() }
            .onFailure { e -> KoveLog.add("nav", "stopGuidance rechazado: ${e.message}") }
        // Sonda: el SDK dice si la guía sigue corriendo tras parar (el servicio foreground
        // del SDK pertenece al navigator; si la guía sigue, la notificación no se va).
        runCatching {
            KoveLog.add("nav", "sonda isGuidanceRunning=${navigator?.isGuidanceRunning}")
        }
        runCatching { navigator?.clearDestinations() }
            .onFailure { e -> KoveLog.add("nav", "clearDestinations rechazado: ${e.message}") }
        // The snapped position has to be released: a stale route keeps the snapped
        // point glued to the road of the trip that just ended.
        runCatching { roadSnapped?.resetFreeNav() }
            .onFailure { e -> KoveLog.add("nav", "resetFreeNav rechazado: ${e.message}") }
        hasRoadSnappedListener = false
        runCatching { roadSnapped?.removeLocationListener(navigationLocationListener) }
            .onFailure { e -> KoveLog.add("nav", "removeLocationListener(road-snapped) rechazado: ${e.message}") }
        roadSnapped = null
        // The SDK binds this service: unregister it before releasing the navigator.
        runCatching { navigator?.unregisterServiceForNavUpdates() }
            .onSuccess { removed ->
                if (removed == false) KoveLog.add("steps", "el SDK no retiró el servicio de maniobras")
            }
            .onFailure { e -> KoveLog.add("steps", "no se pudo retirar el servicio de maniobras: ${e.message}") }
        // The SDK's foreground service — the guidance notification the rider sees — is the
        // **navigator's** service, not guidance's: `stopGuidance()` alone leaves it alive for
        // the whole app session. The navigator is released: the SDK stops its service, and
        // the next `Seguir` asks for a new one through `onNavigatorReady`.
        navigator = null
        navigatorRequested.set(false)
        // The SDK's `NavigationService` is declared in the app's merged manifest (the SDK
        // ships inside the APK), so `stopService` reaches it: with the navigator released,
        // the service and its foreground notification go with the trip that just ended.
        runCatching {
            app.stopService(
                Intent().apply {
                    component = ComponentName(
                        app.packageName,
                        "com.google.android.libraries.geo.navcore.service.base.NavigationService",
                    )
                },
            )
        }.onFailure { e -> KoveLog.add("nav", "stopService(NavigationService) rechazado: ${e.message}") }
        KoveState.traveledRoute.value = emptyList()
        // The trip is over: the variants belong to these destinations, and the next route
        // is a different trip, so the list and the remembered waypoints go with it.
        lastWaypoints = emptyList()
        KoveState.routeVariants.value = emptyList()
        KoveState.routeEnvelope.value = emptyList()
        KoveLog.add("nav", "Navigation stopped")
    }

    /** Off-road testing: pretend the rider is at [latLng]. */
    fun setSimulatedOrigin(latLng: LatLng?) {
        val simulator = navigator?.simulator ?: return
        if (latLng == null) simulator.unsetUserLocation() else simulator.setUserLocation(latLng)
        KoveLog.add("nav", "Simulated origin: $latLng")
    }

    internal fun startTbtLoop() {
        if (!tbtRunning.compareAndSet(false, true)) return
        scheduler.scheduleAtFixedRate({ sendTbtNow() }, 0, 1000, TimeUnit.MILLISECONDS)
    }

    /**
     * `Seguir` with the router guide (P6). The SDK is not touched: the road is one Google
     * has not computed, so `setDestinations` has nothing to guide, and the only thing the ride
     * needs is the 1 Hz beat, which is the same loop that feeds the Kove card, the radar and
     * `OsmNav.tick`. `navRunning` is the flag that keeps the beat alive, so the rider sees
     * `Guía router` in the status and `■` stops the ride.
     */
    fun startOsmRide() {
        KoveState.navRunning.value = true
        KoveState.navStatus.value = "Guía router"
        KoveLog.add("guia-osm", "el latido de 1 Hz arranca sin SDK (el router no es un navigator)")
        startTbtLoop()
    }

    private fun sendTbtNow() {
        if (!KoveState.navRunning.value) return
        // The radar watch rides on the same 1 Hz beat as the HUD feed: the position is
        // projected on the route, and the bands 1000/500/200 m are checked once a second,
        // which is the rate a Kove covers 500 m at (50 km/h ≈ 4,6 s).
        RadarWatch.tick(KoveState.position.value)
        // La guía del router (P6) vive en el mismo latido: con la carretera que el router
        // publicó, el GPS de 1 Hz escribe la tarjeta (`KoveState.tbt`), la proyección
        // (`KoveState.osmGuidance`, el rumbo de la cámara) y las bandas de voz. Un solo tick
        // para la Kove, el HUD y la voz, así que la frase del SDK no se corta.
        KoveState.position.value?.let { OsmNav.tick(it.latitude, it.longitude) }
        val tcp = KoveRuntime.tcp ?: return
        if (!tcp.isVideoConnected()) return
        val t = KoveState.tbt.value
        // El icono Kove (1 izq / 2 der / 3-4 suave / 7 rotonda / 8 recto / 11 llegar). Con guía
        // del router el icono es el del paso del router (`OsmGuide.icon`), porque `maneuver` es
        // -1: una carretera que Google no calculó no tiene maniobra del SDK.
        val icon = if (KoveState.osmRiding.value) KoveState.osmGuidance.value?.icon ?: 0
        else KoveProtocol.koveIcon(t.maneuver)
        tcp.sendControlJson(
            KoveProtocol.tbtJson(
                icon = icon,
                road = t.road,
                distanceToStepMeters = t.distanceToStepMeters,
                remainingMeters = t.remainingMeters,
                remainingSeconds = t.remainingSeconds,
                totalMeters = t.totalMeters,
            ),
        )
    }
}
