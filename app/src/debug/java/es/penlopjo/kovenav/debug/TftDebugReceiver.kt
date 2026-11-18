package es.penlopjo.kovenav.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import es.penlopjo.kovenav.BuildConfig
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.mirror.PresentationEncoder
import es.penlopjo.kovenav.mirror.TftFrameSource

/**
 * A bench-only door of the debug build: it starts the mirror service on the WiFi the phone is on,
 * so the virtual TFT display, the panel window and the encoder exist **without the bike**, and the
 * panel can be captured with `adb shell screencap -d <sf-display-id> -p /sdcard/tft.png`.
 *
 * It exists because of the black TFT the rider reports. The phone log says the TCP link is alive and
 * `frames` is frozen, and the log cannot tell **what the panel paints**: if the capture shows the map,
 * the bike head unit is the one not decoding; if it shows black with the tile column, the panel map is
 * not painting, and that is an app bug. With the bike on the other side of the phone the phone is in
 * the rider's hands, not on the desk, so this receiver is the way to see the picture.
 *
 * The second action, `DEBUG_TFT_PROBE`, asks the encoder the architecture question (see
 * [PresentationEncoder.appPaintProbe]): can the app write frames into the encoder surface while the
 * phone sleeps, or is that surface reserved to the display compositor?
 *
 * Debug only, three ways: the class is in `src/debug` (it is not compiled into a release), the receiver
 * is declared in `src/debug/AndroidManifest.xml`, and `BuildConfig.DEBUG` is checked at runtime. It is
 * exported so `adb shell am broadcast` can reach it, which is exactly what the bench does.
 */
class TftDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!BuildConfig.DEBUG) return
        when (intent.action) {
            ACTION_START -> {
                KoveLog.add(
                    "debug",
                    "receiver de banco: display + panel + encoder arrancados sin hotspot de la moto " +
                        "(los puertos TFT quedan sin cliente, las frames se descartan)",
                )
                KoveRuntime.startMirror(context.applicationContext, "", "")
            }
            ACTION_PROBE -> {
                val enc = KoveRuntime.display
                if (enc == null) {
                    KoveLog.add("debug", "sondeo: el servicio no está corriendo, no hay superficie")
                    return
                }
                KoveLog.add("debug", enc.appPaintProbe("banco"))
            }
            ACTION_PROBE_AGAIN -> {
                val enc = KoveRuntime.display
                if (enc != null) KoveLog.add("debug", enc.appPaintProbe("pocket"))
            }
            ACTION_PROBE_SURFACE -> {
                val enc = KoveRuntime.display
                if (enc == null) {
                    KoveLog.add("debug", "sondeo 2: el servicio no está corriendo, no hay superficie")
                    return
                }
                KoveLog.add("debug", enc.appSurfaceProbe())
            }
            ACTION_PAINT -> {
                // The picture the app makes with its own hands, measured without the bike: the frame
                // source composes map + tiles + panels + ring into a 600x1024 Bitmap, the GL writer
                // feeds the encoder with no display, and the PNG is dumped so `tools/png-probe.py` can
                // read the bands. If the bitmap has content, the app owns the picture, and the black
                // screen with the phone asleep is a *display* problem, not a painting problem.
                val w = 600
                val h = 1024
                val src = TftFrameSource(context.applicationContext, w, h)
                val bmp = src.compose()
                val path = java.io.File(
                    context.getExternalFilesDir(null), "tft_frame.png"
                ).absolutePath
                KoveLog.add("debug", src.dumpPng(path))
                val enc = PresentationEncoder(context.applicationContext, w, h, 320, 30) { true }
                enc.startAppPaint()
                repeat(12) { enc.paintFrame(bmp); Thread.sleep(50) }
                KoveLog.add(
                    "debug",
                    "banco de la app como fuente: ${enc.glStatus()} · frames=${KoveState.frames.value} · " +
                        "bytes=${KoveState.bytesSent.value / 1024} KB · bitmap ${bmp.width}x${bmp.height}",
                )
                enc.stop()
            }
        }
    }

    companion object {
        const val ACTION_START = "es.penlopjo.kovenav.DEBUG_TFT"
        const val ACTION_PROBE = "es.penlopjo.kovenav.DEBUG_TFT_PROBE"
        const val ACTION_PROBE_AGAIN = "es.penlopjo.kovenav.DEBUG_TFT_PROBE_AGAIN"
        const val ACTION_PROBE_SURFACE = "es.penlopjo.kovenav.DEBUG_TFT_PROBE_SURFACE"
        const val ACTION_PAINT = "es.penlopjo.kovenav.DEBUG_TFT_PAINT"
    }
}
