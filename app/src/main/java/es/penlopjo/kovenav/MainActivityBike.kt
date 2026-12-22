package es.penlopjo.kovenav

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.core.BatteryReader
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.nav.OsmRouter
import es.penlopjo.kovenav.core.TftPreview
import es.penlopjo.kovenav.kove.BleAutoConnect
import es.penlopjo.kovenav.kove.BleBonds
import es.penlopjo.kovenav.kove.QxsMediaBrowserService
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.nav.navigate
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.GpxKml
import es.penlopjo.kovenav.mirror.MirrorService
import es.penlopjo.kovenav.ui.PhoneUi
import es.penlopjo.kovenav.ui.RemoteUiScreen
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.coordPin
import es.penlopjo.kovenav.ui.isManualPin
import es.penlopjo.kovenav.ui.theme.KoveNavTheme
import es.penlopjo.kovenav.ui.theme.KovePanelAlpha
import es.penlopjo.kovenav.wifi.WifiProbe
import es.penlopjo.kovenav.wifi.armBikeConnect
import es.penlopjo.kovenav.wifi.clearJoinLanded
import es.penlopjo.kovenav.wifi.isAutoMirror
import es.penlopjo.kovenav.wifi.openWifiSettings
import es.penlopjo.kovenav.wifi.selectSavedBike
import es.penlopjo.kovenav.wifi.setAutoMirror
import es.penlopjo.kovenav.wifi.start
import es.penlopjo.kovenav.wifi.stop
import es.penlopjo.kovenav.wifi.suggestJoin

/**
 * Phone UI: find the bike hotspot, search destinations, build the route, start /
 * stop mirroring to the Kove TFT and watch the link status. The heavy work lives in
 * [es.penlopjo.kovenav.mirror.MirrorService] and the Navigation SDK controller;
 * this activity only drives them.
 */

/**
 * **La moto, sola.** Sale de `MainActivity.kt` por la regla dura 9 de AGENTS.md: «Conectar moto» / «Iniciar
 * mirroring» es la **misma** puerta en las dos superficies (para que no puedan divergir), y la última
 * ubicación del teléfono es la semilla del arranque. La actividad queda para el ciclo de vida y el `KeyEvent`
 * del mando.
 */
/**
 * The «Conectar moto» / «Iniciar mirroring» action, shared by both screens so
 * they cannot drift: the bike hotspot first, because Android only joins a network
 * through a suggestion the rider has approved, then the mirroring service, which needs
 * the phone inside `CQKY_…` for the TFT to reach the TCP ports. Starting the service
 * outside the hotspot only produces a log line saying the TFT never opened port 17818.
 *
 * The four steps are the rule of `WifiProbe.connectStepOf`, written in core. The rider's
 * point is the middle one: with the bike WiFi **saved** and in range, the **app selects the
 * network itself** (`WifiProbe.selectSavedBike`) and connects, so the rider never goes back
 * to the WiFi picker, which asks for a password the phone already has. The press arms the
 * mirroring, so landing inside starts the service and the rider presses **once**, not twice.
 */
internal fun MainActivity.connectBike(mac: String, ssid: String) {
    val m = mac.trim()
    val s = ssid.trim()
    prefs.edit { putString(MainActivity.KEY_MAC, m) }
    // The SSID has one writer (`WifiProbe.saveBikeSsid`), so the Flow, the prefs and the
    // log line cannot drift.
    if (s.isNotEmpty()) WifiProbe.saveBikeSsid(this, s)
    val bike = WifiProbe.networks.value.firstOrNull { it.connected && it.bikeHotspot }
    val saved = WifiProbe.savedSsid.value
    val target = s.ifEmpty { saved }
    // The cache of this phone is often empty (`El sistema no deja escanear desde la app`), y eso
    // **no** es "la moto está fuera de rango": `UNKNOWN` deja que la app pida la red guardada.
    val scan = WifiProbe.scanStateOf(target, WifiProbe.networks.value)
    when (WifiProbe.connectStepOf(bike?.ssid.orEmpty(), saved, s, scan)) {
        WifiProbe.ConnectStep.MIRROR -> {
            KoveLog.add("conectar", "dentro del hotspot ${bike?.ssid} · IP ${bike?.phoneIp}: mirroring")
            KoveRuntime.startMirror(this, m, bike?.ssid.orEmpty())
        }
        WifiProbe.ConnectStep.JOIN_SAVED -> {
            // The press may type nothing (the root button uses what the app knows): the SSID to join is
            // the saved one, and the app **picks it itself** (`selectSavedBike`): suggestion without
            // asking + the current network dropped, so Android associates to the bike. Ajustes WiFi is
            // never opened for a network the phone has the password of.
            KoveLog.add(
                "conectar",
                "$target está guardada y a la vista: la app la selecciona desde la propia app y conecta, " +
                    "sin abrir Ajustes WiFi, y el mirroring arranca al entrar (una sola pulsación)",
            )
            WifiProbe.armBikeConnect(m, target)
            WifiProbe.selectSavedBike(this, target)
            WifiProbe.refresh(this)
        }
        WifiProbe.ConnectStep.NOT_IN_RANGE -> {
            // Saved, not seen: the app does not drop the current WiFi, because nothing to join means
            // the phone offline in the middle of a route. The door is the TBox on, then the same press.
            KoveLog.add(
                "conectar",
                "$target está guardada pero no está al alcance: la app no cambia de WiFi, enciende la " +
                    "TBox y pulsa Conectar; Ajustes WiFi es la última puerta",
            )
            WifiProbe.openWifiSettings(this)
            WifiProbe.refresh(this)
        }
        WifiProbe.ConnectStep.PICK_NETWORK -> {
            KoveLog.add(
                "conectar",
                "no hay WiFi guardado para $s: se manda la sugerencia y se abre Ajustes WiFi " +
                    "(elige la red y escribe la contraseña), y al estar dentro vuelve a pulsar",
            )
            if (s.isNotEmpty()) WifiProbe.suggestJoin(this, s, autoJoin = false)
            WifiProbe.openWifiSettings(this)
            WifiProbe.refresh(this)
        }
    }
}

internal fun MainActivity.loadAutoConnect() {
    KoveState.autoConnect.value = prefs.getBoolean(BleAutoConnect.KEY_AUTO_CONNECT, BleAutoConnect.DEFAULT_ENABLED)
}

internal fun MainActivity.toggleAutoConnect() {
    val on = !KoveState.autoConnect.value
    prefs.edit { putBoolean(BleAutoConnect.KEY_AUTO_CONNECT, on) }
    BleAutoConnect.setEnabled(this, on)
}

internal fun MainActivity.startBikeWatch() {
    WifiProbe.start(this)
    BleBonds.refresh(this)
    BleAutoConnect.start(this)
    val autoMac = intent?.getStringExtra(BleAutoConnect.EXTRA_AUTO_MAC)
    if (!autoMac.isNullOrBlank()) {
        intent?.removeExtra(BleAutoConnect.EXTRA_AUTO_MAC)
        BleAutoConnect.triggerFromLaunch(this, autoMac)
    }
}

internal fun MainActivity.stopBikeWatch() {
    BleAutoConnect.stop()
    WifiProbe.stop(this)
}

internal fun MainActivity.fetchLastLocation() {
    if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        != PackageManager.PERMISSION_GRANTED
    ) {
        return
    }
    LocationServices.getFusedLocationProviderClient(this)
        .lastLocation
        .addOnSuccessListener { loc ->
            if (loc != null) {
                lastLocation = LatLng(loc.latitude, loc.longitude)
                KoveLog.add("loc", "Last location ${loc.latitude} ${loc.longitude}")
            }
        }
}
