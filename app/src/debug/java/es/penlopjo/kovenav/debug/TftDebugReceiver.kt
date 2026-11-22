package es.penlopjo.kovenav.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.BuildConfig
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.CamSnap
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapLayers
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
                paintBench(context, KoveState.mapType.value, 0f, true)
            }
            ACTION_PAINT_CLEAN -> {
                // El banco de la forma: la **hoja sin ruta, sin guía y sin vigilancia de radares** deja
                // en el frame lo que el panel pinta solo (cartas, tejas, anillo), y `tools/kove-shape.ps1`
                // puede contar el amarillo que queda. Si el poligono amarillo desaparece con la ruta
                // fuera, lo pintaba la ruta; si sigue, lo pinta el panel.
                paintBench(context, KoveState.mapType.value, 0f, false)
            }
            ACTION_HYBRID -> {
                // The layer question measured in the desk: the tile server answers the layer the rider
                // asked for, so the bench asks `lyrs=y` (hybrid) and `lyrs=s` (satellite) and dumps the
                // frame. `tools/png-probe.py` then reads the bands of the PNG the phone wrote.
                // The camera is published with `bearing = 90`: heading-up is exercised, so the tile box
                // the fetcher asks is the square the rotated screen sweeps, not the axis rectangle, and
                // the route line is drawn inside the same rotation as the tiles.
                paintBench(context, GoogleMap.MAP_TYPE_HYBRID, 90f, true)
            }
            ACTION_SATELLITE -> paintBench(context, GoogleMap.MAP_TYPE_SATELLITE, 90f, true)
        }
    }

    /**
     * The picture the app makes with its own hands, measured without the bike: the frame source
     * composes map + tiles + panels + ring into a 600x1024 Bitmap, the GL writer feeds the encoder with
     * no display, and the PNG is dumped so `tools/png-probe.py` can read the bands. If the bitmap has
     * content, the app owns the picture, and the black screen with the phone asleep is a *display*
     * problem, not a painting problem.
     *
     * `layer` is the tile layer the bench requests: with the phone on data/WiFi the tiles are real
     * downloads, so the layer codes are measured against the server, not argued. The satellite tiles
     * decode to ~1 MB each, so the `ms.statusLine()` reports the memory the cache holds, which is the
     * number the OOM question turns on.
     */
    private fun paintBench(context: Context, layer: Int, bearing: Float, withRoute: Boolean) {
        val w = 600
        val h = 1024
        // The bench builds the panel tree with the TFT density (320 dpi), as the service does, so the
        // tiles, the letters and the ring are measured in the panel's density.
        val ctx = context.applicationContext.createConfigurationContext(
            android.content.res.Configuration().apply { densityDpi = 320 },
        )
        val panel = TftPanelOverlay(ctx)
        val ms = TftMapSource(context.applicationContext, w, h)
        val src = TftFrameSource(panel, ms, w, h)
        KoveState.mapType.value = layer
        // The route the frame has to draw, painted by the app (no `GoogleMap` in paint mode): a short
        // road around the Madrid camera, so `tools/png-probe.py` counts Google blue in the map area and
        // `la TFT no pinta la ruta` is a number, not an impression. `navRunning` puts the chevron in the
        // centre: heading-up is measured with the rider on the screen.
        //
        // `withRoute = false` is the shape bench: the envelope, the traveled road, the guide and the radar
        // watch all go empty, so the frame the PNG shows is **only** the panel + tiles + ring. The yellow
        // polygon the rider read on the Kove is measured this way: with the route out, the yellow that
        // survives is a panel paint, not the road.
        if (withRoute) {
            KoveState.routeEnvelope.value = listOf(
                LatLng(40.4164, -3.7028),
                LatLng(40.4264, -3.7028),
                LatLng(40.4264, -3.7128),
                LatLng(40.4164, -3.7128),
            )
            KoveState.traveledRoute.value = KoveState.routeEnvelope.value.take(2)
            KoveState.navRunning.value = true
        } else {
            KoveState.routeEnvelope.value = emptyList()
            KoveState.traveledRoute.value = emptyList()
            KoveState.navRunning.value = false
            KoveState.radarWatchOn.value = false
            KoveState.radarAhead.value = null
        }
        // A camera the panel owns, so the frame source asks for the map picture of a real position
        // (Madrid, the zoom a city ride rides at).
        CameraMirror.publishPanel(
            CamSnap(40.4164, -3.7028, 15.0f, bearing, 0f, CameraMirror.FROM_PANEL), true
        )
        // The receiver runs on the main thread, and the map picture is a network call: in the service
        // the frame loop is a thread, so the bench must be a thread too, or the Android policy kills
        // the request (`NetworkOnMainThreadException`, measured).
        val path = java.io.File(context.getExternalFilesDir(null), "tft_frame.png").absolutePath
        val done = java.util.concurrent.CountDownLatch(1)
        var bmp: android.graphics.Bitmap? = null
        Thread {
            bmp = src.compose()
            // The first compose draws the tiles the memory has **at that moment**: the fetcher answers
            // from disk and network in its own thread, so the bench warms the screen and composes again.
            // The warm loop is the measurement of "the map arrives": `teselas N de M` with the time it
            // took, which is what the rider sees when the pan asks tiles the phone has not answered.
            val cells = ms.boxCells(40.4164, -3.7028, 15.0, layer, bearing)
            val t0 = android.os.SystemClock.elapsedRealtime()
            var cached = ms.countCached(40.4164, -3.7028, 15.0, layer, bearing)
            while (cached < cells && android.os.SystemClock.elapsedRealtime() - t0 < 12_000) {
                Thread.sleep(300)
                cached = ms.countCached(40.4164, -3.7028, 15.0, layer, bearing)
            }
            val warmMs = android.os.SystemClock.elapsedRealtime() - t0
            val last = src.compose()
            bmp = last
            KoveLog.add(
                "debug",
                "screena de teselas: $cached de $cells · calentado $warmMs ms · capa " +
                    MapLayers.tileLyrs(layer) + " · z 15 · rumbo ${bearing.toInt()}°",
            )
            KoveLog.add("debug", src.dumpPng(path))
            KoveLog.add("debug", "bench de capa ${MapLayers.tileLyrs(layer)}: ${ms.statusLine()}")
            done.countDown()
        }.start()
        done.await(20, java.util.concurrent.TimeUnit.SECONDS)
        val enc = PresentationEncoder(
            context.applicationContext, w, h, 320, 30,
            // The bench measures the config the field rides: the encoder bitrate depends on the
            // layer the rider has chosen.
            bitFactor = if (MapLayers.isSatellite(layer)) 3 else 2,
            sink = { true },
        )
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

    companion object {
        const val ACTION_START = "es.penlopjo.kovenav.DEBUG_TFT"
        const val ACTION_PROBE = "es.penlopjo.kovenav.DEBUG_TFT_PROBE"
        const val ACTION_PROBE_AGAIN = "es.penlopjo.kovenav.DEBUG_TFT_PROBE_AGAIN"
        const val ACTION_PROBE_SURFACE = "es.penlopjo.kovenav.DEBUG_TFT_PROBE_SURFACE"
        const val ACTION_PAN = "es.penlopjo.kovenav.DEBUG_TFT_PAN"
        const val ACTION_PAINT = "es.penlopjo.kovenav.DEBUG_TFT_PAINT"
        const val ACTION_PAINT_CLEAN = "es.penlopjo.kovenav.DEBUG_TFT_PAINT_CLEAN"
        const val ACTION_HYBRID = "es.penlopjo.kovenav.DEBUG_TFT_HYBRID"
        const val ACTION_SATELLITE = "es.penlopjo.kovenav.DEBUG_TFT_SATELLITE"
    }
}
