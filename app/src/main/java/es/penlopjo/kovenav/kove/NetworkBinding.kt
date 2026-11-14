package es.penlopjo.kovenav.kove

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import es.penlopjo.kovenav.core.KoveLog
import java.net.Inet4Address
import java.net.NetworkInterface
import java.nio.ByteOrder

/**
 * The Kove dashboard is a WiFi hotspot whose SSID is the bike's BLE name
 * (e.g. `CQKY_XXXXXXXXX`). The phone is the TCP server; the TFT connects to the
 * phone, so we must know our own IP on that hotspot.
 */
object NetworkBinding {

    fun connectivityManager(context: Context): ConnectivityManager =
        context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun findWifiNetwork(context: Context): Network? {
        val cm = connectivityManager(context)
        return cm.allNetworks.firstOrNull { net ->
            cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    /**
     * Route the whole process through one network. **Not used by the mirroring path**
     * (kept for tools/experiments): binding the process to the bike hotspot leaves the
     * app with no internet, because the Kove TBox has no uplink. With it, the Navigation
     * SDK answers `Route status: NETWORK_ERROR`, Places autocomplete returns nothing and
     * the traffic layer / Overpass radar census cannot refresh for the whole ride.
     *
     * The TFT link needs only two things, and both are done per socket:
     * - the `ServerSocket` binds to the phone's own IP on the hotspot;
     * - each accepted client is bound with `Network#bindSocket`, so the reply goes out
     *   on the bike interface.
     */
    fun bindProcessToNetwork(context: Context, network: Network?): Boolean {
        val cm = connectivityManager(context)
        return try {
            cm.bindProcessToNetwork(network)
        } catch (e: Exception) {
            KoveLog.add("bindProcessToNetwork failed: ${e.message}")
            false
        }
    }

    fun wifiIpAddress(context: Context, network: Network?): String {
        try {
            val cm = connectivityManager(context)
            val target = network ?: findWifiNetwork(context)
            if (target != null) {
                val ipv4 = cm.getLinkProperties(target)?.linkAddresses
                    ?.map { it.address }
                    ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                    ?.hostAddress
                if (!ipv4.isNullOrEmpty() && ipv4 != "0.0.0.0") return ipv4
            }
        } catch (_: Exception) {}

        try {
            val wifi = context.applicationContext
                .getSystemService(Context.WIFI_SERVICE) as WifiManager
            var ip = wifi.dhcpInfo.ipAddress
            if (ip != 0) {
                if (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN) {
                    ip = Integer.reverseBytes(ip)
                }
                val s = "%d.%d.%d.%d".format(
                    (ip shr 24) and 0xFF, (ip shr 16) and 0xFF,
                    (ip shr 8) and 0xFF, ip and 0xFF,
                )
                if (s != "0.0.0.0") return s
            }
        } catch (_: Exception) {}

        return try {
            NetworkInterface.getByName("wlan0")?.inetAddresses?.toList()
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
                ?.hostAddress ?: "0.0.0.0"
        } catch (_: Exception) {
            "0.0.0.0"
        }
    }

    fun gatewayAddress(context: Context, network: Network?): String {
        try {
            val cm = connectivityManager(context)
            val target = network ?: findWifiNetwork(context)
            if (target != null) {
                val gw = cm.getLinkProperties(target)?.routes
                    ?.mapNotNull { it.gateway }
                    ?.firstOrNull { it is Inet4Address && !it.isAnyLocalAddress && !it.isLoopbackAddress }
                    ?.hostAddress
                if (!gw.isNullOrEmpty() && gw != "0.0.0.0") return gw
            }
        } catch (_: Exception) {}
        return "0.0.0.0"
    }

    @Suppress("DEPRECATION")
    fun wifiSsid(context: Context): String = try {
        val wifi = context.applicationContext
            .getSystemService(Context.WIFI_SERVICE) as WifiManager
        wifi.connectionInfo.ssid?.removeSurrounding("\"") ?: "?"
    } catch (_: Exception) {
        "?"
    }
}
