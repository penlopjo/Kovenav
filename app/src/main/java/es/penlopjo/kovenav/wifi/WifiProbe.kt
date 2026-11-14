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
                    bike != null ->
                        "Vista la red de la moto ${bike.ssid} (${bike.band} · ${bike.signal}). " +
                            "Únete desde Ajustes WiFi y pulsa Localizar."
                    joinedSsid.isNotEmpty() ->
                        "Conectado a $joinedSsid (${bandOf(list.first { it.connected })}) · IP $ip"
                    list.isEmpty() ->
                        "El sistema no deja escanear desde la app: únete al hotspot CQKY_… en " +
                            "Ajustes WiFi y pulsa Localizar."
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
        KoveLog.add("wifi", "red de la moto perdida: se vuelve a sugerir unirse a $ssid")
        try {
            val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val suggestion = WifiNetworkSuggestion.Builder()
                .setSsid(ssid)
                .setIsAppInteractionRequired(true)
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
        if (KoveState.serviceRunning.value) return
        if (!autoMirror) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val mac = prefs.getString("ble_mac", "").orEmpty()
        val ssid = prefs.getString("hotspot_ssid", "").orEmpty()
        if (ssid.isNotEmpty() && ssid != bike.ssid) return
        if (mac.isEmpty()) {
            if (firstTime) {
                publish("Auto-mirroring: falta el MAC BLE de la moto, no se arranca el mirroring")
            }
            return
        }
        publish("Hotspot de la moto ${bike.ssid}: el mirroring arranca solo")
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
     * Suggest the hotspot to the system: Android shows a confirmation and joins it
     * when in range. The app cannot join a network silently.
     */
    fun suggestJoin(context: Context, ssid: String) {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val suggestion = WifiNetworkSuggestion.Builder()
            .setSsid(ssid)
            .setIsAppInteractionRequired(true)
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
                    "Sugerencia enviada: Android pedirá unirse a $ssid"
                WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE ->
                    "$ssid ya está sugerida / guardada"
                WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_NOT_ALLOWED ->
                    "Android no permite sugerir redes desde esta app"
                WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_APP_DISALLOWED ->
                    "La app no puede sugerir redes"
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
