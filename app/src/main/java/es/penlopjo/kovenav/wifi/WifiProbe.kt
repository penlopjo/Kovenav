package es.penlopjo.kovenav.wifi

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.kove.NetworkBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * One WiFi network visible to the phone: the one we are joined to (with our own IP
 * and gateway on it) plus the access points the system reports.
 */
data class WifiNetwork(
    val ssid: String,
    val bssid: String = "",
    val security: String = "—",
    val frequencyMhz: Int = 0,
    val rssi: Int = 0,
    val phoneIp: String = "",
    val gateway: String = "",
    val connected: Boolean = false,
) {
    val band: String = when {
        frequencyMhz in 2401..2490 -> "2.4 GHz"
        frequencyMhz in 4900..5950 -> "5 GHz"
        frequencyMhz in 5951..7125 -> "6 GHz"
        else -> ""
    }

    /**
     * The Kove 800X creates its hotspot with the TBox BLE name (e.g. `CQKY_123456789`),
     * so those names identify the bike's network in the list.
     */
    val bikeHotspot: Boolean =
        ssid.startsWith("CQKY", ignoreCase = true) || ssid.startsWith("KOVE", ignoreCase = true)

    /** Signal words shown to the user. */
    val signal: String = when {
        rssi >= -50 -> "excelente"
        rssi >= -60 -> "buena"
        rssi >= -70 -> "justa"
        rssi < -70 -> "débil"
        else -> "—"
    }
}

/**
 * Finds the bike's hotspot for the user. Android (10+) forbids apps from starting
 * WiFi scans and from joining a network, so the honest, friendly flow is:
 * the app reads the current connection + the cached scan results, shows them,
 * opens the system WiFi panel so the rider joins `CQKY_…`, and auto-refreshes
 * (NetworkCallback + scan broadcast + polling) so the SSID fills itself once the
 * phone is on the hotspot.
 */
object WifiProbe {

    private val _networks = MutableStateFlow<List<WifiNetwork>>(emptyList())
    val networks: StateFlow<List<WifiNetwork>> = _networks

    private val _status = MutableStateFlow("Sin escanear. Pulsa «Localizar WiFi».")
    val status: StateFlow<String> = _status

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    private val _wifiOn = MutableStateFlow(true)
    val wifiOn: StateFlow<Boolean> = _wifiOn

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lastAuto = AtomicLong(0L)
    private var monitoring = false
    private var pollJob: Job? = null
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var receiver: BroadcastReceiver? = null

    /** The first network that looks like the bike's hotspot, if any. */
    val bikeHotspot: WifiNetwork? get() = _networks.value.firstOrNull { it.bikeHotspot }
    val connectedNetwork: WifiNetwork? get() = _networks.value.firstOrNull { it.connected }

    /** Inside the bike hotspot: the TFT can reach the phone's ports. */
    val insideBikeHotspot: Boolean get() = _networks.value.any { it.connected && it.bikeHotspot }

    // ---------------- La red guardada y la conexión armada ----------------

    /** Keys are the ones MainActivity stores (`ble_mac`, `hotspot_ssid`). */
    private const val KEY_SSID = "hotspot_ssid"
    private const val KEY_MAC = "ble_mac"

    /** How long the arm waits for Android to join the saved hotspot before saying it failed. */
    private const val ARM_TIMEOUT_MS = 25_000L

    /**
     * The bike WiFi **saved in the phone** (the app's own record, key `hotspot_ssid`).
     * The pref is filled the first time the phone joins `CQKY_…`, and that is exactly the
     * moment the system gets the password, so afterwards Android joins the hotspot by
     * itself as soon as it is in range: a saved network does not need the WiFi picker.
     * The app cannot read the system's configured networks (device-owner API), so this
     * pref is the **one** knowledge of "guardada".
     */
    private val _savedSsid = MutableStateFlow("")
    val savedSsid: StateFlow<String> = _savedSsid

    fun savedBikeSsid(context: Context): String =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
            .getString(KEY_SSID, "").orEmpty()

    /** Startup restore: the saved SSID goes into the Flow without a log line (reading prefs
     *  is not a rider door). The app dies in the pocket, and «está guardada» has to answer the
     *  same after the kill. */
    fun loadSavedSsid(context: Context) {
        val s = savedBikeSsid(context)
        if (_savedSsid.value != s) _savedSsid.value = s
    }

    /** The **one** door that writes the bike SSID: prefs, the Flow and the log line. */
    fun saveBikeSsid(context: Context, ssid: String) {
        val s = ssid.trim()
        if (s.isEmpty()) return
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
            .edit().putString(KEY_SSID, s).apply()
        KoveState.ssid.value = s
        if (_savedSsid.value != s) {
            _savedSsid.value = s
            KoveLog.add("wifi", "WiFi de la moto guardado: $s (el teléfono la tiene registrada, se une solo)")
        }
    }

    /**
     * What a press of «Conectar moto» does, written **once** in core (not in a Compose
     * layout): the phone UI and the painted panel read the same rule.
     *
     * - `MIRROR`: we are inside the bike hotspot, so the only thing left is the capture
     *   consent and the service.
     * - `JOIN_SAVED`: the network is **saved** in the phone and **in range**, so the app
     *   **selects it itself** (`selectSavedBike`) and the press **must not** open the WiFi
     *   picker: the rider has already joined this network once, and the picker asks for a
     *   password the phone already has.
     * - `NOT_IN_RANGE`: saved but not seen in the scan, so the app **cannot** switch: dropping
     *   the current WiFi with nothing to join leaves the phone offline. The rider switches the
     *   TBox on and presses again; Ajustes WiFi is the last door.
     * - `PICK_NETWORK`: nothing saved for this SSID, so the rider has to pick the hotspot
     *   and type the password — the first time, and only the first time.
     *
     * [scan] is the state of the scan cache (`WifiProbe.networks`): the app only picks a network
     * it can see, and only the **saved** one, not "the first that starts with CQKY".
     *
     * `UNKNOWN` is the cache the phone of this rider gives most of the time: `El sistema no deja
     * escanear desde la app` on the Xiaomi with Android 16, so the cache is **empty**. Empty is not
     * "the bike is out of range": the app cannot see anything, so the gate cannot be closed and the
     * saved network has to be asked. Closing the gate on an empty cache was the bug that left the
     * rider outside the bike with `la WiFi guardada … no está al alcance` while the bike was on.
     */
    enum class ConnectStep { MIRROR, JOIN_SAVED, NOT_IN_RANGE, PICK_NETWORK }

    /**
     * The scan cache has three states, and only one of them closes the door of the app:
     * `SEEN` (the bike network is in the cache), `NOT_SEEN` (the cache has data and the bike is
     * **not** in it — the bike is off, this is the gate that keeps the phone online) and `UNKNOWN`
     * (the cache is empty: the system blocked the scan of the app, so nothing can be said).
     */
    enum class ScanState { SEEN, NOT_SEEN, UNKNOWN }

    /** The scan state of one SSID in the scan cache, read by the connect door. */
    fun scanStateOf(ssid: String, scanList: List<WifiNetwork>): ScanState {
        val s = ssid.trim()
        return when {
            scanList.isEmpty() -> ScanState.UNKNOWN
            scanList.any { it.ssid.equals(s, ignoreCase = true) } -> ScanState.SEEN
            else -> ScanState.NOT_SEEN
        }
    }

    fun connectStepOf(
        joinedBikeSsid: String,
        savedSsid: String,
        wantedSsid: String,
        scan: ScanState = ScanState.SEEN,
    ): ConnectStep {
        val joined = joinedBikeSsid.trim()
        val saved = savedSsid.trim()
        val wanted = wantedSsid.trim().ifEmpty { saved }
        return when {
            joined.isNotEmpty() -> ConnectStep.MIRROR
            wanted.isEmpty() -> ConnectStep.PICK_NETWORK
            wanted != saved -> ConnectStep.PICK_NETWORK
            scan != ScanState.NOT_SEEN -> ConnectStep.JOIN_SAVED
            else -> ConnectStep.NOT_IN_RANGE
        }
    }

    /**
     * The gate of the **app-picked** network, written once in core: the app selects the saved
     * network of the bike, never "the first network that starts with `CQKY`", and never a network
     * it cannot see. `NOT_VISIBLE` is the gate that keeps the phone online: with nothing to join,
     * dropping the current WiFi leaves the rider with no route and no TFT.
     */
    enum class SelectGate { PICK, NOT_SAVED, NOT_VISIBLE }

    fun selectGateOf(ssid: String, savedSsid: String, scan: ScanState): SelectGate {
        val s = ssid.trim()
        val saved = savedSsid.trim()
        return when {
            s.isEmpty() || saved.isEmpty() -> SelectGate.NOT_SAVED
            !s.equals(saved, ignoreCase = true) -> SelectGate.NOT_SAVED
            scan == ScanState.NOT_SEEN -> SelectGate.NOT_VISIBLE
            else -> SelectGate.PICK
        }
    }

    /**
     * «Conectar moto» pressed with the network saved and the phone outside the hotspot:
     * the press is **armed**, and landing inside starts the mirroring. Without the arm the
     * rider presses twice (once to ask the join, once inside to start the service), and the
     * second press is the one nobody does with gloves in the pocket.
     *
     * The arm expires: if Android does not join the saved network in 25 s, the password is
     * not in the phone (the rider forgot the network in Ajustes WiFi), and the rider is told
     * the door that remains, which is the picker.
     */
    private var armedMac = ""
    private var armedSsid = ""
    private var armWatchJob: Job? = null

    private val _joinLanded = MutableStateFlow<String?>(null)

    /** The SSID the armed press wants the capture consent for (the activity is the only
     *  window that can launch `createScreenCaptureIntent`). One-shot, cleared by the UI. */
    val joinLanded: StateFlow<String?> = _joinLanded

    fun armBikeConnect(mac: String, ssid: String) {
        val m = mac.trim()
        val s = ssid.trim()
        if (s.isEmpty()) return
        if (armedSsid == s && armedMac == m) {
            KoveLog.add("conectar", "conexión ya armada a $s: se vuelve a pedir unirse")
        } else {
            armedMac = m
            armedSsid = s
            KoveLog.add("conectar", "conexión armada a $s: el mirroring arranca al entrar en el hotspot")
        }
        armWatchJob?.cancel()
        armWatchJob = scope.launch {
            delay(ARM_TIMEOUT_MS)
            if (armedSsid == s && !insideBikeHotspot) {
                // The line first, then the door closes: `disarmBikeConnect` cancels this very
                // job, and a rider door whose line never ran cannot be checked in the field.
                publish(
                    "Sigues fuera de $s: el teléfono no se unió a la red guardada, así que la " +
                        "contraseña no está en el móvil. Ajustes WiFi: pulsa la red y acepta unirse.",
                )
                disarmBikeConnect("el teléfono no entró en $s")
            }
        }
    }

    /** The UI took the arm (it launched the capture dialog): the arm is spent. */
    fun clearJoinLanded() {
        _joinLanded.value = null
        disarmBikeConnect("la ventana de captura se lanzó")
    }

    private fun disarmBikeConnect(reason: String) {
        armWatchJob?.cancel()
        armWatchJob = null
        if (armedSsid.isEmpty()) return
        KoveLog.add("conectar", "conexión armada cerrada: $reason")
        armedMac = ""
        armedSsid = ""
    }

    /**
     * «Conectar moto» pressed with the bike network saved: the app **selects** the network, it
     * does not send the rider to the system list.
     *
     * Android never lets an app join a network by itself, so the selection is the two doors the
     * platform does give: `addNetworkSuggestions` with `IsAppInteractionRequired(false)` (the
     * rider approved the app's suggestions once, and Android joins a suggested network whose
     * password it has, which is the saved hotspot), and `disconnect()`, which drops the network
     * the phone is on so the system re-associates — and the bike network is the one in range.
     *
     * Two gates, both in the words of the log: the SSID must be the **saved** one (a network that
     * merely starts with `CQKY` is not the bike of this rider), and it must be **visible**, because
     * leaving the current WiFi with nothing to join puts the phone offline in the middle of a route.
     */
    fun selectSavedBike(context: Context, ssid: String): Boolean {
        val app = context.applicationContext
        val s = ssid.trim()
        val saved = savedBikeSsid(app)
        val scan = scanStateOf(s, _networks.value)
        when (selectGateOf(s, saved, scan)) {
            SelectGate.NOT_SAVED -> {
                KoveLog.add(
                    "conectar",
                    if (s.isEmpty()) "el móvil no tiene la WiFi de la moto guardada: la app no puede elegir red"
                    else "$s no es la WiFi guardada de la moto ($saved): la app no cambia de red",
                )
                return false
            }
            SelectGate.NOT_VISIBLE -> {
                KoveLog.add("conectar", "la WiFi guardada $s no está al alcance: la app no suelta la red actual")
                return false
            }
            SelectGate.PICK -> Unit
        }
        if (scan == ScanState.UNKNOWN) {
            KoveLog.add(
                "conectar",
                "el sistema no deja escanear desde la app: la app pide la red guardada $s sin verla, " +
                    "y Android asocia si la moto está encendida",
            )
        }
        suggestJoin(app, s, autoJoin = true)
        val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val dropped = if (hasLocation(app)) {
            try {
                wifi.disconnect()
            } catch (e: SecurityException) {
                KoveLog.add("conectar", "disconnect denegado (permiso de ubicación): ${e.message}")
                false
            } catch (e: Exception) {
                KoveLog.add("conectar", "disconnect fallido: ${e.message}")
                false
            }
        } else {
            KoveLog.add("conectar", "sin permiso de ubicación: la app no puede soltar la red actual")
            false
        }
        KoveLog.add(
            "conectar",
            "la app selecciona la WiFi de la moto $s: sugerencia sin preguntar, red actual soltada " +
                "($dropped), y Android asocia a la moto",
        )
        return true
    }

    // ---------------- Scanning ----------------

    /** Enumerate: current connection (SSID, IP, gateway) + the system scan cache. */
    fun refresh(context: Context, auto: Boolean = false) {
        val app = context.applicationContext
        if (auto) {
            val now = System.currentTimeMillis()
            if (now - lastAuto.get() < 3_000L) return
            lastAuto.set(now)
        }
        _scanning.value = true
        scope.launch {
            try {
                val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
                _wifiOn.value = wifi.isWifiEnabled
                if (!wifi.isWifiEnabled) {
                    _networks.value = emptyList()
                    publish("El WiFi del teléfono está apagado. Enciéndelo y vuelve a escanear.")
                    return@launch
                }

                val cm = NetworkBinding.connectivityManager(app)
                val net = NetworkBinding.findWifiNetwork(app)
                val ip = NetworkBinding.wifiIpAddress(app, net)
                val gw = NetworkBinding.gatewayAddress(app, net)

                val info = connectedInfo(wifi)
                val joinedSsid = clean(info?.ssid)
                val joinedBssid = info?.bssid ?: ""
                val scans = scanResults(app, wifi)

                val bySsid = LinkedHashMap<String, WifiNetwork>()
                scans.forEach { r ->
                    val s = clean(r.SSID)
                    if (s.isNotEmpty()) {
                        bySsid[s] = WifiNetwork(
                            ssid = s, bssid = r.BSSID, security = securityOf(r),
                            frequencyMhz = r.frequency, rssi = r.level,
                        )
                    }
                }
                if (joinedSsid.isNotEmpty()) {
                    val seen = bySsid[joinedSsid]
                    bySsid[joinedSsid] = WifiNetwork(
                        ssid = joinedSsid,
                        bssid = joinedBssid.ifEmpty { seen?.bssid ?: "" },
                        security = seen?.security ?: "—",
                        frequencyMhz = if (seen != null && seen.frequencyMhz > 0) seen.frequencyMhz
                            else info?.frequency ?: 0,
                        rssi = seen?.rssi ?: 0,
                        phoneIp = ip, gateway = gw, connected = true,
                    )
                    KoveState.ssid.value = joinedSsid
                }

                val list = bySsid.values.sortedWith(
                    compareBy<WifiNetwork> { !it.connected }
                        .thenBy { !it.bikeHotspot }
                        .thenBy { -it.rssi },
                )
                _networks.value = list

                val bike = list.firstOrNull { it.bikeHotspot }
                if (auto) maybeAutoMirror(app, bike)
                val msg = when {
                    bike != null && bike.connected ->
                        "Estás en el hotspot de la moto (${bike.ssid}) · IP ${bike.phoneIp}"
                    bike != null -> {
                        val saved = savedBikeSsid(app) == bike.ssid
                        when {
                            // The rider pressed «Conectar moto» with this SSID: the join is
                            // asked and the mirroring is armed, so the rider does not press twice.
                            armedSsid == bike.ssid ->
                                "Vista la red guardada de la moto ${bike.ssid} (${bike.band} · ${bike.signal}): " +
                                    "el teléfono intenta unirse solo y el mirroring arranca al entrar"
                            saved ->
                                "Vista la red de la moto ${bike.ssid}, que está guardada (${bike.band} · " +
                                    "${bike.signal}): el teléfono se une solo al estar en rango, no hace " +
                                    "falta abrir Ajustes WiFi"
                            else ->
                                "Vista la red de la moto ${bike.ssid} (${bike.band} · ${bike.signal}). " +
                                    "Únete desde Ajustes WiFi y pulsa Localizar."
                        }
                    }
                    joinedSsid.isNotEmpty() -> {
                        val savedBike = savedBikeSsid(app)
                        if (savedBike.isNotEmpty() && savedBike != joinedSsid) {
                            // Outside the bike, with the bike network saved: the phone keeps the
                            // network that has internet, so the door is the rider's tap, not a picker.
                            "Conectado a $joinedSsid (${bandOf(list.first { it.connected })}) · IP $ip. " +
                                "La red de la moto $savedBike está guardada: pulsa Ajustes WiFi y elige " +
                                "$savedBike (el teléfono no deja la red que tiene internet solo)."
                        } else {
                            "Conectado a $joinedSsid (${bandOf(list.first { it.connected })}) · IP $ip"
                        }
                    }
                    list.isEmpty() -> {
                        val savedBike = savedBikeSsid(app)
                        if (savedBike.isNotEmpty()) {
                            "El sistema no deja escanear desde la app. La red de la moto $savedBike está " +
                                "guardada: el teléfono se une solo al estar en rango; si no entra, Ajustes " +
                                "WiFi y pulsa $savedBike."
                        } else {
                            "El sistema no deja escanear desde la app: únete al hotspot CQKY_… en " +
                                "Ajustes WiFi y pulsa Localizar."
                        }
                    }
                    else ->
                        "${list.size} red(es) visibles · la conectada: ninguna"
                }
                publish(msg)
            } catch (e: SecurityException) {
                publish("Falta permiso de ubicación para leer el nombre de la red WiFi.")
            } catch (e: Exception) {
                publish("Escaneo fallido: ${e.message}")
            } finally {
                _scanning.value = false
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun connectedInfo(wifi: WifiManager): android.net.wifi.WifiInfo? =
        try { wifi.connectionInfo } catch (_: Exception) { null }

    // Lint cannot see the runtime check inside hasLocation(), so it is annotated.
    // The permission is verified before the call and SecurityException is handled.
    @SuppressLint("MissingPermission")
    private fun scanResults(app: Context, wifi: WifiManager): List<ScanResult> {
        if (!hasLocation(app)) {
            KoveLog.add("wifi", "sin permiso de ubicación: no se pueden leer las redes")
            return emptyList()
        }
        return try {
            @Suppress("DEPRECATION")
            wifi.scanResults
        } catch (e: SecurityException) {
            KoveLog.add("wifi", "scanResults denegado: ${e.message}")
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun publish(msg: String) {
        if (msg != _status.value) {
            _status.value = msg
            KoveLog.add("wifi", msg)
        }
    }

    /**
     * Field usability: the rider mounts, the phone joins the bike hotspot while the
     * app is in the background, and mirroring starts by itself, so the TFT gets the
     * map without touching the phone. Location-type foreground services may be started
     * from the background when the app holds the location permission, which KoveNav
     * already requests.
     */
    private var autoMirror = false

    fun setAutoMirror(on: Boolean) {
        if (autoMirror == on) return
        autoMirror = on
        KoveState.autoMirror.value = on
        KoveLog.add("wifi", "auto-mirroring ${if (on) "activado" else "desactivado"}")
    }

    fun isAutoMirror(): Boolean = autoMirror

    /** Last bike hotspot the phone was joined to, to detect leaving it. */
    private var lastBike: String? = null

    /**
     * The bike hotspot has **no internet**, so Android marks it unwanted and drops it
     * (in the field logcat: `CMD_UNWANTED_NETWORK "CQKY_…"` at 22:17:52 and
     * `NETWORK_DISCONNECTION_EVENT` at 22:20:13, 1 s before the video `Broken pipe`).
     * Leaving the hotspot is the end of the mirroring: the TFT cannot reach the phone.
     * Re-sending the suggestion asks the system to join it again; the app cannot join a
     * network silently, so this is the door that exists.
     */
    private fun resuggestBike(app: Context, ssid: String) {
        KoveLog.add("wifi", "red de la moto perdida: se vuelve a pedir unirse a $ssid sin abrir Ajustes")
        try {
            val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            // The bike hotspot is the saved network, so the re-join must not ask the rider
            // to accept anything: Android joins a network whose password it has.
            val suggestion = WifiNetworkSuggestion.Builder()
                .setSsid(ssid)
                .setIsAppInteractionRequired(false)
                .build()
            // The old suggestion is removed first: `add` on the same SSID returns
            // ADD_DUPLICATE and the system never re-asks for the network.
            wifi.removeNetworkSuggestions(listOf(suggestion))
            val code = wifi.addNetworkSuggestions(listOf(suggestion))
            KoveLog.add("wifi", "re-sugerencia de $ssid · código $code")
        } catch (e: Exception) {
            KoveLog.add("wifi", "re-sugerencia fallida: ${e.message}")
        }
    }

    /** Keys are the ones MainActivity stores (`ble_mac`, `hotspot_ssid`). */
    private fun maybeAutoMirror(app: Context, bike: WifiNetwork?) {
        // Leaving the bike hotspot: the TFT cannot reach the phone, so the mirroring
        // service is useless and the ports are on an interface with no TFT.
        if (bike == null || !bike.connected) {
            val gone = lastBike
            if (gone != null) {
                resuggestBike(app, gone)
                if (KoveState.serviceRunning.value) {
                    publish("Saliste del hotspot $gone: el mirroring se para")
                    KoveRuntime.stopMirror(app)
                }
            }
            lastBike = null
            return
        }
        val firstTime = lastBike != bike.ssid
        lastBike = bike.ssid
        val armed = armedSsid.isNotEmpty() && armedSsid == bike.ssid
        if (KoveState.serviceRunning.value) {
            if (armed) disarmBikeConnect("el mirroring ya está en marcha en ${bike.ssid}")
            return
        }
        if (!autoMirror && !armed) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val mac = armedMac.ifEmpty { prefs.getString(KEY_MAC, "").orEmpty() }
        val ssid = prefs.getString(KEY_SSID, "").orEmpty()
        if (ssid.isNotEmpty() && ssid != bike.ssid) return
        if (mac.isEmpty()) {
            if (firstTime) {
                publish("Auto-mirroring: falta el MAC BLE de la moto, no se arranca el mirroring")
            }
            if (armed) disarmBikeConnect("falta el MAC BLE de la moto")
            return
        }
        if (armed) {
            // The rider pressed «Conectar moto» once, with the network saved. The phone is
            // inside, so the arm is spent; the mirroring starts without a second press.
            if (RemoteUiFocus.activeOwner.value == "main") {
                // The phone is awake and the menu is in front: only the activity can launch the
                // capture consent, so the arm hands the door to the UI (`joinLanded`).
                publish("Entraste en el hotspot ${bike.ssid}: el móvil pide aceptar el espejo")
                _joinLanded.value = bike.ssid
                return
            }
            publish("Entraste en el hotspot ${bike.ssid}: el mirroring arranca solo (conexión armada)")
            disarmBikeConnect("dentro del hotspot ${bike.ssid}")
        } else {
            publish("Hotspot de la moto ${bike.ssid}: el mirroring arranca solo")
        }
        try {
            KoveRuntime.startMirror(app, mac, bike.ssid)
        } catch (e: Exception) {
            KoveLog.add("wifi", "auto-mirroring no pudo arrancar el servicio: ${e.message}")
        }
    }

    // ---------------- Monitoring ----------------

    /** Live refresh: network callbacks, the scan broadcast and a slow poll. */
    fun start(context: Context) {
        val app = context.applicationContext
        if (monitoring) return
        monitoring = true

        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { refresh(app, auto = true) }
            override fun onLost(network: Network) { refresh(app, auto = true) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                refresh(app, auto = true)
            }
        }
        try {
            val request = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            NetworkBinding.connectivityManager(app).registerNetworkCallback(request, cb)
            callback = cb
        } catch (e: Exception) {
            KoveLog.add("wifi", "network callback no registrado: ${e.message}")
        }

        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                refresh(app, auto = true)
            }
        }
        try {
            ContextCompat.registerReceiver(
                app, r, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            receiver = r
        } catch (e: Exception) {
            KoveLog.add("wifi", "scan receiver no registrado: ${e.message}")
        }

        pollJob = scope.launch {
            while (monitoring) {
                refresh(app, auto = true)
                delay(8_000L)
            }
        }
        KoveLog.add("wifi", "monitor de WiFi iniciado")
        refresh(app)
    }

    fun stop(context: Context) {
        val app = context.applicationContext
        monitoring = false
        pollJob?.cancel()
        pollJob = null
        callback?.let {
            try { NetworkBinding.connectivityManager(app).unregisterNetworkCallback(it) }
            catch (_: Exception) {}
        }
        callback = null
        receiver?.let { try { app.unregisterReceiver(it) } catch (_: Exception) {} }
        receiver = null
    }

    // ---------------- Joining ----------------

    /** Open the system WiFi panel: the only sanctioned way for the user to join. */
    fun openWifiSettings(context: Context) {
        try {
            context.startActivity(
                Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            KoveLog.add("wifi", "abierta la pantalla WiFi del sistema")
        } catch (e: Exception) {
            KoveLog.add("wifi", "no se pudo abrir Ajustes WiFi: ${e.message}")
        }
    }

    /**
     * Suggest the hotspot to the system. The app cannot join a network silently.
     *
     * [autoJoin] is the door of the **saved** network: `IsAppInteractionRequired(false)`
     * asks Android to join without asking the rider. Android only honors it for a network
     * it can authenticate (the password is in the phone, i.e. the rider joined it before),
     * which is exactly the case of the saved hotspot, so an unsaved SSID must keep the
     * interaction: the system has to ask the password.
     */
    fun suggestJoin(context: Context, ssid: String, autoJoin: Boolean = false) {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val suggestion = WifiNetworkSuggestion.Builder()
            .setSsid(ssid)
            .setIsAppInteractionRequired(!autoJoin)
            .build()
        val code = try {
            wifi.addNetworkSuggestions(listOf(suggestion))
        } catch (e: SecurityException) {
            KoveLog.add("wifi", "sugerencia denegada (permiso de ubicación): ${e.message}")
            return
        } catch (e: Exception) {
            KoveLog.add("wifi", "sugerencia fallida: ${e.message}")
            return
        }
        KoveLog.add(
            "wifi",
            when (code) {
                WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS ->
                    if (autoJoin) {
                        "Sugerencia de unirse a $ssid enviada sin preguntar (red guardada: Android la " +
                            "conecta al estar en rango)"
                    } else {
                        "Sugerencia enviada: Android pedirá unirse a $ssid"
                    }
                WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE ->
                    "$ssid ya está sugerida / guardada"
                WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_NOT_ALLOWED ->
                    "Android no permite sugerir redes desde esta app: Ajustes WiFi → Sugerencias de redes " +
                        "de apps → permitir KoveNav (es una sola vez, y sin esa aceptación la app no puede " +
                        "cambiar al WiFi de la moto)"
                WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_APP_DISALLOWED ->
                    "La app no puede sugerir redes: Ajustes WiFi → Sugerencias de redes de apps → permitir KoveNav"
                else -> "Sugerencia rechazada (código $code)"
            },
        )
    }

    // ---------------- Helpers ----------------

    private fun clean(raw: String?): String {
        val s = raw?.trim()?.removeSurrounding("\"") ?: ""
        return when {
            s.isEmpty() -> ""
            s == "0x" -> ""
            s.startsWith("<") && s.endsWith(">") && !s.contains("ssid", ignoreCase = true) -> ""
            s == "<unknown ssid>" -> ""
            else -> s
        }
    }

    private fun securityOf(r: ScanResult): String = when {
        r.capabilities.contains("WPA3") -> "WPA3"
        r.capabilities.contains("WPA2") -> "WPA2"
        r.capabilities.contains("WPA") -> "WPA"
        r.capabilities.contains("WEP") -> "WEP"
        r.capabilities.contains("ESS") -> "Abierta"
        else -> "—"
    }

    private fun bandOf(n: WifiNetwork): String = n.band

    /**
     * Android 13+ gates the nearby-WiFi APIs with NEARBY_WIFI_DEVICES; the SSID and
     * scan results also need location on every version.
     */
    private fun hasLocation(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return fine
        }
        val nearby = ContextCompat.checkSelfPermission(
            context, Manifest.permission.NEARBY_WIFI_DEVICES,
        ) == PackageManager.PERMISSION_GRANTED
        return fine && nearby
    }
}
