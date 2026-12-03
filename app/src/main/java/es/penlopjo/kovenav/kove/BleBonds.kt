package es.penlopjo.kovenav.kove

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import es.penlopjo.kovenav.core.KoveLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The bike is a BLE device that must be paired in the system settings first; its
 * MAC is what [BleClient] needs. Listing the bonded devices lets the rider pick the
 * Kove TBox by name instead of typing a MAC, which is the main friction today.
 */
object BleBonds {

    /** One paired Bluetooth device, tagged when its name looks like a Kove TBox. */
    data class BondedDevice(val name: String, val mac: String, val isKove: Boolean)

    private val _bonded = MutableStateFlow<List<BondedDevice>>(emptyList())
    val bonded: StateFlow<List<BondedDevice>> = _bonded

    private val _status = MutableStateFlow("Sin detectar. Pulsa «Detectar moto BLE».")
    val status: StateFlow<String> = _status

    /** The Kove TBox among the bonded devices, if the bike is already paired. */
    val koveDevice: BondedDevice? get() = _bonded.value.firstOrNull { it.isKove }

    @SuppressLint("MissingPermission")
    fun refresh(context: Context) {
        val app = context.applicationContext
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED
        ) {
            _status.value = "Falta el permiso BLUETOOTH_CONNECT: concederlo y reintentar."
            KoveLog.add("ble", _status.value)
            return
        }
        val adapter = try {
            app.getSystemService(BluetoothManager::class.java)?.adapter
        } catch (e: Exception) {
            null
        }
        if (adapter == null) {
            _status.value = "El teléfono no tiene Bluetooth."
            return
        }
        if (!adapter.isEnabled) {
            _status.value = "El Bluetooth del teléfono está apagado. Enciéndelo y reintentar."
            return
        }
        val devices = try {
            adapter.bondedDevices.map { d ->
                val name = d.name ?: "?"
                BondedDevice(name, d.address, isKove = looksKove(name))
            }.sortedBy { !it.isKove }
        } catch (e: SecurityException) {
            _status.value = "Bluetooth denegado: ${e.message}"
            emptyList()
        } catch (e: Exception) {
            _status.value = "Lectura de dispositivos fallida: ${e.message}"
            emptyList()
        }
        _bonded.value = devices
        _status.value = when {
            devices.none() -> "No hay dispositivos Bluetooth registrados. Registra la moto en " +
                "Ajustes Bluetooth primero."
            devices.any { it.isKove } ->
                "Moto registrada: ${devices.first { it.isKove }.name} · ${devices.first { it.isKove }.mac}"
            else -> "${devices.size} dispositivo(s) registrados, ninguno con nombre Kove/CQKY"
        }
        KoveLog.add("ble", _status.value)
    }

    internal fun looksKove(name: String): Boolean =
        name.startsWith("CQKY", ignoreCase = true) ||
            name.startsWith("KOVE", ignoreCase = true) ||
            name.contains("ThinkerRide", ignoreCase = true)
}
