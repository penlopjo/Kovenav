package es.penlopjo.kovenav.kove

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.wifi.WifiProbe
import es.penlopjo.kovenav.wifi.armBikeConnect
import es.penlopjo.kovenav.wifi.selectSavedBike
import java.util.UUID

/**
 * Automatic connection on BLE detection: when [KoveState.autoConnect] is enabled and the app is
 * in the foreground, a low-power BLE scan watches for the bike's TBox. As soon as it is seen,
 * it joins the bike's saved WiFi hotspot (if not already in it) and arms/starts TFT mirroring.
 */
object BleAutoConnect {

    const val KEY_AUTO_CONNECT = "auto_connect"
    internal const val COOLDOWN_MS = 15_000L

    private const val KEY_MAC = "ble_mac"
    private const val KEY_SSID = "hotspot_ssid"

    private val handler by lazy { Handler(Looper.getMainLooper()) }
    private var activeContext: Context? = null
    private var scanner: BluetoothLeScanner? = null
    private var scanning = false
    private var lastAttemptMs = -COOLDOWN_MS

    internal fun matchesBike(
        address: String,
        name: String?,
        serviceUuids: List<UUID>,
        savedMac: String,
    ): Boolean {
        val target = savedMac.trim()
        if (target.isNotEmpty()) {
            return address.equals(target, ignoreCase = true)
        }
        if (!name.isNullOrBlank() && BleBonds.looksKove(name)) return true
        return serviceUuids.any { it in BleClient.SERVICE_UUIDS }
    }

    internal fun shouldTrigger(
        enabled: Boolean,
        serviceRunning: Boolean,
        armedSsid: String,
        nowMs: Long,
        lastAttemptMs: Long,
    ): Boolean =
        enabled &&
            !serviceRunning &&
            armedSsid.isEmpty() &&
            (nowMs - lastAttemptMs >= COOLDOWN_MS)

    fun setEnabled(context: Context, on: Boolean) {
        if (KoveState.autoConnect.value == on) return
        KoveState.autoConnect.value = on
        KoveLog.add("ble", "conexión automática ${if (on) "activada" else "desactivada"}")
        if (on) {
            val ctx = activeContext ?: context.applicationContext
            startScan(ctx)
        } else {
            stopScan()
        }
    }

    fun start(context: Context) {
        val app = context.applicationContext
        activeContext = app
        if (KoveState.autoConnect.value && !KoveState.serviceRunning.value) {
            startScan(app)
        }
    }

    fun stop() {
        activeContext = null
        stopScan()
    }

    private fun hasScanPermission(app: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH) ==
                PackageManager.PERMISSION_GRANTED
        }

    @SuppressLint("MissingPermission")
    private fun startScan(app: Context) {
        if (scanning) return
        if (!hasScanPermission(app)) {
            KoveLog.add("ble", "conexión automática: falta permiso BLUETOOTH_SCAN")
            return
        }
        val adapter = try {
            app.getSystemService(BluetoothManager::class.java)?.adapter
        } catch (_: Exception) {
            null
        }
        if (adapter == null || !adapter.isEnabled) return
        val leScanner = adapter.bluetoothLeScanner ?: return
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .build()
        try {
            leScanner.startScan(null, settings, scanCallback)
            scanner = leScanner
            scanning = true
            KoveLog.add("ble", "escaneo BLE automático iniciado")
        } catch (e: SecurityException) {
            KoveLog.add("ble", "escaneo BLE denegado: ${e.message}")
        } catch (e: Exception) {
            KoveLog.add("ble", "no se pudo iniciar el escaneo BLE: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        if (!scanning) return
        scanning = false
        val s = scanner
        scanner = null
        try {
            s?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val app = activeContext ?: return
            if (KoveState.serviceRunning.value) {
                stopScan()
                return
            }
            val device = result.device ?: return
            val name = result.scanRecord?.deviceName ?: try {
                device.name
            } catch (_: SecurityException) {
                null
            }
            val uuids = result.scanRecord?.serviceUuids?.map { it.uuid }.orEmpty()
            val prefs = PreferenceManager.getDefaultSharedPreferences(app)
            val savedMac = prefs.getString(KEY_MAC, "").orEmpty()
            if (!matchesBike(device.address, name, uuids, savedMac)) return

            val now = SystemClock.elapsedRealtime()
            if (!shouldTrigger(
                    enabled = KoveState.autoConnect.value,
                    serviceRunning = KoveState.serviceRunning.value,
                    armedSsid = WifiProbe.armedSsid,
                    nowMs = now,
                    lastAttemptMs = lastAttemptMs,
                )
            ) {
                return
            }
            lastAttemptMs = now
            val address = device.address
            handler.post { onBikeBleDetected(app, address) }
        }
    }

    private fun onBikeBleDetected(app: Context, detectedMac: String) {
        if (!KoveState.autoConnect.value || KoveState.serviceRunning.value) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val savedMac = prefs.getString(KEY_MAC, "").orEmpty().trim()
        val mac = savedMac.ifEmpty { detectedMac }
        if (savedMac.isEmpty() && mac.isNotEmpty()) {
            prefs.edit().putString(KEY_MAC, mac).apply()
            KoveLog.add("ble", "MAC detectado y guardado: $mac")
        }

        val joinedBike = WifiProbe.networks.value.firstOrNull { it.connected && it.bikeHotspot }
        if (joinedBike != null) {
            KoveLog.add(
                "ble",
                "moto detectada ($mac) y ya en hotspot ${joinedBike.ssid} · arrancando pantalla TFT",
            )
            stopScan()
            KoveRuntime.startMirror(app, mac, joinedBike.ssid)
            return
        }

        val ssid = WifiProbe.savedSsid.value.ifBlank { prefs.getString(KEY_SSID, "").orEmpty() }.trim()
        if (ssid.isEmpty()) {
            KoveLog.add(
                "ble",
                "moto detectada ($mac): falta guardar el SSID del WiFi de la moto para conectar automáticamente",
            )
            return
        }

        val scan = WifiProbe.scanStateOf(ssid, WifiProbe.networks.value)
        if (scan == WifiProbe.ScanState.NOT_SEEN) {
            KoveLog.add(
                "ble",
                "moto detectada ($mac), pero el hotspot $ssid aún no aparece en el escaneo",
            )
            return
        }

        KoveLog.add(
            "ble",
            "moto detectada ($mac) · conectando a WiFi guardado $ssid y pantalla TFT",
        )
        WifiProbe.armBikeConnect(mac, ssid)
        WifiProbe.selectSavedBike(app, ssid)
        WifiProbe.refresh(app)
    }
}
