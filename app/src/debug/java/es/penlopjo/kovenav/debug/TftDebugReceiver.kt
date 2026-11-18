package es.penlopjo.kovenav.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import es.penlopjo.kovenav.BuildConfig
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.CamSnap
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.mirror.PresentationEncoder
import es.penlopjo.kovenav.mirror.TftFrameSource
import es.penlopjo.kovenav.mirror.TftMapSource
import es.penlopjo.kovenav.mirror.TftPanelOverlay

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
            ACTION_PAN -> {
                // The bench measures the latency the rider feels: the press is stamped, and the painted
                // frame answers `paso→frame` in the `svc:` line. Two tiles down is the same pan a
                // handlebar press does.
                val p = KoveRuntime.panel
                if (p == null) {
                    KoveLog.add("debug", "paneo de banco sin panel: la TFT no está en modo pintura")
                } else {
                    KoveLog.add("debug", "banco: pan simulado del mando (▼▼), la pintura responde en el paso→frame")
                    p.panBy(2, 0)
                }
            }
            ACTION_PAINT -> {
                // The picture the app makes with its own hands, measured without the bike: the frame
                // source composes map + tiles + panels + ring into a 600x1024 Bitmap, the GL writer
                // feeds the encoder with no display, and the PNG is dumped so `tools/png-probe.py` can
                // read the bands. If the bitmap has content, the app owns the picture, and the black
                // screen with the phone asleep is a *display* problem, not a painting problem.
                val w = 600
                val h = 1024
                // The bench builds the panel tree with the TFT density (320 dpi), as the service does,
                // so the tiles, the letters and the ring are measured in the panel's density.
                val ctx = context.applicationContext.createConfigurationContext(
                    android.content.res.Configuration().apply { densityDpi = 320 },
                )
                val panel = TftPanelOverlay(ctx)
                val ms = TftMapSource(context.applicationContext, w, h)
                val src = TftFrameSource(panel, ms, w, h)
                // A camera the panel owns, so the frame source asks for the map picture of a real
                // position (Madrid, the zoom a city ride rides at).
                CameraMirror.publishPanel(
                    CamSnap(40.4164, -3.7028, 15.0f, 0f, 0f, CameraMirror.FROM_PANEL), true
                )
                // The receiver runs on the main thread, and the map picture is a network call: in the
                // service the frame loop is a thread, so the bench must be a thread too, or the
                // Android policy kills the request (`NetworkOnMainThreadException`, measured).
                val path = java.io.File(
                    context.getExternalFilesDir(null), "tft_frame.png"
                ).absolutePath
                val done = java.util.concurrent.CountDownLatch(1)
                var bmp: android.graphics.Bitmap? = null
                Thread {
                    bmp = src.compose()
                    // The second compose hits the picture cache (same camera key), so the dump costs
                    // no second network call: the cache rule is the same one the frame loop rides on.
                    KoveLog.add("debug", src.dumpPng(path))
                    done.countDown()
                }.start()
                done.await(15, java.util.concurrent.TimeUnit.SECONDS)
                val enc = PresentationEncoder(context.applicationContext, w, h, 320, 30) { true }
                enc.startAppPaint()
                val b = bmp
                if (b != null) repeat(12) { enc.paintFrame(b); Thread.sleep(50) }
                KoveLog.add(
                    "debug",
                    "banco de la app como fuente: ${enc.glStatus()} · frames=${KoveState.frames.value} · " +
                        "bytes=${KoveState.bytesSent.value / 1024} KB · bitmap ${b?.width}x${b?.height}",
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
        const val ACTION_PAN = "es.penlopjo.kovenav.DEBUG_TFT_PAN"
        const val ACTION_PAINT = "es.penlopjo.kovenav.DEBUG_TFT_PAINT"
    }
}
