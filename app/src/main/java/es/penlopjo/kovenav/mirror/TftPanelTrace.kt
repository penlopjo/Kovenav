package es.penlopjo.kovenav.mirror

import android.os.SystemClock
import android.view.View
import androidx.core.view.isVisible
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState

/**
 * **La huella del panel pintado** (norma dura 5: una puerta sin línea de log no se puede
 * comprobar en el campo).
 *
 * Evidencia del 2026-12-10 (`tmp/field/2026-12-10-tft-encendida2/notes.txt`): la foto de la TFT
 * encendida (`tftEncendida2.jpg`, 18:49) no se podía casar con el log. La única línea de la guía
 * era la transición de visibilidad de cabecera y pie, y el recorte que el rider leyó en la foto
 * (botonera derecha, línea de POIs izquierda) es de **geometría**: el ancho del raíl, el de la
 * botonera y las bandas medidas no se escribían en ningún sitio, así que el foto no tenía con qué
 * compararse.
 *
 * La línea sale **cuando cambia algo que el campo lee** (la firma de todas las piezas medidas) y,
 * cuando nada cambia, un **latido cada 3 s** que repite la misma firma: el latido prueba que el
 * bucle de pintado vive y da la referencia de la foto en los segundos en que el panel está quieto.
 * Todo lo que se escribe es **medido** (`measuredWidth`, `measuredHeight`, `y` de la vista y las
 * bandas de [MapOverlayLayout]), nunca presupuestado: regla dura 4.
 */

/** La firma de las piezas que el rider lee en la TFT: una pieza medida es una pieza de la firma. */
internal data class PanelTraceSig(
    val headerVis: Boolean,
    val headerW: Int,
    val headerH: Int,
    val headerY: Int = 0,
    val footerVis: Boolean,
    val footerW: Int,
    val footerH: Int,
    val footerY: Int,
    val tilesW: Int,
    val railH: Int,
    val teleW: Int,
    val bandTop: Int,
    val bandBottom: Int,
    val navRunning: Boolean,
    val tbt: String,
) {
    fun signature(): String = listOf(
        headerVis, headerW, headerH, headerY, footerVis, footerW, footerH, footerY,
        tilesW, railH, teleW, bandTop, bandBottom, navRunning, tbt,
    ).joinToString("|")

    /** Las palabras que el campo lee, sin la etiqueta: quien escribe pone el tag. */
    fun words(): String =
        "huella del panel: cab ${headerW}x${headerH}@${headerY} vis ${bit(headerVis)} · " +
            "pie ${footerW}x${footerH}@${footerY} vis ${bit(footerVis)} · " +
            "botonera ${tilesW}px · raíl ${railH}px · telemetría ${teleW}px · " +
            "bandas ${bandTop}..${bandBottom} · nav ${bit(navRunning)} · turno «$tbt»"

    private fun bit(b: Boolean) = if (b) "1" else "0"
}

/** El dedup de la huella: cambia la firma, línea al instante; firma repetida, el latido cada 3 s. */
internal object PanelTraceGate {
    const val BEAT_MS = 3_000L
    private var lastSig: String? = null
    private var lastBeatMs = Long.MIN_VALUE

    fun reset() {
        lastSig = null
        lastBeatMs = Long.MIN_VALUE
    }

    /** La línea a escribir, o `null` cuando la firma repite y el latido aún no toca.
     *  Sincronizado: el pintado compone en su hilo de pintado y la ventana en el principal.
     *  Foto de campo 2026-12-10 19:37: el panel pintado no está attachado a ninguna ventana, así
     *  que `post`/`postDelayed` se quedan en cola y el latido sólo llega si el compose llama directo. */
    @Synchronized
    fun line(sig: PanelTraceSig, nowMs: Long): String? {
        val sigText = sig.signature()
        if (sigText == lastSig && nowMs - lastBeatMs < BEAT_MS) return null
        lastSig = sigText
        lastBeatMs = nowMs
        return sig.words()
    }
}

/** La huella de este panel con lo **medido** ahora mismo: bandas, vistas y estado de la guía. */
internal fun TftPanelOverlay.traceTick(nowMs: Long) {
    val g = guidance
    val tbt = KoveState.tbt.value
    val sig = PanelTraceSig(
        headerVis = g.header.isVisible,
        headerW = g.header.measuredWidth,
        headerH = g.header.measuredHeight,
        headerY = g.header.y.toInt(),
        footerVis = g.footer.isVisible,
        footerW = g.footer.measuredWidth,
        footerH = g.footer.measuredHeight,
        footerY = g.footer.y.toInt(),
        tilesW = tilesBox.measuredWidth,
        railH = lineView.measuredHeight,
        teleW = telemetryCard.measuredWidth,
        bandTop = bandTop,
        bandBottom = bandBottom,
        navRunning = KoveState.navRunning.value,
        tbt = tbt.guidanceText.ifBlank { tbt.road },
    )
    PanelTraceGate.line(sig, nowMs)?.let { KoveLog.add("TFT", it) }
}

/** El latido de 3 s: un `postDelayed` en cadena que vive con la ventana del panel (el pintado,
 *  que no tiene ventana, sólo escribe la huella cuando el layout cambia). */
internal fun TftPanelOverlay.wireTrace() {
    fun beat() {
        postDelayed({
            traceTick(SystemClock.uptimeMillis())
            beat()
        }, PanelTraceGate.BEAT_MS)
    }
    beat()
}