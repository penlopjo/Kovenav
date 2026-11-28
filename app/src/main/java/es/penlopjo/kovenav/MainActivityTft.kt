package es.penlopjo.kovenav

import android.media.projection.MediaProjectionManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.MirrorPathGate

/**
 * Las puertas del **encaje del espejo** (A36, la lectura del rider del 2026-11-28): el modo de meter la
 * pantalla del teléfono en la TFT. Salen de `MainActivity.kt` (regla dura 9: la
 * puerta de la TFT es una superficie, y la forma Ajustes se espeja con la misma forma que la carta de ruta).
 *
 * **El camino (pintado / espejo) no es una fila de Ajustes.** El rider entra en cada camino por la puerta que
 * ya tiene: `Conexión con la moto` → `Iniciar mirroring` con la pantalla encendida espeja el teléfono, y el
 * pintado compone su cuadro cuando la pantalla duerne. Dos filas `Pintado` / `Espejo` eran dos selectores de
 * algo que el rider no elige, y el campo lo dijo el 2026-11-28 (`la proyección la hace bien` sin tocarlas),
 * así que se eliminaron. El Flow `KoveState.tftPath` sigue siendo el único, y lo escribe el servicio.
 *
 * **La forma Ajustes no se espeja**, así que las claves del prefijo `ajustes/` son de teléfono (norma dura 2,
 * y `tools/ring-keys.ps1` no escanea la forma de menú). doc: `docs/tft-feed.md`, `docs/map-ui.md`.
 */

/** Conserva los modos vigentes y migra el antiguo recorte a pantalla entera sin deformar. */
internal fun MainActivity.loadMirrorFit() {
    val saved = prefs.getString(MainActivity.KEY_MIRROR_MODE, null)
    val mode = MirrorFrame.modeOf(saved)
    KoveState.mirrorMode.value = mode
    if (saved != null && saved != mode) {
        prefs.edit().putString(MainActivity.KEY_MIRROR_MODE, mode).apply()
        KoveLog.add("espejo", "modo anterior $saved cambiado a $mode · ${MirrorPathGate.modeLine(mode)}")
    }
}

/** La puerta del modo de encajar: la línea dice lo que ve el rider. */
internal fun MainActivity.mirrorModeDoor(m: String) {
    require(m in MirrorFrame.modes) { "Modo de encaje desconocido: $m" }
    KoveState.mirrorMode.value = m
    prefs.edit().putString(MainActivity.KEY_MIRROR_MODE, m).apply()
    KoveLog.add("espejo", "modo de encajar: $m · ${MirrorPathGate.modeLine(m)}")
}

/** **La puerta de banco del espejo** (`es.penlopjo.kovenav.DEBUG_TFT_MIRROR`): lanza el diálogo de capturar con
 *  la misma ruta que el dedo del rider (`projectionLauncher` → `KoveRuntime.startMirror` con el resultado).
 *  La puerta del rider (`Iniciar mirroring`) pasa antes por `connectBike`, que pide la red del hotspot de la
 *  moto, y en la mesa de la casa la moto está apagada: `adb` cae a `Ajustes WiFi` del sistema (`com.android
 *  .settings`) y la aceptación nunca llega, así que la display del aspect del teléfono y el encaje no se pueden
 *  medir. Debug (el receiver de banco), con línea propia. */
internal fun MainActivity.benchMirrorDoor() {
    val mgr = getSystemService(MediaProjectionManager::class.java)
    projectionLauncher.launch(mgr.createScreenCaptureIntent())
}
