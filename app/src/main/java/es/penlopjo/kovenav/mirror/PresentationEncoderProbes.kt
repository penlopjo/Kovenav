package es.penlopjo.kovenav.mirror

import android.graphics.ImageFormat
import android.graphics.Paint
import android.media.Image
import android.media.ImageReader
import android.os.SystemClock
import es.penlopjo.kovenav.core.KoveState

/**
 * **Los sondeos de la superficie del códec**, separados del códec porque la firma vive en el archivo que
 * describe la pregunta que responden, no en el bucle que codifica.
 *
 * Los dos sondeos miden lo mismo: **quién es el productor de la superficie del encoder**. La superficie
 * `encoder.createInputSurface()` pertenece a la app, y la app la entrega a `createVirtualDisplay` como
 * superficie de salida de la display, así que **el compositor de la display es el escritor** y la app es la
 * lectora. `screencap` lo midió en este Xiaomi: con la pantalla del teléfono encendida la display sostiene el
 * panel (mapa, teselas, bandas), y 12 s después de `KEYCODE_POWER` la misma display está en píxeles negros al
 * 100 % mientras `Display#state` sigue respondiendo `ON`. Un servicio puede escribir bytes todo lo que quiera;
 * no puede hacer que una display componga.
 *
 * La respuesta decidió la arquitectura del pintado: la app **no** pinta la superficie de una display que no
 * posee, así que el camino del teléfono dormido no tiene display y [GlFrameWriter] sube el cuadro del app a la
 * superficie por EGL. Lo que queda aquí es el sondeo que lo midió, para volver a medirlo cuando la mesa cambie.
 */

/** El primer sondeo: **la superficie que la app entrega a la display**. Escribe un frame rojo de la app en la
 *  misma superficie, y el log responde si los frames del encoder suben con `Display#state=OFF` (la app manda el
 *  cuadro) o si la superficie sigue cerrada al compositor (`lockCanvas devolvió null`). */
internal fun PresentationEncoder.appPaintProbe(label: String): String {
    val s = probeSurface() ?: return "sondeo: sin superficie de encoder"
    if (!s.isValid) return "sondeo: superficie invalidada"
    val t0 = SystemClock.elapsedRealtime()
    val canvas = runCatching { s.lockCanvas(null) }.getOrNull()
    if (canvas == null) {
        return "sondeo: lockCanvas devolvió null · superficie $s.isValid · frames=${KoveState.frames.value} · " +
            "la superficie es del compositor"
    }
    val w = canvas.width
    val h = canvas.height
    canvas.drawARGB(255, 200, 30, 30) // campo rojo: el color que el log puede identificar
    canvas.drawText("PROBE $label", 20f, (h / 2).toFloat(), Paint().apply {
        color = 0xffffffff.toInt()
        textSize = 40f
    })
    val t1 = SystemClock.elapsedRealtime()
    runCatching { s.unlockCanvasAndPost(canvas) }
        .onFailure { e -> return "sondeo: unlockCanvasAndPost rechazado: ${e.message}" }
    return "sondeo de la superficie de encoder: canvas ${w}x$h · lock ${t1 - t0} ms · " +
        "frames=${KoveState.frames.value} bytes=${KoveState.bytesSent.value} · pantalla ${displayStateLine()}"
}

/** La segunda mitad del banco: **una superficie que la app sí puede escribir**. `ImageReader` es la API pública
 *  de ese trabajo: da a la app una `Surface` de la que la app **es** la productora, y devuelve los bytes en
 *  `YUV_420_888`, el formato que el codificador H.264 acepta (`COLOR_FormatYUV420SemiPlanar`). Un frame escrito
 *  por la app es un frame que el códec codifica, sin display, sin pantalla y con el teléfono dormido: la forma
 *  que el rider pidió. */
internal fun PresentationEncoder.appSurfaceProbe(): String {
    val s = probeSurface()
    val lockFails = s != null && runCatching { s.lockCanvas(null) }.getOrNull() == null
    val reader = ImageReader.newInstance(width, height, ImageFormat.YUV_420_888, 3)
    val out = reader.surface
    val t0 = SystemClock.elapsedRealtime()
    val canvas = runCatching { out.lockCanvas(null) }.getOrNull()
    if (canvas == null) {
        reader.close()
        return "sondeo 2: ImageReader también devuelve null en lockCanvas · superficie del encoder escrita por " +
            "el compositor (lockCanvas null=$lockFails) · la app no puede pintar sus frames"
    }
    canvas.drawARGB(255, 210, 40, 40)
    canvas.drawText("APP FRAME", 20f, (canvas.height / 2).toFloat(), Paint().apply {
        color = 0xffffffff.toInt()
        textSize = 44f
    })
    runCatching { out.unlockCanvasAndPost(canvas) }
        .onFailure { e -> reader.close(); return "sondeo 2: unlockCanvasAndPost rechazado: ${e.message}" }
    var first: Image? = null
    var spin = 0
    while (first == null && spin < 140) {
        first = runCatching { reader.acquireNextImage() }.getOrNull()
        spin += 1
        if (first == null) Thread.sleep(15)
    }
    if (first == null) {
        reader.close()
        return "sondeo 2: la app pintó y postea, ImageReader no entregó imagen en 2 s · " +
            "superficie del encoder escrita por el compositor (lockCanvas null=$lockFails)"
    }
    val planes = first.planes.map { p -> p.buffer.remaining() }
    val bytes = planes.sum()
    first.close()
    reader.close()
    return "sondeo 2: la app pintó ${width}x$height en su propia superficie y la imagen llegó al encoder · " +
        "imagen ${bytes} bytes (planes=$planes) · lock+post+lectura ${SystemClock.elapsedRealtime() - t0} ms · " +
        "superficie del encoder escrita por el compositor (lockCanvas null=$lockFails) · pantalla ${displayStateLine()}"
}

internal fun PresentationEncoder.displayStateLine(): String {
    val d = displayProp ?: return "sin display (el pintado pinta su cuadro, no hay pantalla que dormir)"
    val s = if (android.os.Build.VERSION.SDK_INT >= 33) d.state else -1
    return "display $displayId ${d.width}x${d.height} · pantalla TFT " + when (s) {
        android.view.Display.STATE_ON, android.view.Display.STATE_ON_SUSPEND ->
            "ON (pinta)"
        android.view.Display.STATE_OFF ->
            "OFF (la display virtual está dormida: la TFT queda negra con el enlace vivo)"
        android.view.Display.STATE_DOZE, android.view.Display.STATE_DOZE_SUSPEND ->
            "DOZE (media luz: casi nunca pinta)"
        android.view.Display.STATE_VR -> "VR"
        7 -> "DIM"
        else -> "state=$s"
    }
}
