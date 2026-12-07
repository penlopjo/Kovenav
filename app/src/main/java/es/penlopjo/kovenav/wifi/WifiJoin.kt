package es.penlopjo.kovenav.wifi

import android.content.Context
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSuggestion
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RemoteUiFocus
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * **La puerta de unirse al hotspot de la moto, sola.** Sale de `WifiProbe.kt` por la regla dura 9 de
 * AGENTS.md, y por la norma dura 5: el armado (`armBikeConnect`), la caída del enlace (`disarmBikeConnect`),
 * la red guardada (`selectSavedBike`) y la sugerencia al sistema (`suggestJoin`) escriben la palabra que el
 * rider lee, y viven juntas.
 *
 * **La regla que se conserva:** el SSID de la moto se guarda una sola vez (`saveBikeSsid`, la única puerta
 * que escribe la pref), y el sistema sólo puede unirse a una red **guardada**: la app no lee las redes
 * configuradas (API de device-owner), así que la pref es el único conocimiento de «está guardada».
 */
internal fun WifiProbe.armBikeConnect(mac: String, ssid: String) {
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
        delay(WifiProbe.ARM_TIMEOUT_MS)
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

/**
 * El auto-join no se rinde al primer intento: Android puede tardar en aceptar la sugerencia
 * (o marcar el hotspot sin internet como no deseado y soltarlo). Mientras el móvil no vuelva
 * al hotspot de la moto, se vuelve a sugerir cada [WifiProbe.JOIN_RETRY_MS] hasta
 * [WifiProbe.JOIN_RETRY_MAX] veces; al entrar o al agotarse, se para y deja la línea de campo.
 */
internal fun WifiProbe.startJoinRetry(app: Context, ssid: String) {
    stopJoinRetry()
    joinRetryJob = scope.launch {
        var tries = 0
        while (isActive && tries < WifiProbe.JOIN_RETRY_MAX) {
            delay(WifiProbe.JOIN_RETRY_MS)
            tries++
            if (insideBikeHotspot) {
                stopJoinRetry()
                return@launch
            }
            resuggestBike(app, ssid)
        }
        if (isActive) {
            publish(
                "Sigo fuera de $ssid tras $tries reintentos: la contraseña no está en el móvil. " +
                    "Ajustes WiFi: pulsa la red de la moto y acepta unirse.",
            )
            stopJoinRetry()
        }
    }
}

internal fun WifiProbe.stopJoinRetry() {
    joinRetryJob?.cancel()
    joinRetryJob = null
}

/** The UI took the arm and started the TFT service. */
internal fun WifiProbe.clearJoinLanded() {
    _joinLanded.value = null
    disarmBikeConnect("el servicio TFT arrancó")
}

internal fun WifiProbe.disarmBikeConnect(reason: String) {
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
internal fun WifiProbe.selectSavedBike(
    context: Context,
    ssid: String,
    bypassScanCheck: Boolean = false,
): Boolean {
    val app = context.applicationContext
    val s = ssid.trim()
    val saved = savedBikeSsid(app)
    val scan = scanStateOf(s, _networks.value)
    when (selectGateOf(s, saved, scan)) {
        WifiProbe.SelectGate.NOT_SAVED -> {
            KoveLog.add(
                "conectar",
                if (s.isEmpty()) "el móvil no tiene la WiFi de la moto guardada: la app no puede elegir red"
                else "$s no es la WiFi guardada de la moto ($saved): la app no cambia de red",
            )
            return false
        }
        WifiProbe.SelectGate.NOT_VISIBLE -> {
            if (!bypassScanCheck) {
                KoveLog.add("conectar", "la WiFi guardada $s no está al alcance: la app no suelta la red actual")
                return false
            }
            KoveLog.add("conectar", "BLE detectado: se pide la WiFi guardada $s sin esperar al caché de escaneo")
        }
        WifiProbe.SelectGate.PICK -> Unit
    }
    if (scan == WifiProbe.ScanState.UNKNOWN) {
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
internal fun resuggestBike(app: Context, ssid: String) {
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
internal fun WifiProbe.suggestJoin(context: Context, ssid: String, autoJoin: Boolean = false) {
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
