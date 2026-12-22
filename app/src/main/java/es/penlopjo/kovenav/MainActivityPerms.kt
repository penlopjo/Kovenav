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
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognizerIntent
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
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
 * **Los permisos, solos.** Sale de `MainActivity.kt` por la regla dura 9 de AGENTS.md: la puerta de los
 * permisos (ubicación, notificaciones, overlay) y su refresco escriben la palabra que el rider lee en
 * Ajustes, y la actividad queda para el ciclo de vida.
 */
internal fun MainActivity.requestPermissions() {
    val wanted = mutableListOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION,
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.BLUETOOTH_SCAN,
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        wanted += Manifest.permission.POST_NOTIFICATIONS
        wanted += Manifest.permission.NEARBY_WIFI_DEVICES
    }
    grantMissing(wanted)
}

/** Settings screen rows call this with the permission list of each row. */
internal fun MainActivity.grantMissing(perms: List<String>) {
    val missing = perms.filter {
        ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
    }
    refreshPerms()
    if (missing.isNotEmpty()) permissionLauncher.launch(missing.toTypedArray())
}

/** Snapshot of the runtime permissions the settings screen shows. */
internal fun MainActivity.refreshPerms() {
    KoveState.permsLoc.value = isGranted(Manifest.permission.ACCESS_FINE_LOCATION)
    KoveState.permsBgLoc.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        isGranted(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
    } else {
        true
    }
    KoveState.permsBle.value =
        isGranted(Manifest.permission.BLUETOOTH_CONNECT) && isGranted(Manifest.permission.BLUETOOTH_SCAN)
    if (KoveState.permsBle.value) es.penlopjo.kovenav.kove.BleAutoConnect.start(this)
    KoveState.permsNotif.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        isGranted(Manifest.permission.POST_NOTIFICATIONS) &&
            isGranted(Manifest.permission.NEARBY_WIFI_DEVICES)
    } else {
        true
    }
    KoveState.batteryUnrestricted.value =
        getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(packageName) == true
    maybeRequestBatteryExemption()
}

internal fun MainActivity.requestBatteryUnrestricted() {
    try {
        startActivity(
            Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                "package:$packageName".toUri(),
            ),
        )
    } catch (_: Exception) {
        try {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        } catch (e: Exception) {
            KoveLog.add("perm", "no se pudo abrir optimización de batería: ${e.message}")
        }
    }
}

private const val KEY_BATTERY_PROMPTED = "battery_prompted"

/**
 * Puerta única al arrancar: pedir al sistema eximir la app de la optimización de batería para que
 * Doze/MIUI no suspenda el BLE (manillar) ni el auto-join del hotspot con la pantalla apagada.
 * Se pregunta **una sola vez**; si el rider ya la eximió, no se vuelve a molestar.
 */
internal fun MainActivity.maybeRequestBatteryExemption() {
    val p = PreferenceManager.getDefaultSharedPreferences(this)
    if (p.getBoolean(KEY_BATTERY_PROMPTED, false)) return
    p.edit { putBoolean(KEY_BATTERY_PROMPTED, true) }
    val unrestricted = getSystemService(PowerManager::class.java)
        ?.isIgnoringBatteryOptimizations(packageName) == true
    if (!unrestricted) requestBatteryUnrestricted()
}

internal fun MainActivity.openAppSettings() {
    try {
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                "package:$packageName".toUri(),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (e: Exception) {
        KoveLog.add("perm", "no se pudieron abrir los ajustes de la app: ${e.message}")
    }
}

internal fun MainActivity.isGranted(perm: String) =
    ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
