package es.penlopjo.kovenav

import android.media.projection.MediaProjectionManager
import androidx.core.content.edit
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorFrame
import es.penlopjo.kovenav.core.MirrorPathGate

/**
 * Las puertas del **encaje del espejo** (A36, la lectura del rider del 2026-11-28): el modo de meter la
 * pantalla del teléfono en la TFT. Salen de `MainActivity.kt` (regla dura 9: la
 * puerta de la TFT es una superficie, y la forma Ajustes se espeja con la misma forma que la carta de ruta).
 *
 * La conexión normal abre la ventana del mapa propio y cambia al pintado al dormir; el espejo de la
 * pantalla del móvil se pide por separado. El Flow `KoveState.tftPath` lo escribe el servicio.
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
        prefs.edit { putString(MainActivity.KEY_MIRROR_MODE, mode) }
        KoveLog.add("espejo", "modo anterior $saved cambiado a $mode · ${MirrorPathGate.modeLine(mode)}")
    }
}

/** La puerta del modo de encajar: la línea dice lo que ve el rider. */
internal fun MainActivity.mirrorModeDoor(m: String) {
    require(m in MirrorFrame.modes) { "Modo de encaje desconocido: $m" }
    KoveState.mirrorMode.value = m
    prefs.edit { putString(MainActivity.KEY_MIRROR_MODE, m) }
    KoveLog.add("espejo", "modo de encajar: $m · ${MirrorPathGate.modeLine(m)}")
}

// La puerta del encaje vive en `MainActivityTft.kt` y escribe su línea. El **camino**
// (pintado / espejo) no tiene puerta de forma: lo da la puerta de entrar (`Conexión con la
// moto` -> `Iniciar mirroring`).
internal fun MainActivity.mirrorMarginsDoor(margins: MirrorFrame.Margins) {
    val value = margins.normalized()
    if (value == KoveState.mirrorMargins.value) return
    KoveState.mirrorMargins.value = value
    prefs.edit {
        putInt(MainActivity.KEY_MIRROR_TOP, value.top)
        putInt(MainActivity.KEY_MIRROR_BOTTOM, value.bottom)
    }
    KoveLog.add("espejo", "márgenes del espejo: cabecera ${value.top} px · pie ${value.bottom} px")
}

internal fun MainActivity.androidAutoMarginsDoor(margins: MirrorFrame.Margins) {
    val value = margins.normalized()
    if (value == KoveState.androidAutoMargins.value) return
    KoveState.androidAutoMargins.value = value
    prefs.edit {
        putInt(MainActivity.KEY_AUTO_TOP, value.top)
        putInt(MainActivity.KEY_AUTO_BOTTOM, value.bottom)
    }
    KoveLog.add("espejo", "márgenes de Android Auto: cabecera ${value.top} px · pie ${value.bottom} px")
}

internal fun MainActivity.androidAutoStretchDoor(on: Boolean) {
    if (on == KoveState.androidAutoStretch.value) return
    KoveState.androidAutoStretch.value = on
    prefs.edit { putBoolean(MainActivity.KEY_AUTO_STRETCH, on) }
    KoveLog.add(
        "espejo",
        "Android Auto: el vídeo ${if (on) "se estira a lo ancho (sin franjas laterales)" else "encaja proporcional (con franjas laterales)"}",
    )
}

internal fun MainActivity.androidAutoDpiDoor(dpi: Int) {
    if (dpi == KoveState.androidAutoDpi.value) return
    KoveState.androidAutoDpi.value = dpi
    prefs.edit { putInt(MainActivity.KEY_AUTO_DPI, dpi) }
    if (KoveState.androidAutoStandalone.value) {
        // Las capabilities se anuncian al dialar: con la sesión autónoma en marcha hay que
        // reiniciarla para anunciar la densidad nueva (campo 2026-12-08: antes sólo se
        // aplicaba al reconectar). El servicio suelta el enlace y la puerta diala al momento.
        KoveLog.add("espejo", "Android Auto: densidad $dpi dpi — se reinicia la sesión para aplicarla")
        KoveRuntime.requestAutoRedial(this)
    } else {
        KoveLog.add("espejo", "Android Auto: densidad $dpi dpi — se aplica al conectar la sesión")
    }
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
