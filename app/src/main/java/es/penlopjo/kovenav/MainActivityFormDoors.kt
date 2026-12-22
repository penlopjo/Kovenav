package es.penlopjo.kovenav

import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.core.net.toUri
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.wifi.WifiProbe
import es.penlopjo.kovenav.wifi.armBikeConnect
import es.penlopjo.kovenav.wifi.openWifiSettings
import es.penlopjo.kovenav.wifi.selectSavedBike
import es.penlopjo.kovenav.wifi.suggestJoin

/**
 * Puertas de la forma del menú que no son de Ajustes ni de ruta: entrar en la red de la moto,
 * el dictado de voz, la captura de la pantalla del teléfono y las páginas de acceso especial
 * que el rider concede una vez. Divorciadas de `MainActivity.kt` por la norma dura 9: el cuerpo
 * y las líneas de log se mueven palabra por palabra.
 */

internal fun MainActivity.joinNetworkDoor(ssid: String) {
    // La fila usa la misma puerta de `Conectar`: la red **guardada** la selecciona la app
    // (sugerencia sin preguntar + red actual soltada, y el mirroring arranca al entrar), y
    // la red sin guardar es la que tiene que pedir la contraseña al sistema.
    val saved = ssid == WifiProbe.savedSsid.value
    if (saved) {
        WifiProbe.armBikeConnect(prefs.getString(MainActivity.KEY_MAC, "").orEmpty(), ssid)
        WifiProbe.selectSavedBike(this, ssid)
    } else {
        WifiProbe.suggestJoin(this, ssid, autoJoin = false)
        WifiProbe.openWifiSettings(this)
    }
    WifiProbe.refresh(this)
}

internal fun MainActivity.voiceSearchDoor() {
    try {
        voiceLauncher.launch(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                )
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES"),
        )
    } catch (e: Exception) {
        KoveLog.add("voz", "el teléfono no tiene reconocimiento de voz: ${e.message}")
    }
}

internal fun MainActivity.capturePhoneDoor(mac: String, ssid: String) {
    pendingMac = mac.trim()
    pendingSsid = ssid.trim()
    KoveLog.add("espejo", "reflejar el móvil: se pide la captura de pantalla")
    projectionLauncher.launch(getSystemService(MediaProjectionManager::class.java).createScreenCaptureIntent())
}

internal fun MainActivity.requestOverlayDoor() {
    val intent = Intent(
        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
        "package:$packageName".toUri(),
    )
    overlayLauncher.launch(intent)
}

// Special access pages the rider grants once (media reader, caller reader).
internal fun MainActivity.openAccessibilityDoor() {
    try {
        startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (e: Exception) {
        KoveLog.add("perm", "abrir ajustes de accesibilidad falló: ${e.message}")
    }
}

internal fun MainActivity.openNotificationAccessDoor() {
    try {
        startActivity(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (e: Exception) {
        KoveLog.add("perm", "abrir acceso a notificaciones falló: ${e.message}")
    }
}