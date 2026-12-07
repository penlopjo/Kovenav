package es.penlopjo.kovenav.wifi

import android.content.Context
import androidx.preference.PreferenceManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.publishConnectionSummary

/**
 * **El mirroring automático con el hotspot de la moto, solo.** Sale de `WifiProbe.kt` por la regla dura 9
 * de AGENTS.md: la regla de que la moto aparezca y el mirroring se arme sola es una regla de estado, y su
 * línea de campo vive aquí. La mesa de estado (`autoMirror`, `lastBike`) sigue siendo del probe.
 */
internal fun WifiProbe.setAutoMirror(on: Boolean) {
    if (autoMirror == on) return
    autoMirror = on
    KoveState.autoMirror.value = on
    KoveLog.add("wifi", "auto-mirroring ${if (on) "activado" else "desactivado"}")
}

internal fun WifiProbe.isAutoMirror(): Boolean = autoMirror


/**
 * The bike hotspot has **no internet**, so Android marks it unwanted and drops it
 * (in the field logcat: `CMD_UNWANTED_NETWORK "CQKY_…"` at 22:17:52 and
 * `NETWORK_DISCONNECTION_EVENT` at 22:20:13, 1 s before the video `Broken pipe`).
 * Leaving the hotspot is the end of the mirroring: the TFT cannot reach the phone.
 * Re-sending the suggestion asks the system to join it again; the app cannot join a
 * network silently, so this is the door that exists.
 */
internal fun WifiProbe.maybeAutoMirror(app: Context, bike: WifiNetwork?) {
    // Leaving the bike hotspot: the TFT cannot reach the phone, so the mirroring
    // service is useless and the ports are on an interface with no TFT.
    if (bike == null || !bike.connected) {
        val gone = lastBike
        if (gone != null) {
            resuggestBike(app, gone)
            // No se rinde al primer intento: se vuelve a sugerir hasta volver a entrar.
            startJoinRetry(app, gone)
            publishConnectionSummary()
            if (KoveState.serviceRunning.value) {
                publish("Saliste del hotspot $gone: el mirroring se para")
                KoveRuntime.stopMirror(app)
            }
        }
        lastBike = null
        return
    }
    // Dentro del hotspot: el reintento ya no tiene nada que sugerir.
    stopJoinRetry()
    publishConnectionSummary()
    val firstTime = lastBike != bike.ssid
    lastBike = bike.ssid
    val armed = armedSsid.isNotEmpty() && armedSsid == bike.ssid
    if (KoveState.serviceRunning.value) {
        if (armed) disarmBikeConnect("el mirroring ya está en marcha en ${bike.ssid}")
        return
    }
    if (!autoMirror && !armed) return
    val prefs = PreferenceManager.getDefaultSharedPreferences(app)
    val mac = armedMac.ifEmpty { prefs.getString(WifiProbe.KEY_MAC, "").orEmpty() }
    val ssid = prefs.getString(WifiProbe.KEY_SSID, "").orEmpty()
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
            publish("Entraste en el hotspot ${bike.ssid}: arranca la pantalla TFT")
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
