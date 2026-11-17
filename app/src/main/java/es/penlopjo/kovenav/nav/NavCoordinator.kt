package es.penlopjo.kovenav.nav

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Intent
import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.navigation.AlternateRoutesStrategy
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
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.core.RouteVariants
import es.penlopjo.kovenav.core.RoutingFlags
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

    /**
     * The last destinations navigation was started with, kept so the **same** trip can be
     * re-computed with other knobs (the alternatives sweep, picking a variant). They are
     * the SDK waypoints, not the app route: the route card can change while guiding, and a
     * stale list would compute routes to stops the rider has removed, so the card clears
     * the variant list when the route changes ([invalidateVariants]).
     */
    @Volatile private var lastWaypoints: List<Waypoint> = emptyList()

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
    /** The three knobs, read from the chips the rider has on. */
    private fun currentFlags() = RoutingFlags(
        twoWheeler = KoveState.motoRouting.value,
        avoidHighways = KoveState.avoidHighways.value,
        avoidTolls = KoveState.avoidTolls.value,
    )

    /**
     * The SDK's own answer of this session: `NO_ROUTE_FOUND` on `TWO_WHEELER`. Outside the
     * US the SDK has no two-wheeler routing, which is what a Kove rider gets in Spain, and
     * the field log of the last ride shows the cost of not remembering it: the rider pressed
     * `Moto` three times, three `NO_ROUTE_FOUND` of ≈1 s each, three recomputes as a car,
     * and the `Calcular` sweep asked for two-wheeler routes that can never answer.
     *
     * Once the answer has been read, the mode is not asked again: the chip goes to car and
     * the log says why, so the rider reads a route in the first second instead of a status
     * that is not on the map. It is a session flag, not a setting: on the US ride of the
     * same app it starts false, the moto mode is tried, and the chip stays on.
     */
    @Volatile private var twoWheelerDead = false

    /** The SDK waypoints of a destination list (one press = one stop, in order). */
    private fun waypointsOf(destinations: List<NavDestination>): List<Waypoint> =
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
     * `RoutingOptions` for one set of knobs. Two-wheeler routing for a Kove, car routing
     * when the rider switches the Moto chip off; the avoids are the rider's chips. The
     * choice is logged with the avoids, so a route that reads odd can be understood in
     * the log afterwards.
     *
     * `alternateRoutesStrategy` is the SDK's own word for the alternates: `SHOW_ALL`
     * asks for every route Google Maps can find, drawn as the gray lines next to the
     * route being followed; `SHOW_NONE` is the plain single-route map. The SDK picks the
     * best of them for guidance, and the **stats** of the alternates are not published,
     * which is why this app computes the candidates itself (see [sweepVariants]).
     */
    private fun routingOptions(flags: RoutingFlags, showAll: Boolean): RoutingOptions =
        RoutingOptions()
            .travelMode(if (flags.twoWheeler) RoutingOptions.TravelMode.TWO_WHEELER else RoutingOptions.TravelMode.DRIVING)
            .avoidHighways(flags.avoidHighways)
            .avoidTolls(flags.avoidTolls)
            .avoidFerries(true)
            // The SDK reports the remaining distance at these thresholds, which is what
            // Google Maps uses for the "5 km, then..." voice alerts and the HUD marks.
            .targetDistancesMeters(listOf(5000, 2000, 500))
            .locationTimeoutMs(3000)
            .alternateRoutesStrategy(if (showAll) AlternateRoutesStrategy.SHOW_ALL else AlternateRoutesStrategy.SHOW_NONE)

    fun navigate(destinations: List<NavDestination>, simulate: Boolean, speedKmh: Float) {
        val nav = navigator
        if (nav == null) {
            // The navigator was released when guidance stopped (the SDK's service goes with
            // it): ask for a new one and run this route when it is ready.
            KoveLog.add("nav", "navigator liberado al parar: se vuelve a pedir para esta ruta")
            onNavigatorReady { navigate(destinations, simulate, speedKmh) }
            return
        }
        val waypoints = waypointsOf(destinations)
        if (waypoints.isEmpty()) {
            KoveLog.add("nav", "No valid waypoints")
            return
        }
        // The trip is remembered so `Calcular` and picking a variant re-compute **this**
        // route, and the list of variants is tied to it: a route edit makes the stats of
        // the previous list meaningless, so the card clears it.
        lastWaypoints = waypoints
        KoveState.routeVariants.value = emptyList()
        KoveState.navRunning.value = true
        KoveState.navStatus.value = "Computing route…"
        applyAudioGuidance(nav)
        // The SDK's two-wheeler travel mode is a US feature: outside the US it answers
        // `NO_ROUTE_FOUND` with no explanation, which is what this app gets in Spain.
        // The moto mode is tried first (that is what the rider asked for), and on
        // `NO_ROUTE_FOUND` the same waypoints are routed as a car, so a route appears
        // on the map. The Moto chip flips off on its own, so the rider sees the mode
        // that is actually in use.
        computeRoute(nav, waypoints, simulate, speedKmh, currentFlags(), allowFallback = true)
    }

    /**
     * `Calcular` in the route card / the layers panel: the alternatives of the trip, as a
     * **probe sweep**.
     *
     * The Navigation SDK publishes no list of the routes it found (the public API gives
     * the status of the route it picked and `getCurrentTimeAndDistance` of that one), so
     * an alternative here is the same waypoints re-computed with other knobs. The sweep
     * asks for them one at a time (the SDK answers one `setDestinations` at a time), and
     * each answer is recorded with the km and the minutes the SDK reports. Guidance is
     * **not** started and the TBT state is **not** touched by a probe: the rider's
     * navigation is not interrupted by a list of numbers. At the end the route the rider
     * had on is computed again, so the map shows the route they were riding, not the last
     * probe.
     *
     * [destinations] is the **route card as it is now**, not the last trip routed: a rider
     * who has just inserted a stop mid-ride (`＋` on a gas station) gets the alternatives of
     * the route on screen, and the card is where the list is read. The probes are billable
     * route computations of the same session (Nav SDK bills a navigation session, not each
     * route), so 4 knobs cost 4 computations, no sessions.
     */
    fun sweepVariants(destinations: List<NavDestination>) {
        val nav = navigator ?: run {
            KoveLog.add("ruta", "navigator liberado al parar: se vuelve a pedir para la tanda")
            onNavigatorReady { sweepVariants(destinations) }
            return
        }
        val wps = waypointsOf(destinations)
        if (wps.isEmpty()) {
            KoveLog.add("ruta", "la ruta no tiene waypoints: no hay alternativas que comparar")
            return
        }
        if (KoveState.variantsBusy.value) {
            KoveLog.add("ruta", "la tanda de rutas ya está en curso")
            return
        }
        // The waypoints of the card become the trip the list belongs to, so pressing a row
        // re-computes exactly these stops.
        lastWaypoints = wps
        // A two-wheeler probe in Spain asks for a route the SDK can never give, so once
        // the zone is known the sweep spends its 4 computations on routes that exist.
        val cands = RouteVariants.candidates(currentFlags(), allowTwoWheeler = !twoWheelerDead)
        KoveState.variantsBusy.value = true
        KoveState.routeVariants.value = emptyList()
        KoveLog.add("ruta", "se piden ${cands.size} rutas al mismo destino")
        sweepStep(nav, wps, cands, 0, mutableListOf())
    }

    /** One probe of the sweep, chained on the SDK answer. */
    private fun sweepStep(
        nav: Navigator,
        wps: List<Waypoint>,
        cands: List<RoutingFlags>,
        i: Int,
        acc: MutableList<RouteVariant>,
    ) {
        if (i >= cands.size) {
            KoveState.routeVariants.value = acc.toList()
            KoveState.variantsBusy.value = false
            val ok = acc.count { it.ok }
            KoveLog.add(
                "ruta",
                "${acc.size} rutas pedidas, $ok con ruta: " + acc.joinToString(" | ") { RouteVariants.summary(it) },
            )
            // The map must show the route the rider had on, not the last probe: recompute
            // the rider's own knobs. Only while guiding (the probes never start guidance).
            if (KoveState.navRunning.value) {
                computeRoute(nav, wps, simulate = false, speedKmh = 60f, flags = currentFlags(), allowFallback = false)
            }
            return
        }
        routeProbe(nav, wps, cands[i]) { v ->
            acc.add(v)
            KoveLog.add("ruta", "sonda ${i + 1}/${cands.size}: ${RouteVariants.summary(v)}")
            sweepStep(nav, wps, cands, i + 1, acc)
        }
    }

    /**
     * One `setDestinations` used as a **probe**: it answers with the stats of that route
     * and nothing else. Guidance is not started, `navRunning`/`tbt` are not written, so a
     * sweep does not announce turns, does not move the ETA card and does not mute the
     * rider's guidance. Every SDK call is guarded: the SDK throws from its own state
     * machine (no route, no location), and a probe that is refused is recorded as such.
     */
    private fun routeProbe(nav: Navigator, wps: List<Waypoint>, flags: RoutingFlags, then: (RouteVariant) -> Unit) {
        val future = runCatching { nav.setDestinations(wps, routingOptions(flags, KoveState.showAltRoutes.value)) }
            .onFailure { e -> KoveLog.add("ruta", "sonda rechazada por el SDK: ${e.message}") }
            .getOrNull()
        if (future == null) {
            then(RouteVariant(flags, 0, 0, "rechazado por el SDK"))
            return
        }
        future.setOnResultListener { status ->
            val t = runCatching { nav.getCurrentTimeAndDistance() }
                .onFailure { e -> KoveLog.add("ruta", "tiempo y distancia de la sonda rechazados: ${e.message}") }
                .getOrNull()
            then(RouteVariant(flags, t?.meters?.toInt() ?: 0, t?.seconds?.toInt() ?: 0, "$status"))
        }
    }

    /**
     * A route of the list is picked: the chips move to the knobs that route was computed
     * with, and the same route is computed again as the guided route. The SDK needs the
     * recomputation (the probe only left its stats in the list), so the trip is re-routed
     * with the chosen knobs; guidance keeps running if it was.
     */
    fun applyVariant(v: RouteVariant) {
        val nav = navigator ?: run {
            KoveLog.add("ruta", "navigator liberado al parar: se vuelve a pedir para la variante")
            onNavigatorReady { applyVariant(v) }
            return
        }
        val wps = lastWaypoints
        if (wps.isEmpty()) {
            KoveLog.add("ruta", "sin ruta calculada: la alternativa no se puede aplicar")
            return
        }
        KoveState.motoRouting.value = v.flags.twoWheeler
        KoveState.avoidHighways.value = v.flags.avoidHighways
        KoveState.avoidTolls.value = v.flags.avoidTolls
        KoveState.navRunning.value = true
        KoveState.navStatus.value = "Computing route…"
        applyAudioGuidance(nav)
        KoveLog.add("ruta", "elegida: ${RouteVariants.summary(v)}")
        computeRoute(nav, wps, simulate = false, speedKmh = 60f, flags = v.flags, allowFallback = false)
    }

    /** The route card changed: the stats of the list belong to the old waypoints. */
    fun invalidateVariants() {
        if (KoveState.routeVariants.value.isNotEmpty()) {
            KoveLog.add("ruta", "la ruta cambió: se descarta la lista de alternativas")
        }
        KoveState.routeVariants.value = emptyList()
    }

    /** One `setDestinations` (or simulator) attempt, with the requested travel mode. */
    private fun computeRoute(
        nav: Navigator,
        waypoints: List<Waypoint>,
        simulate: Boolean,
        speedKmh: Float,
        flags: RoutingFlags,
        allowFallback: Boolean,
    ) {
        if (flags.twoWheeler && twoWheelerDead) {
            // The mode is known dead in this zone: the rider pressing `Moto` a second time
            // is not sent through a `NO_ROUTE_FOUND` that will never give a route. The car
            // route is asked directly, the chip moves to what can be ridden, and the log
            // names the reason.
            KoveLog.add(
                "nav",
                "el modo moto no da ruta en esta zona (el SDK sólo lo soporta en EE. UU.), " +
                    "ya lo sabemos: se pide coche directo",
            )
            KoveState.motoRouting.value = false
            computeRoute(nav, waypoints, simulate, speedKmh, flags.copy(twoWheeler = false), allowFallback = false)
            return
        }
        val routingOptions = routingOptions(flags, KoveState.showAltRoutes.value)
        KoveLog.add(
            "nav",
            "routing ${if (flags.twoWheeler) "moto (TWO_WHEELER)" else "coche (DRIVING)"} " +
                "autovías ${if (flags.avoidHighways) "evitadas" else "permitidas"} " +
                "peajes ${if (flags.avoidTolls) "evitados" else "permitidos"} " +
                "alternativas ${if (KoveState.showAltRoutes.value) "pintadas" else "ocultas"}",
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
            } else if (status == Navigator.RouteStatus.NO_ROUTE_FOUND && flags.twoWheeler && allowFallback) {
                twoWheelerDead = true
                KoveLog.add(
                    "nav",
                    "el modo moto no da ruta (el SDK sólo lo soporta en EE. UU.): se reintenta como coche",
                )
                KoveState.motoRouting.value = false
                computeRoute(
                    nav,
                    waypoints,
                    simulate,
                    speedKmh,
                    flags.copy(twoWheeler = false),
                    allowFallback = false,
                )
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
        // The steps service is started by every SDK broadcast of the guidance and **nobody**
        // ever stops it, so after `■` it stays as a started service in the app, alive through
        // the `START_STICKY` restarts. The trip is over: the service goes with it.
        runCatching { app.stopService(Intent(app, StepsDataService::class.java)) }
            .onFailure { e -> KoveLog.add("nav", "stopService(steps) rechazado: ${e.message}") }
        // The SDK's foreground service — the guidance notification the rider sees — is the
        // **navigator's** service, not guidance's: `stopGuidance()` alone leaves it alive for
        // the whole app session. The navigator is released: the SDK stops its service, and
        // the next `Seguir ruta` asks for a new one through `onNavigatorReady`.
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
