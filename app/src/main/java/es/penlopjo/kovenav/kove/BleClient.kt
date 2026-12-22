package es.penlopjo.kovenav.kove

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.publishConnectionSummary
import es.penlopjo.kovenav.core.Telemetry
import java.util.LinkedList
import java.util.UUID
import org.json.JSONObject

/**
 * BLE link to the Kove TBox: handshake, clock sync, mirroring flags and the 5 s
 * heartbeat. JSON writes are paced (~150 ms) because the TFT drops packets that
 * arrive too fast.
 */
class BleClient(private val context: Context) {
    companion object {
        val SERVICE_UUIDS = listOf(
            UUID.fromString("0000e0ff-3c17-d293-8e48-14fe2e4da212"),
            UUID.fromString("0000e0ff-3c17-d293-8e48-14fe2e4da213"),
            UUID.fromString("0000e0ff-3e17-d293-8e48-14fe2e4da212"),
            UUID.fromString("0000e0ff-4017-d293-8e48-14fe2e4da212"),
        )
        val WRITE_CHAR_UUID = UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb")
        val NOTIFY_CHAR_UUID = UUID.fromString("0000ffe2-0000-1000-8000-00805f9b34fb")
        val CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        const val TARGET_MTU = 512
        const val HEARTBEAT_MS = 5000L
        const val WRITE_PACE_MS = 150L
        const val MAX_RECONNECT_DELAY_MS = 16000L
    }

    private val handler = Handler(Looper.getMainLooper())
    private val queue = LinkedList<ByteArray>()
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null
    private var handshakeStarted = false
    private var targetMac: String = ""
    private var adapterReceiver: BroadcastReceiver? = null
    private var draining = false
    private var reconnectAttempt = 0
    private var stopping = false

    @Volatile var isConnected = false
        private set

    private var onJson: (String) -> Unit = { }

    init {
        onJson = ::defaultJsonHandler
    }

    /** Called once the TFT confirms pairing (result == 1) so mirroring can start. */
    var onMirrorRequested: (() -> Unit)? = null

    private val heartbeat = object : Runnable {
        override fun run() {
            if (isConnected) {
                sendJson(KoveProtocol.bleHeartbeat())
                handler.postDelayed(this, HEARTBEAT_MS)
            }
        }
    }

    private val reconnectRunnable = Runnable {
        if (!stopping && !isConnected) {
            // Red de seguridad: si hay moto Kove enlazada, la reconexión va a ella y no al
            // targetMac obsoleto (p. ej. unos auriculares guardados por error). La caché de
            // enlazados la refresca resolveBikeMac cuando actúa el auto-conectar.
            val kove = BleBonds.koveDevice?.mac?.trim()?.uppercase().orEmpty()
            val mac = kove.ifEmpty { targetMac }
            if (mac.isNotEmpty()) {
                KoveLog.add("BLE: reconnecting to $mac")
                connect(mac)
            }
        }
    }

    fun connect(mac: String) {
        stopping = false
        reconnectAttempt = 0
        targetMac = mac
        KoveState.bleMac.value = mac
        registerAdapterReceiver()
        doConnect(mac)
    }

    /**
     * El adaptador Bluetooth puede apagarse (a mano o por MIUI) y entonces [doConnect] sólo puede
     * desistir: sin esto, al reencenderlo el BLE quedaba `off` para siempre. Este receiver escucha
     * [BluetoothAdapter.ACTION_STATE_CHANGED] y, al pasar el adaptador a [BluetoothAdapter.STATE_ON],
     * relanza la reconexión al MAC guardado. Se registra con [ContextCompat.RECEIVER_NOT_EXPORTED]
     * porque el objetivo es Android 13+ (broadcast de sistema, ninguna app externa lo envía).
     */
    private fun registerAdapterReceiver() {
        if (adapterReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != BluetoothAdapter.ACTION_STATE_CHANGED) return
                val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                if (state != BluetoothAdapter.STATE_ON) return
                KoveLog.add("BLE: adapter turned on")
                if (!stopping && !isConnected && targetMac.isNotEmpty()) {
                    reconnectAttempt = 0
                    connect(targetMac)
                }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        adapterReceiver = receiver
    }

    private fun unregisterAdapterReceiver() {
        adapterReceiver?.let {
            try { context.unregisterReceiver(it) } catch (_: Exception) {}
        }
        adapterReceiver = null
    }

    fun disconnect() {
        stopping = true
        unregisterAdapterReceiver()
        handler.removeCallbacks(reconnectRunnable)
        handler.removeCallbacks(heartbeat)
        handler.removeCallbacks(drainRunnable)
        queue.clear()
        draining = false
        closeGatt()
        isConnected = false
        KoveState.bleConnected.value = false
        KoveLog.add("BLE: disconnected")
    }

    fun sendJson(json: JSONObject) = sendRaw(json.toString().toByteArray(Charsets.UTF_8))

    fun sendRaw(bytes: ByteArray) {
        synchronized(queue) { queue.add(bytes) }
        handler.post { startDrainer() }
    }

    private fun startDrainer() {
        if (!draining && queue.isNotEmpty()) {
            draining = true
            handler.post(drainRunnable)
        }
    }

    private val drainRunnable = object : Runnable {
        override fun run() {
            val payload = synchronized(queue) { if (queue.isEmpty()) null else queue.removeFirst() }
            if (payload == null) {
                draining = false
                return
            }
            writePayload(payload)
            if (queue.isNotEmpty()) {
                handler.postDelayed(this, WRITE_PACE_MS)
            } else {
                draining = false
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun writePayload(payload: ByteArray) {
        val g = gatt
        val c = writeChar
        if (g == null || c == null) {
            KoveLog.add("BLE: not ready, packet dropped (${payload.size} B)")
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(
                    c, payload, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE,
                )
            } else {
                @Suppress("DEPRECATION")
                run {
                    c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    c.value = payload
                    g.writeCharacteristic(c)
                }
            }
        } catch (e: SecurityException) {
            KoveLog.add("BLE: write permission denied: ${e.message}")
        } catch (e: Exception) {
            KoveLog.add("BLE: write failed: ${e.message}")
            // Re-queue so the packet is not lost on a transient failure.
            synchronized(queue) { queue.addFirst(payload) }
        }
    }

    fun hasPermissions(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun doConnect(mac: String) {
        closeGatt()
        if (!hasPermissions()) {
            KoveLog.add("BLE: BLUETOOTH_CONNECT not granted")
            return
        }
        val adapter = try {
            BluetoothAdapter.getDefaultAdapter()
        } catch (e: SecurityException) {
            KoveLog.add("BLE: adapter denied: ${e.message}")
            null
        }
        if (adapter == null) {
            KoveLog.add("BLE: no adapter")
            return
        }
        if (!adapter.isEnabled) {
            KoveLog.add("BLE: adapter disabled on the phone")
            return
        }
        val device = try {
            adapter.getRemoteDevice(mac)
        } catch (e: Exception) {
            KoveLog.add("BLE: invalid MAC '$mac' (${e.message})")
            return
        }
        try {
            KoveLog.add("BLE: connecting to $mac")
            gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        } catch (e: Exception) {
            KoveLog.add("BLE: connectGatt failed: ${e.message}")
            scheduleReconnect()
        }
    }

    @SuppressLint("MissingPermission")
    private fun closeGatt() {
        val g = gatt
        try { g?.disconnect() } catch (_: Exception) {}
        try { g?.close() } catch (_: Exception) {}
        gatt = null
        writeChar = null
        notifyChar = null
    }

    private fun scheduleReconnect() {
        if (stopping) return
        val delay = bleReconnectDelayMs(reconnectAttempt)
        reconnectAttempt++
        KoveLog.add("BLE: retry in ${delay / 1000} s (attempt $reconnectAttempt)")
        handler.removeCallbacks(reconnectRunnable)
        handler.postDelayed(reconnectRunnable, delay)
    }

    @SuppressLint("MissingPermission")
    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                KoveLog.add("BLE: GATT error status=$status newState=$newState")
                markDisconnected()
                scheduleReconnect()
                return
            }
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                KoveLog.add("BLE: connected, requesting MTU $TARGET_MTU")
                // El manillar es el control en carretera: pide el enlace de prioridad alta para
                // que la tecla llegue viva y el enlace aguante mejor la distancia.
                try {
                    g.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                } catch (e: Exception) {
                    KoveLog.add("BLE: connection priority request failed: ${e.message}")
                }
                publishConnectionSummary()
                val requested = try {
                    g.requestMtu(TARGET_MTU)
                } catch (e: Exception) {
                    KoveLog.add("BLE: MTU request failed: ${e.message}")
                    false
                }
                if (!requested) discoverServices(g)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                KoveLog.add("BLE: disconnected by peer")
                publishConnectionSummary()
                markDisconnected()
                scheduleReconnect()
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            KoveLog.add("BLE: MTU=$mtu (status=$status)")
            discoverServices(g)
        }

        private fun discoverServices(g: BluetoothGatt) {
            try {
                g.discoverServices()
            } catch (e: Exception) {
                KoveLog.add("BLE: service discovery failed: ${e.message}")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                KoveLog.add("BLE: discovery status=$status")
                markDisconnected()
                scheduleReconnect()
                return
            }
            logGattMap(g)
            val found = g.services
                .firstOrNull { s ->
                    s.getCharacteristic(WRITE_CHAR_UUID) != null &&
                        s.getCharacteristic(NOTIFY_CHAR_UUID) != null
                }
            if (found == null) {
                KoveLog.add("BLE: no Kove (ThinkerRide) service. Found: " +
                    g.services.joinToString { it.uuid.toString() })
                markDisconnected()
                scheduleReconnect()
                return
            }
            writeChar = found.getCharacteristic(WRITE_CHAR_UUID)
            notifyChar = found.getCharacteristic(NOTIFY_CHAR_UUID)
            KoveLog.add("BLE: Kove service ${found.uuid}")
            // Sonda: suscribirse a TODAS las notify/indicate de todos los servicios, no sólo a la
            // ffe2 del servicio Kove, para ver por dónde llega de verdad el mando del manillar.
            handshakeStarted = false
            for (s in g.services) {
                for (c in s.characteristics) {
                    if (isNotifyChar(c)) enableNotifications(g, c)
                }
            }
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            if (descriptor.uuid != CCCD_UUID) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                KoveLog.add("BLE: CCCD write failed status=$status")
                markDisconnected()
                scheduleReconnect()
                return
            }
            if (handshakeStarted) return  // sonda: los CCCD extra sólo observan, no relanzan el handshake
            handshakeStarted = true
            KoveLog.add("BLE: notifications enabled, handshake started")
            isConnected = true
            reconnectAttempt = 0
            KoveState.bleConnected.value = true
            sendHandshake()
            handler.postDelayed(heartbeat, HEARTBEAT_MS)
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            val text = String(characteristic.value, Charsets.UTF_8)
            // Sonda: el UUID de origen de cada notify, para saber por dónde sale el mando del manillar.
            KoveLog.add("BLE <- [${characteristic.uuid}] ${text.take(160)}")
            handleJson(text)
        }
    }

    @SuppressLint("MissingPermission")
    private fun enableNotifications(g: BluetoothGatt, char: BluetoothGattCharacteristic) {
        try {
            g.setCharacteristicNotification(char, true)
            val cccd = char.getDescriptor(CCCD_UUID)
            if (cccd != null) {
                val indicate = (char.properties and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
                cccd.value = if (indicate) BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
                    else BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(cccd)
            } else {
                KoveLog.add("BLE: no CCCD on notify characteristic")
            }
        } catch (e: Exception) {
            KoveLog.add("BLE: enable notifications failed: ${e.message}")
        }
    }

    /** Sonda: letras de propiedades de una característica (R read, W write, w write-no-resp,
     *  N notify, I indicate), para volcar el mapa GATT en el log. */
    private fun charProps(c: BluetoothGattCharacteristic): String {
        val p = c.properties
        val sb = StringBuilder()
        if ((p and BluetoothGattCharacteristic.PROPERTY_READ) != 0) sb.append('R')
        if ((p and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) sb.append('W')
        if ((p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) sb.append('w')
        if ((p and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) sb.append('N')
        if ((p and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) sb.append('I')
        return sb.toString()
    }

    private fun isNotifyChar(c: BluetoothGattCharacteristic): Boolean {
        val p = c.properties
        return (p and BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0 ||
            (p and BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0
    }

    /** Sonda: vuelca el mapa GATT completo (servicio -> características + propiedades). */
    private fun logGattMap(g: BluetoothGatt) {
        KoveLog.add("BLE: GATT map · ${g.services.size} servicios")
        for (s in g.services) {
            val chars = s.characteristics.joinToString {
                "${it.uuid.toString().substring(4, 8)}[${charProps(it)}]"
            }
            KoveLog.add("BLE:   svc ${s.uuid} -> $chars")
        }
    }

    @SuppressLint("MissingPermission")
    private fun markDisconnected() {
        isConnected = false
        handshakeStarted = false
        KoveState.bleConnected.value = false
        handler.removeCallbacks(heartbeat)
        try { gatt?.close() } catch (_: Exception) {}
        if (gatt != null) {
            gatt = null
            writeChar = null
            notifyChar = null
        }
    }

    /**
     * The Kove handshake sequence: pairing, version, language, clock sync, then the
     * mirroring + DVR flags once the TFT confirms pairing.
     */
    private fun sendHandshake() {
        sendJson(KoveProtocol.pairRequest())
        sendJson(KoveProtocol.versionRequest())
        sendJson(KoveProtocol.languageRequest())
        sendJson(KoveProtocol.clockSync(-1))
        sendJson(KoveProtocol.clockSync(0))
        sendJson(KoveProtocol.carInfo())
    }

    /** Firmware version already logged, so it is named once (the TFT repeats telemetry). */
    private var lastVersionLogged: String = ""

    private fun handleJson(text: String) {
        onJson(text)
        val json = try { JSONObject(text) } catch (_: Exception) { null }
        if (json == null) return
        val msgId = json.optInt("msg_id")
        val func = json.optString("func")
        val act = json.optString("act")
        KoveLog.add("BLE <- $text")

        // Name the firmware version as soon as it arrives (item 6 of msg_id 10 or any other msg_id),
        // so the field can identify the TFT without digging through the raw messages. Once per version.
        val ver = json.optString("version", "")
        if (ver.isNotEmpty() && ver != lastVersionLogged) {
            lastVersionLogged = ver
            KoveLog.add("BLE: firmware TFT '$ver'")
        }

        if (msgId == 27 && func == "PAIR" && act == "send_pairresult" && json.optInt("result") == 1) {
            KoveLog.add("BLE: pair confirmed, enabling mirroring flags")
            sendJson(KoveProtocol.mirrorFlag())
            sendJson(KoveProtocol.dvrFlag())
            onMirrorRequested?.invoke()
        }
        if (msgId == 10) parseTelemetry(json)
    }

    /**
     * The dashboard reports bike data as `msg_id` 10 with an `item` number: 1 trip
     * (current/max/average), 2 odometer + trip, 3 tyre pressure / oil / endurance,
     * 6 firmware version, 11 capabilities. Fields are not always present, so the
     * previous value is kept when a field is missing.
     */
    private fun parseTelemetry(json: JSONObject) {
        val bike = KoveState.bike.value
        KoveState.bike.value = when (json.optInt("item", -1)) {
            1 -> bike.copy(
                tripCurrent = json.optInt("current", bike.tripCurrent),
                tripMax = json.optInt("max", bike.tripMax),
                tripAvg = json.optInt("average", bike.tripAvg),
            )
            2 -> bike.copy(
                odometer = json.optInt("total", bike.odometer),
                trip = json.optInt("subtotal", bike.trip),
            )
            3 -> bike.copy(
                tirePressure = json.optInt("tire_pressure", bike.tirePressure),
                remainingOil = json.optInt("remaining_oil", bike.remainingOil),
                endurance = json.optInt("endurance", bike.endurance),
                // Todo T1.3: la hora de la lectura de autonomía. Sólo cuando el campo viene en el
                // mensaje: si falta, se conserva la lectura vieja **y su hora** (una lectura sin
                // hora nueva no se vuelve vigente).
                enduranceAt = if (json.has("endurance")) System.currentTimeMillis() else bike.enduranceAt,
            )
            6 -> bike.copy(version = json.optString("version", bike.version))
            11 -> bike.copy(wifiFeature = json.optInt("wifi", bike.wifiFeature))
            else -> bike
        }
        // **La puerta es audible** (norma dura 5): la lectura de la cabecera que la carta pinta se nombra en la
        // lengua de la carta, así que en campo se ve si `Aut`/`Comb` entraron y cuándo. Solo `item` 3 (autonomía y
        // litros), y solo cuando la lectura pinta cambia.
        if (json.optInt("item", -1) == 3) {
            val now = KoveState.bike.value
            if (now.endurance != bike.endurance || now.remainingOil != bike.remainingOil) {
                KoveLog.add(
                    "telemetría",
                    "cabecera: Aut ${Telemetry.rangeLabel(Telemetry.rangeOf(now))} · Comb " +
                        "${Telemetry.fuelLabel(Telemetry.fuelOf(now))} · presión ${now.tirePressure}",
                )
            }
        }
    }

    /** Handlebar remote buttons from the TFT (ESC / ENTER / UP / DOWN). */
    private fun defaultJsonHandler(text: String) {
        HandlebarKeyManager.processJson(text)
    }
}

/**
 * BLE reconnect backoff: 1 s, 2 s, 4 s, 8 s on attempts 0..3, capped at
 * [BleClient.MAX_RECONNECT_DELAY_MS] (16 s) from attempt 4 on. Pure formula, split out so a JVM
 * test pins the sequence without a GATT stack (P1: extract reconnect rules into testable units).
 */
internal fun bleReconnectDelayMs(attempt: Int): Long =
    minOf(1000L shl attempt.coerceAtMost(4), BleClient.MAX_RECONNECT_DELAY_MS)
