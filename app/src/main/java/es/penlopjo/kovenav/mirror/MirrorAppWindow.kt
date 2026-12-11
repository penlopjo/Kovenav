package es.penlopjo.kovenav.mirror

import android.content.Context
import android.hardware.display.DisplayManager
import android.provider.Settings
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MirrorPathGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

internal fun MirrorService.watchTftSdkScale() {
    scope.launch {
        KoveState.tftSdkReduction.drop(1).collect { reduction ->
            if (windowPanel != null && mode == MirrorPathGate.VENTANA) {
                KoveLog.add("TFT", "reducción SDK $reduction %: se vuelve a abrir la ventana sin cerrar el vídeo")
                stopAppWindow()
                startAppWindow()
            }
        }
    }
}

/** The app's live panel writes directly to the codec, without screen capture. */
internal fun MirrorService.startAppWindow() {
    if (windowPanel != null) return
    val enc = encoder ?: return
    if (!Settings.canDrawOverlays(this)) {
        KoveLog.add("TFT", "la ventana necesita el permiso Mostrar sobre otras apps · sigue el pintado")
        startPintado()
        return
    }
    stopPintadoPath()
    stopEspejoPath()
    if (!enc.ensureCodec()) {
        KoveLog.add("TFT", "no se pudo abrir el códec de la ventana · se intenta el pintado")
        startPintado()
        return
    }
    val child = CoroutineScope(scope.coroutineContext + Job(scope.coroutineContext[Job]))
    windowScope = child
    try {
        val manager = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val vd = manager.createVirtualDisplay(
            "KoveNavPanel", MirrorService.TFT_WIDTH, MirrorService.TFT_HEIGHT, MirrorService.TFT_DPI,
            checkNotNull(enc.probeSurface()) { "superficie del codificador no disponible" },
            DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION or
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY,
        ) ?: error("Android no creó la display")
        enc.virtualDisplay = vd
        enc.displayProp = vd.display
        enc.displayId = vd.display.displayId
        val panel = TftWindow(this, vd.display, child)
        windowPanel = panel
        panel.show()
        panel.start()
        panel.resume()
        mode = MirrorPathGate.VENTANA
        KoveState.tftPath.value = mode
        KoveRuntime.tftDisplay = vd.display
        KoveState.tftPreview.value = null
        KoveState.tftStatusLine.value = "Ventana propia: la preview del pintado no está activa"
        enc.requestSyncFrame()
        KoveLog.add("TFT", "ventana propia en display ${enc.displayId} · superficie directa al codificador")
    } catch (e: Exception) {
        KoveLog.add("TFT", "no se pudo abrir la ventana (${e.javaClass.simpleName}: ${e.message}) · sigue el pintado")
        stopAppWindow()
        startPintado()
    }
}

internal fun MirrorService.stopAppWindow() {
    windowPanel?.close()
    windowPanel = null
    windowScope?.cancel()
    windowScope = null
    val enc = encoder
    if (enc?.virtualDisplay != null && enc.mirrorProducer == null) {
        enc.detachMirror()
        KoveRuntime.tftDisplay = null
        KoveState.tftDisplayId.value = -1
        KoveState.tftWindow.value = "sin ventana"
    }
}
