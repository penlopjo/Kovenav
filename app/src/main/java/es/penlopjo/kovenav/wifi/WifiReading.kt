package es.penlopjo.kovenav.wifi

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import es.penlopjo.kovenav.core.KoveLog

/**
 * **La lectura cruda del WiFi, sola.** Sale de `WifiProbe.kt` por la regla dura 9 de AGENTS.md: la lectura
 * del sistema (la conexión, los resultados del escaneo, la limpieza del SSID con comillas, la banda, el
 * permiso) es una responsabilidad, y el probe queda para la mesa de estado que el rider lee.
 */
// ---------------- Helpers ----------------

internal fun WifiProbe.clean(raw: String?): String {
    val s = raw?.trim()?.removeSurrounding("\"") ?: ""
    return when {
        s.isEmpty() -> ""
        s == "0x" -> ""
        s.startsWith("<") && s.endsWith(">") && !s.contains("ssid", ignoreCase = true) -> ""
        s == "<unknown ssid>" -> ""
        else -> s
    }
}

internal fun WifiProbe.securityOf(r: ScanResult): String = when {
    r.capabilities.contains("WPA3") -> "WPA3"
    r.capabilities.contains("WPA2") -> "WPA2"
    r.capabilities.contains("WPA") -> "WPA"
    r.capabilities.contains("WEP") -> "WEP"
    r.capabilities.contains("ESS") -> "Abierta"
    else -> "—"
}

internal fun WifiProbe.bandOf(n: WifiNetwork): String = n.band

/**
 * Android 13+ gates the nearby-WiFi APIs with NEARBY_WIFI_DEVICES; the SSID and
 * scan results also need location on every version.
 */
internal fun WifiProbe.hasLocation(context: Context): Boolean {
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
@Suppress("DEPRECATION")
internal fun WifiProbe.connectedInfo(wifi: WifiManager): android.net.wifi.WifiInfo? =
    try { wifi.connectionInfo } catch (_: Exception) { null }

// Lint cannot see the runtime check inside hasLocation(), so it is annotated.
// The permission is verified before the call and SecurityException is handled.
@SuppressLint("MissingPermission")
internal fun WifiProbe.scanResults(app: Context, wifi: WifiManager): List<ScanResult> {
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

