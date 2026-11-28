package es.penlopjo.kovenav.wifi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.provider.Settings
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.kove.NetworkBinding
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay

/**
 * **Las antenas del probe, solas.** Sale de `WifiProbe.kt` por la regla dura 9 de AGENTS.md: el callback de
 * red, el broadcast del escaneo y el polling lento son la puerta de entrada; la mesa de estado y la
 * lectura del sistema viven en sus ficheros.
 */
internal fun WifiProbe.start(context: Context) {
    val app = context.applicationContext
    if (WifiProbe.monitoring) return
    WifiProbe.monitoring = true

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
        while (WifiProbe.monitoring) {
            refresh(app, auto = true)
            delay(8_000L)
        }
    }
    KoveLog.add("wifi", "monitor de WiFi iniciado")
    refresh(app)
}

internal fun WifiProbe.stop(context: Context) {
    val app = context.applicationContext
    WifiProbe.monitoring = false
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
internal fun WifiProbe.openWifiSettings(context: Context) {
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
