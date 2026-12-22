package es.penlopjo.kovenav.kove

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import es.penlopjo.kovenav.MainActivity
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

    /** Keeper del manillar: al parar el espejo, el enlace BLE no se suelta, así las teclas del
     *  manillar siguen llegando aunque el mirroring esté parado. Apagable para ahorrar batería. */
    const val KEY_BLE_KEEPER = "ble_keeper"

    /**
     * La conexión automática viene **activada** por defecto: el manillar es el único control
     * en carretera y un interruptor que nace apagado deja al rider sin teclas sin saberlo.
     * Quien no tenga moto sólo paga un escaneo BLE de bajo consumo; quien la tenga, conecta
     * solo. Un solo punto de verdad para los dos lectores del defecto.
     */
    const val DEFAULT_ENABLED = true
    const val ACTION_BLE_FOUND = "es.penlopjo.kovenav.action.BLE_AUTO_FOUND"
    const val EXTRA_AUTO_MAC = "auto_ble_mac"
    internal const val COOLDOWN_MS = 15_000L

    private const val KEY_MAC = "ble_mac"
    private const val KEY_SSID = "hotspot_ssid"
    private const val BG_REQ_CODE = 4201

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
        if (target.isNotEmpty() && address.equals(target, ignoreCase = true)) return true
        if (!name.isNullOrBlank() && BleBonds.looksKove(name)) return true
        return serviceUuids.any { it in BleClient.SERVICE_UUIDS }
    }

    /** MAC de la moto sin ambigüedad: manda el enlazado Kove (nombre CQKY/KOVE/
     *  ThinkerRide); el ble_mac guardado sólo es red de seguridad cuando la moto
     *  aún no está enlazada. Así un ble_mac guardado por error —p. ej. unos
     *  auriculares— no desvía ni el escaneo ni la conexión. */
    internal fun resolveBikeMac(context: Context, prefs: SharedPreferences): String {
        // Refresco síncrono de los enlazados: koveDevice no debe venir vacío sólo porque la UI
        // aún no pasó por BleBonds.refresh. Si la moto está enlazada, manda ella aunque el
        // ble_mac guardado sea un error (p. ej. unos auriculares).
        BleBonds.refresh(context)
        return pickBikeMac(BleBonds.koveDevice?.mac, prefs.getString(KEY_MAC, ""))
    }

    /** Pure selection rule, testable without the bike: the Kove bonded MAC wins after
     *  trim+uppercase; the saved `ble_mac` is only the fallback when the bike is not
     *  bonded, so a MAC saved by mistake (e.g. a pair of headphones) never wins. */
    internal fun pickBikeMac(koveBondMac: String?, savedMac: String?): String {
        val kove = koveBondMac.orEmpty().trim().uppercase()
        if (kove.isNotEmpty()) return kove
        return savedMac.orEmpty().trim().uppercase()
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
        val app = context.applicationContext
        if (on) {
            startBackgroundScan(app)
            if (activeContext != null) startScan(activeContext ?: app)
        } else {
            stopScan()
            stopBackgroundScan(app)
        }
    }

    fun start(context: Context) {
        val app = context.applicationContext
        activeContext = app
        if (KoveState.autoConnect.value && !KoveState.serviceRunning.value) {
            startScan(app)
            startBackgroundScan(app)
        }
    }

    fun stop() {
        activeContext = null
        stopScan()
    }

    fun triggerFromLaunch(context: Context, mac: String) {
        val app = context.applicationContext
        handler.post { onBikeBleDetected(app, mac) }
    }

    private fun backgroundPendingIntent(app: Context): PendingIntent {
        val intent = Intent(app, BleAutoConnectReceiver::class.java).apply {
            action = ACTION_BLE_FOUND
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(app, BG_REQ_CODE, intent, flags)
    }

    @SuppressLint("MissingPermission")
    fun startBackgroundScan(context: Context) {
        val app = context.applicationContext
        if (!hasScanPermission(app)) return
        val adapter = try {
            app.getSystemService(BluetoothManager::class.java)?.adapter
        } catch (_: Exception) {
            null
        }
        if (adapter == null || !adapter.isEnabled) return
        val leScanner = adapter.bluetoothLeScanner ?: return
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val savedMac = resolveBikeMac(app, prefs)
        val filters = if (savedMac.isNotEmpty() && BluetoothAdapter.checkBluetoothAddress(savedMac)) {
            listOf(ScanFilter.Builder().setDeviceAddress(savedMac).build())
        } else {
            BleClient.SERVICE_UUIDS.map { uuid ->
                ScanFilter.Builder().setServiceUuid(ParcelUuid(uuid)).build()
            }
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
            .build()
        try {
            leScanner.startScan(filters, settings, backgroundPendingIntent(app))
            KoveLog.add("ble", "escaneo BLE en segundo plano armado")
        } catch (e: SecurityException) {
            KoveLog.add("ble", "escaneo BLE en segundo plano denegado: ${e.message}")
        } catch (e: Exception) {
            KoveLog.add("ble", "error al armar escaneo BLE en segundo plano: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    fun stopBackgroundScan(context: Context) {
        val app = context.applicationContext
        if (!hasScanPermission(app)) return
        val leScanner = try {
            app.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
        } catch (_: Exception) {
            null
        } ?: return
        try {
            leScanner.stopScan(backgroundPendingIntent(app))
            KoveLog.add("ble", "escaneo BLE en segundo plano desarmado")
        } catch (_: Exception) {
        }
    }

    @SuppressLint("MissingPermission")
    internal fun onBackgroundScanResults(app: Context, results: List<ScanResult>) {
        if (results.isEmpty()) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(app)
        val enabled = prefs.getBoolean(KEY_AUTO_CONNECT, false)
        if (!enabled) {
            stopBackgroundScan(app)
            return
        }
        KoveState.autoConnect.value = true
        if (KoveState.serviceRunning.value) return

        val savedMac = resolveBikeMac(app, prefs)
        val match = results.firstOrNull { result ->
            val device = result.device ?: return@firstOrNull false
            val name = result.scanRecord?.deviceName ?: try {
                device.name
            } catch (_: SecurityException) {
                null
            }
            val uuids = result.scanRecord?.serviceUuids?.map { it.uuid }.orEmpty()
            matchesBike(device.address, name, uuids, savedMac)
        } ?: return

        val now = SystemClock.elapsedRealtime()
        if (!shouldTrigger(
                enabled = true,
                serviceRunning = KoveState.serviceRunning.value,
                armedSsid = WifiProbe.armedSsid,
                nowMs = now,
                lastAttemptMs = lastAttemptMs,
            )
        ) {
            return
        }
        lastAttemptMs = now
        val mac = savedMac.trim().ifEmpty { match.device.address }
        if (savedMac.trim().isEmpty() && mac.isNotEmpty()) {
            prefs.edit { putString(KEY_MAC, mac) }
            KoveLog.add("ble", "MAC detectado y guardado: $mac")
        }

        if (KoveRuntime.activity != null && activeContext != null) {
            handler.post { onBikeBleDetected(app, mac) }
            return
        }

        KoveLog.add("ble", "moto detectada en segundo plano ($mac) · abriendo KoveNav")
        if (!Settings.canDrawOverlays(app)) {
            KoveLog.add(
                "ble",
                "sin permiso 'Mostrar encima de otras apps': Android puede bloquear abrir KoveNav desde atrás",
            )
        }
        try {
            val launch = Intent(app, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP,
                )
                putExtra(EXTRA_AUTO_MAC, mac)
            }
            app.startActivity(launch)
        } catch (e: Exception) {
            KoveLog.add("ble", "no se pudo abrir KoveNav desde segundo plano: ${e.message}")
        }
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
            val savedMac = resolveBikeMac(app, prefs)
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
        val savedMac = resolveBikeMac(app, prefs)
        val mac = savedMac.ifEmpty { detectedMac }
        if (savedMac.isEmpty() && mac.isNotEmpty()) {
            prefs.edit { putString(KEY_MAC, mac) }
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

        KoveLog.add(
            "ble",
            "moto detectada ($mac) · conectando a WiFi guardado $ssid y pantalla TFT",
        )
        WifiProbe.armBikeConnect(mac, ssid)
        WifiProbe.selectSavedBike(app, ssid, bypassScanCheck = true)
        WifiProbe.refresh(app)
    }
}
