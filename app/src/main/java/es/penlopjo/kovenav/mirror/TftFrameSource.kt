package es.penlopjo.kovenav.mirror

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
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
 * The app has everything needed to draw the frame: the map image (the Static Maps call, with the
 * cache), the route [Bitmap], the panel view tree, the ring and the tiles. [compose] puts them in one
 * 600x1024 [Bitmap], the same size as the bike screen, and the GL writer gives that bitmap to the
 * encoder. No display, no screen, no compositor: the phone can be in the pocket and asleep, and the
 * head unit shows what the app painted.
 *
 * The bench check is the bitmap, dumped to PNG and measured with `tools/png-probe.py`: the bands the
 * rider reads (map, tile column, bike-data strip, panel, top strip) must be the painted content,
 * measured the same way as the display capture, so the two surfaces cannot drift.
 */
class TftFrameSource(context: Context, private val width: Int, private val height: Int) {

    /** The panel view tree the frame source draws. It is not attached to a window in this mode: the
     *  bitmap is its canvas. The tree is measured and laid out at the screen size, so the tiles,
     *  chips and panels land where [TftPanelOverlay] puts them on the real panel. */
    private val panel = TftPanelOverlay(context)

    private var bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)

    /** The last map image the app drew. The map area is the only content the app cannot make from
     *  its own data, so it is the Static Maps image, cached, drawn under the panel. */
    private var map: Bitmap? = null
    private val mapSrc = TftMapSource(context, width, height)

    /** The painted frame. The GL writer receives it, and the bench dumps it as PNG. */
    fun compose(): Bitmap {
        // The map image follows the camera the TFT owns ([CameraMirror.panelCam]): the handlebar
        // panes the panel, the panel publishes its camera, and the frame source draws the picture
        // of that camera under the tiles. With no internet the image is the cached one, and with
        // neither the frame paints the tiles, the ring and the panels on the base background.
        val cam = CameraMirror.panelCam.value
        if (cam != null) setMapImage(mapSrc.image(cam.lat, cam.lng, cam.zoom.toDouble(), KoveState.mapType.value))
        canvas.drawColor(Color.rgb(20, 27, 34))
        map?.let { canvas.drawBitmap(it, 0f, 0f, null) }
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

    /** The map image the app draws under the panel. `null` paints the base background, and the tiles,
     *  the ring and the panels stay painted — so the head unit is never a black screen with the phone
     *  asleep: the rider keeps the tiles, the ring and the map position the app knows. */
    fun setMapImage(bmp: Bitmap?) {
        map = bmp
    }

    /** The bench line: the picture the app painted, with the counters the field reads. */
    fun statusLine(): String =
        "mapa ${map?.width}x${map?.height} · ${mapSrc.statusLine()} · tejas ${panel.javaClass.simpleName} · " +
            "${width}x$height"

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
