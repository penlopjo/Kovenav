package es.penlopjo.kovenav.nav

import android.app.Activity
import android.app.Application
import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.navigation.AudioGuidanceSettings
import com.google.android.libraries.navigation.NavigationApi
import com.google.android.libraries.navigation.NavigationUpdatesOptions
import com.google.android.libraries.navigation.Navigator
import com.google.android.libraries.navigation.RoutingOptions
import com.google.android.libraries.navigation.SimulationOptions
import com.google.android.libraries.navigation.Waypoint
import es.penlopjo.kovenav.BuildConfig
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RadarWatch
import es.penlopjo.kovenav.core.TbtInfo
import es.penlopjo.kovenav.kove.HandlebarKey
import es.penlopjo.kovenav.kove.HandlebarKeyManager
import es.penlopjo.kovenav.kove.KoveProtocol
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
        const val STEPS_SERVICE = "es.penlopjo.kovenav/.nav.StepsDataService"
        const val STEPS_CHANNEL = "kovenav-steps"
    }

    @Volatile private var navigator: Navigator? = null

    /**
     * The road-snapped location source: once the SDK has a route, the position it
     * reports sits **on the road** (the blue dot of Google Maps, not the raw GPS in a
     * parking or a tree-shaded street). It is what keeps the camera glued to the road
     * at speed, and what the phone map uses as its own position.
     */
    val roadSnapped = runCatching { NavigationApi.getRoadSnappedLocationProvider(app) }
        .onFailure { e -> KoveLog.add("nav", "proveedor road-snapped rechazado: ${e.message}") }
        .getOrNull()

    /** The points the rider has already driven (Google Maps' gray line). */
    fun traveledRoute(): List<LatLng> =
        runCatching { navigator?.traveledRoute.orEmpty() }.getOrDefault(emptyList())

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
        runCatching {
            roadSnapped?.addLocationListener { loc ->
                KoveState.position.value = LatLng(loc.latitude, loc.longitude)
            }
        }.onFailure { e -> KoveLog.add("nav", "addLocationListener(road-snapped) rechazado: ${e.message}") }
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
        nav.addRouteChangedListener { KoveLog.add("nav", "Route changed") }
        nav.addReroutingListener { KoveLog.add("nav", "Off route: rerouting") }
        nav.addRemainingTimeOrDistanceChangedListener(100, 300) {
            val t = nav.getCurrentTimeAndDistance()
            KoveState.tbt.value = KoveState.tbt.value.copy(
                remainingMeters = t?.meters?.toInt() ?: 0,
                remainingSeconds = t?.seconds?.toInt() ?: 0,
            )
        }
        nav.addNavigationSessionListener { KoveLog.add("nav", "New navigation session") }
        nav.setTaskRemovedBehavior(Navigator.TaskRemovedBehavior.QUIT_SERVICE)
        nav.setSpeedAlertOptions(null)
        applyAudioSettings(nav)
        nav.registerServiceForNavUpdates(
            STEPS_SERVICE,
            STEPS_CHANNEL,
            NavigationUpdatesOptions.builder()
                .setNumNextStepsToPreview(3)
                // The SDK renders the turn arrows itself (the Google Maps icons) and
                // sends them as bitmaps, so the phone turn card shows Google's own
                // arrow. The Kove HUD icon table is not published, so the bitmaps are
                // for the phone UI; the Kove NAVI JSON keeps sending the guessed ids.
                .setGeneratedStepImagesType(NavigationUpdatesOptions.GeneratedStepImagesType.BITMAP)
                .setDisplayMetrics(app.resources.displayMetrics)
                .build(),
        )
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
    fun navigate(destinations: List<NavDestination>, simulate: Boolean, speedKmh: Float) {
        val nav = navigator
        if (nav == null) {
            KoveLog.add("nav", "Navigator not ready")
            return
        }
        val waypoints = destinations.mapNotNull { d ->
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
        if (waypoints.isEmpty()) {
            KoveLog.add("nav", "No valid waypoints")
            return
        }
        KoveState.navRunning.value = true
        KoveState.navStatus.value = "Computing route…"
        applyAudioGuidance(nav)
        // The SDK's two-wheeler travel mode is a US feature: outside the US it answers
        // `NO_ROUTE_FOUND` with no explanation, which is what this app gets in Spain.
        // The moto mode is tried first (that is what the rider asked for), and on
        // `NO_ROUTE_FOUND` the same waypoints are routed as a car, so a route appears
        // on the map. The Moto chip flips off on its own, so the rider sees the mode
        // that is actually in use.
        computeRoute(nav, waypoints, simulate, speedKmh, KoveState.motoRouting.value, allowFallback = true)
    }

    /** One `setDestinations` (or simulator) attempt, with the requested travel mode. */
    private fun computeRoute(
        nav: Navigator,
        waypoints: List<Waypoint>,
        simulate: Boolean,
        speedKmh: Float,
        twoWheeler: Boolean,
        allowFallback: Boolean,
    ) {
        val routingOptions = RoutingOptions()
            // Two-wheeler routing for a Kove, car routing when the rider switches the
            // Moto chip off. The choice is logged with the avoids, so a route that
            // reads odd can be understood in the log afterwards.
            .travelMode(if (twoWheeler) RoutingOptions.TravelMode.TWO_WHEELER else RoutingOptions.TravelMode.DRIVING)
            .avoidHighways(KoveState.avoidHighways.value)
            .avoidTolls(KoveState.avoidTolls.value)
            .avoidFerries(true)
            // The SDK reports the remaining distance at these thresholds, which is what
            // Google Maps uses for the "5 km, then..." voice alerts and the HUD marks.
            .targetDistancesMeters(listOf(5000, 2000, 500))
            .locationTimeoutMs(3000)
        KoveLog.add(
            "nav",
            "routing ${if (twoWheeler) "moto (TWO_WHEELER)" else "coche (DRIVING)"} " +
                "autovías ${if (KoveState.avoidHighways.value) "evitadas" else "permitidas"} " +
                "peajes ${if (KoveState.avoidTolls.value) "evitados" else "permitidos"}",
        )
        val future = if (simulate) {
            nav.simulator.simulateLocationsAlongNewRoute(
                waypoints,
                routingOptions,
                SimulationOptions().speedMultiplier(speedKmh / 40f),
            )
        } else {
            nav.setDestinations(waypoints, routingOptions)
        }
        // `ListenableResultFuture` is a `java.util.concurrent.Future`, not a GMS `Task`,
        // so the SDK's own refusals (`ApiIllegalStateException`, a place id it cannot
        // read) never reach this callback: only the route status does. The status is
        // logged verbatim, so "the route never appears" is readable in the log.
        future.setOnResultListener { status ->
            KoveLog.add("nav", "Route status: $status")
            if (status == Navigator.RouteStatus.OK) {
                if (!nav.isGuidanceRunning) nav.startGuidance()
                val t = nav.getCurrentTimeAndDistance()
                val meters = t?.meters?.toInt() ?: 0
                KoveState.tbt.value = KoveState.tbt.value.copy(
                    totalMeters = meters,
                    remainingMeters = meters,
                    remainingSeconds = t?.seconds?.toInt() ?: 0,
                )
                KoveState.navStatus.value = "Guiding · ${waypoints.size} stop(s)"
                startTbtLoop()
            } else if (status == Navigator.RouteStatus.NO_ROUTE_FOUND && twoWheeler && allowFallback) {
                KoveLog.add(
                    "nav",
                    "el modo moto no da ruta (el SDK sólo lo soporta en EE. UU.): se reintenta como coche",
                )
                KoveState.motoRouting.value = false
                computeRoute(nav, waypoints, simulate, speedKmh, false, allowFallback = false)
            } else {
                KoveState.navStatus.value = "Route failed: $status"
                KoveState.navRunning.value = false
            }
        }
    }

    fun stopNavigation() {
        KoveState.navRunning.value = false
        KoveState.navStatus.value = "Stopped"
        KoveState.tbt.value = TbtInfo()
        tbtRunning.set(false)
        // Each SDK call is guarded: the SDK throws ApiIllegalStateException from its
        // own state machine, and a crash on the bike means no log and a dead app.
        runCatching { navigator?.stopGuidance() }
            .onFailure { e -> KoveLog.add("nav", "stopGuidance rechazado: ${e.message}") }
        runCatching { navigator?.clearDestinations() }
            .onFailure { e -> KoveLog.add("nav", "clearDestinations rechazado: ${e.message}") }
        // The snapped position has to be released: a stale route keeps the snapped
        // point glued to the road of the trip that just ended.
        runCatching { roadSnapped?.resetFreeNav() }
            .onFailure { e -> KoveLog.add("nav", "resetFreeNav rechazado: ${e.message}") }
        KoveState.traveledRoute.value = emptyList()
        KoveLog.add("nav", "Navigation stopped")
    }

    /** Off-road testing: pretend the rider is at [latLng]. */
    fun setSimulatedOrigin(latLng: LatLng?) {
        val simulator = navigator?.simulator ?: return
        if (latLng == null) simulator.unsetUserLocation() else simulator.setUserLocation(latLng)
        KoveLog.add("nav", "Simulated origin: $latLng")
    }

    private fun startTbtLoop() {
        if (!tbtRunning.compareAndSet(false, true)) return
        scheduler.scheduleAtFixedRate({ sendTbtNow() }, 0, 1000, TimeUnit.MILLISECONDS)
    }

    private fun sendTbtNow() {
        if (!KoveState.navRunning.value) return
        // The radar watch rides on the same 1 Hz beat as the HUD feed: the position is
        // projected on the route, and the bands 1000/500/200 m are checked once a second,
        // which is the rate a Kove covers 500 m at (50 km/h ≈ 4,6 s).
        RadarWatch.tick(KoveState.position.value)
        val tcp = KoveRuntime.tcp ?: return
        if (!tcp.isVideoConnected()) return
        val t = KoveState.tbt.value
        tcp.sendControlJson(
            KoveProtocol.tbtJson(
                icon = KoveProtocol.koveIcon(t.maneuver),
                road = t.road,
                distanceToStepMeters = t.distanceToStepMeters,
                remainingMeters = t.remainingMeters,
                remainingSeconds = t.remainingSeconds,
                totalMeters = t.totalMeters,
            ),
        )
    }
}
