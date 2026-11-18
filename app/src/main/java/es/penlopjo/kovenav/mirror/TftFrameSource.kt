package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState

/**
 * The picture the app makes with its own hands.
 *
 * The field measurement was decisive: `screencap` of the virtual display is 100 % black pixels the
 * moment the phone screen goes off, while the service, the sockets, the encoder and the panel window
 * are all alive. A virtual display is **composed by the system, only while the phone screen is on**,
 * and `lockCanvas` on the encoder input surface answers `null` (the compositor owns it), so the app
 * cannot write the frame it hands to the encoder. MudNav-like apps do not ask the phone screen for
 * the picture: **the app draws the frame itself and gives it to the encoder.**
 *
 * The app has everything needed to draw the frame: the map image (the Static Maps call, cached), the
 * panel view tree, the ring and the tiles. [compose] puts them in one 600x1024 [Bitmap], the same
 * size as the bike screen, and the GL writer gives that bitmap to the encoder. No display, no screen,
 * no compositor: the phone can be in the pocket and asleep, and the head unit shows what the app
 * painted.
 *
 * **The map picture is painted offset, not centered.** The cache is quantized by zoom (~0,6 km at
 * zoom 16), so the picture the app has is centered on a point up to half a screen from the camera.
 * `TftMapSource.offsetPx` gives the Mercator pixel of the camera inside that picture, and the picture
 * is drawn so the **camera** lands in the middle of the screen. A handlebar pan then slides the road
 * under the rider, and the next picture replaces the one in hand when it arrives.
 *
 * The view tree is touched on **one** thread: the service composes on the main thread at ~10 Hz, and
 * the panel renders the state changes on the main thread too. The map request runs on the fetcher
 * thread in [TftMapSource] (the network on the main thread was measured as
 * `NetworkOnMainThreadException` in the bench).
 *
 * The bench check is the bitmap, dumped to PNG and measured with `tools/png-probe.py`: the bands the
 * rider reads (map, tile column, bike-data strip, panel, top strip) must be the painted content.
 */
class TftFrameSource(
    /** The panel view tree of [TftPaintPanel]: the tree that carries the ring, so the frame the rider
     *  sees and the ring that presses are the same object. */
    private val panel: TftPanelOverlay,
    private val mapSrc: TftMapSource,
    private val width: Int,
    private val height: Int,
) {

    private var bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)
    private var paintedKey = ""

    /** The painted frame. The GL writer receives it, and the bench dumps it as PNG. */
    fun compose(): Bitmap {
        // The map image follows the camera the TFT owns ([CameraMirror.panelCam]): the handlebar
        // panes the panel, the panel publishes its camera, and the frame source asks the picture of
        // that camera (the fetcher thread answers) and paints what has arrived.
        val cam = CameraMirror.panelCam.value
        if (cam != null) mapSrc.request(cam.lat, cam.lng, cam.zoom.toDouble(), KoveState.mapType.value)
        canvas.drawColor(Color.rgb(20, 27, 34))
        val pic = mapSrc.paintImage()
        if (pic != null && cam != null) {
            val (dx, dy) = mapSrc.offsetPx(cam.lat, cam.lng)
            canvas.drawBitmap(pic, (width / 2 - dx - width / 2).toFloat(), (height / 2 - dy - height / 2).toFloat(), null)
            // The offset is the one place the picture can fail in the field: a picture drawn outside
            // the screen reads as a black map with the tiles on top, exactly what the rider reported.
            val info = mapSrc.picInfo()
            if (info != paintedKey) {
                paintedKey = info
                KoveLog.add("mapa", "imagen pintada: $info · desplazamiento dx=$dx dy=$dy · centro de pantalla ${width / 2}x${height / 2}")
            }
        }
        // The panel is drawn from `KoveState`, and in this mode there is no window to drive it: the
        // render call is the frame source's job, before the tree is drawn into the bitmap.
        panel.renderAll()
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        panel.layout(0, 0, width, height)
        panel.draw(canvas)
        return bitmap
    }

    /** The bench line: the picture the app painted, with the counters the field reads. */
    fun statusLine(): String =
        "mapa ${mapSrc.paintImage()?.width}x${mapSrc.paintImage()?.height} · ${mapSrc.statusLine()} · " +
            "tejas ${panel.javaClass.simpleName} · ${width}x$height"

    /** The debug-only PNG dump: the bitmap the app composed, on the phone, to be pulled and measured
     *  with `tools/png-probe.py`. A debug build only, so the field never pays a file write. */
    fun dumpPng(path: String): String {
        val bmp = compose()
        return runCatching {
            java.io.FileOutputStream(path).use { f ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, f)
            }
            "frame compuesto volcado en $path · ${statusLine()}"
        }.onFailure { e ->
            KoveLog.add("TFT", "el volcado del frame falló: ${e.message}")
        }.getOrDefault("volcado rechazado")
    }
}
