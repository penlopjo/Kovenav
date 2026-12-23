package es.penlopjo.kovenav.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.BuildConfig
import es.penlopjo.kovenav.benchMirrorDoor
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.CamSnap
import es.penlopjo.kovenav.kove.ReclaimOnScreenOffPrefs
import es.penlopjo.kovenav.kove.SilentAudioPrefs
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RideFix
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.TbtInfo
import es.penlopjo.kovenav.core.rideFix
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.mirror.AutoPreviewTap
import es.penlopjo.kovenav.core.MapLayers
import es.penlopjo.kovenav.mirror.PresentationEncoder
import es.penlopjo.kovenav.mirror.appPaintProbe
import es.penlopjo.kovenav.mirror.appSurfaceProbe
import es.penlopjo.kovenav.mirror.wireUi
import es.penlopjo.kovenav.mirror.TftFrameSource
import es.penlopjo.kovenav.mirror.TftMapSource
import es.penlopjo.kovenav.mirror.TftPanelOverlay
import es.penlopjo.kovenav.kove.KoveAccessibilityService
import es.penlopjo.kovenav.kove.QxsMediaRemote
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.kove.modeCardLines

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
                    "receiver de banco: pintado + encoder arrancados sin hotspot de la moto " +
                        "(los puertos TFT quedan sin cliente, las frames se descartan)",
                )
                KoveRuntime.startMirror(context.applicationContext, "", "", benchPaint = true)
            }
            ACTION_TOUCH -> {
                // El banco del diagnóstico del mando: un toque por el canal táctil del
                // InputReport. Sin --ei x/--ei y/--ei y el toque cae en el centro del frame
                // decodificado (el que pinta la preview del teléfono).
                val link = AutoPreviewTap.link
                if (link == null) {
                    KoveLog.add("debug", "banco: el toque necesita el enlace autónomo en el tap")
                    return
                }
                val frame = AutoPreviewTap.frame
                val x = intent.getIntExtra("x", frame?.bitmap?.width?.div(2) ?: 0)
                val y = intent.getIntExtra("y", frame?.bitmap?.height?.div(2) ?: 0)
                val ok = link.touch(x, y)
                KoveLog.add("debug", "banco: toque ($x,$y) ${if (ok) "programado" else "rechazado"}")
            }
            ACTION_KEY -> {
                // El banco del enderezo de teclas: `--ei k 19 --ei ch 2` manda la tecla
                // con disp_channel_id variable (campo 2 del InputReport) para ver si
                // gearhead la enruta al display virtual del contenido.
                val link = AutoPreviewTap.link
                if (link == null) {
                    KoveLog.add("debug", "banco: la tecla necesita el enlace autónomo en el tap")
                    return
                }
                val k = intent.getIntExtra("k", 19)
                val ch = intent.getIntExtra("ch", 0)
                val ok = link.key(k, ch)
                KoveLog.add("debug", "banco: tecla $k ch=$ch ${if (ok) "programada" else "rechazada"}")
            }
            ACTION_SWIPE -> {
                // Sonda del patrón de listas (banco 2026-12-07): un swipe debe desplazar
                // la lista del contenido; `--ei x 360 --ei y1 900 --ei y2 300`.
                val link = AutoPreviewTap.link
                if (link == null) {
                    KoveLog.add("debug", "banco: el swipe necesita el enlace autónomo en el tap")
                    return
                }
                val x = intent.getIntExtra("x", 360)
                val y1 = intent.getIntExtra("y1", 900)
                val y2 = intent.getIntExtra("y2", 300)
                val ok = (link as? es.penlopjo.kovenav.mirror.AndroidAutoStandaloneLink)
                    ?.swipe(x, y1, y2) ?: false
                KoveLog.add("debug", "banco: swipe $ok")
            }
            ACTION_A11Y -> {
                // Sonda del cursor por nodos (banco 2026-12-07): ¿el servicio de accesibilidad
                // ve la ventana del contenido AA en el display virtual de gearhead?
                KoveAccessibilityService.dumpWindows()
            }
            ACTION_MIRROR_DOOR -> {
                // **La puerta del espejo en la mesa**: el diálogo de capturar entra por la misma ruta que el
                // dedo del rider, y sin hotspot de la moto la puerta del rider (`Iniciar mirroring`) se queda
                // en `connectBike` y cae a `Ajustes WiFi` del sistema. La app tiene que estar en primer plano.
                val a = KoveRuntime.activity
                if (a == null) {
                    KoveLog.add("debug", "banco: la puerta del espejo necesita la actividad en primer plano")
                    return
                }
                KoveLog.add(
                    "debug",
                    "banco: la puerta del espejo abre el diálogo de capturar sin el hotspot de la moto " +
                        "(la display del aspect del teléfono y el encaje se miden aquí)",
                )
                a.benchMirrorDoor()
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
            ACTION_PAN_ARM -> {
                // **Los pans se arman dentro de la app, antes de dormir.** Medido el 2026-11-26: con la
                // pantalla apagada el USB de este Xiaomi se cae (`adb.exe: device offline`), así que ningún
                // `adb` llega durante la ventana dormida, y el banco que manda pans por `am broadcast` sólo
                // manda pans **despierto** (que es la puerta cerrada, y la que se medía).
                // El receiver se arma con `delay_s` (el momento en que la pantalla ya duerme), `pans` y
                // `step_s`, y los suelta en el handler del proceso: el panel es el del servicio en modo
                // pintura, y el loop de pintura del servicio compone los frames que contestan `paso→frame`.
                val delayS = intent.getIntExtra("delay_s", 5)
                val pans = intent.getIntExtra("pans", 3)
                val stepS = intent.getIntExtra("step_s", 10)
                val h = android.os.Handler(android.os.Looper.getMainLooper())
                KoveLog.add(
                    "debug",
                    "banco: $pans pans armados dentro de la app · empiezan en $delayS s · cada $stepS s · " +
                        "el USB se cae con la pantalla, así que el banco no manda nada por adb durante la ventana",
                )
                for (i in 1..pans) {
                    h.postDelayed(
                        {
                            val p = KoveRuntime.panel
                            if (p == null) {
                                KoveLog.add("debug", "pan armado sin panel: la TFT no está en modo pintura")
                            } else {
                                KoveLog.add("debug", "banco: pan $i de $pans (▼▼) con la pantalla dormida")
                                p.panBy(2, 0)
                            }
                        },
                        (delayS + (i - 1) * stepS) * 1000L,
                    )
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
            ACTION_NIGHT -> {
                // The night question, same paint path as the day bench: the official 2D Tiles serves
                // the dark style, so the layer stays roadmap and the night key/wash kick in. The PNG
                // the dump writes shows the dark tiles + route, and the warm loop reports the tiles
                // the night fetch answers.
                // The night stays on for the window: the service paints the dump and the rider's
                // picture is the night one — the bench measures what the field rides. MainActivity
                // re-reads the prefs at relaunch, so the phone goes back to the rider's setting.
                KoveState.nightMode.value = true
                paintBench(context, KoveState.mapType.value, 0f, true)
            }
            ACTION_VENTANA -> {
                // El camino ventana se decide en una puerta del servicio que no está exportada
                // (ACTION_APP_PANEL), así que el banco la abre desde dentro de la app: sin
                // teléfono desbloqueado y sin tocar la UI del rider.
                KoveRuntime.useAppPanel(context.applicationContext)
                KoveLog.add(
                    "banco",
                    "la puerta del panel de la app abierta desde el banco: el camino ventana " +
                        "depende de la pantalla encendida en el momento de la puerta",
                )
            }
            ACTION_DUMPNAV -> {
                // Diagnóstico sin foto: el árbol de vistas de la NavigationView que vive dentro
                // de la ventana de la TFT, para ver si la tarjeta de giro del SDK nace ahí o si
                // se queda muerta (campo 2026-12-10 20:08: quité mis barras y la TFT se quedó
                // sin guía: o la tarjeta del SDK no nace en la ventana, o la tapo).
                val win = KoveRuntime.panel as? es.penlopjo.kovenav.mirror.TftWindow
                val nav = win?.navigationView as? ViewGroup
                if (nav == null) {
                    KoveLog.add("banco", "dumpnav: no hay ventana viva de la TFT que pintar")
                } else {
                    var lines = 0
                    fun walk(v: View, depth: Int) {
                        if (lines >= 60) return
                        val name = v.javaClass.simpleName.ifBlank { v.javaClass.name }
                        val sdkCard = name.contains("Turn") || name.contains("Trip") ||
                            name.contains("Sheet") || name.contains("Card") ||
                            name.contains("Maneuver")
                        if (v.height > 0 || (sdkCard && v.visibility != View.VISIBLE)) {
                            lines++
                            KoveLog.add(
                                "banco",
                                "dumpnav: ${"  ".repeat(depth)}$name vis=${v.visibility} ${v.width}x${v.height}",
                            )
                        }
                        if (v is ViewGroup) {
                            for (i in 0 until v.childCount) walk(v.getChildAt(i), depth + 1)
                        }
                    }
                    walk(nav, 0)
                    KoveLog.add("banco", "dumpnav: fin · $lines nodos con altura")
                }
            }
            ACTION_NAV -> {
                // Banco sin UI: la navegación simulada del rider (tres paradas montadas por
                // RouteOps, regla dura 6, y la puerta guiding abierta) para ver las teselas y
                // las bandas en guía con el teléfono bloqueado en el bolsillo.
                val ctx = context.applicationContext
                if (intent.getIntExtra("clear", 0) == 1) {
                    RouteOps.clearRoute(ctx, "el banco")
                    KoveState.navRunning.value = false
                    KoveLog.add("banco", "navegación simulada vaciada: la ruta queda fuera y la puerta guiding cerrada")
                    paintBench(ctx, KoveState.mapType.value, 0f, false)
                    return
                }
                RouteOps.clearRoute(ctx, "el banco")
                listOf(
                    Prediction("bench-1", "Molina el Mola", "C. Carifiena"),
                    Prediction("bench-2", "San Bernardo", "C. del Pez"),
                    Prediction("bench-3", "Plaza Mayor", "Madrid"),
                ).forEach { RouteOps.appendWp(ctx, it) }
                // El vaciado de ruta para la guía de forma asíncrona (el coordinator mira el
                // Flow de ruta), así que un `navRunning = true` escrito en el mismo tick que
                // clearRoute lo pisa un instante después: en el log del banco del 2026-12-10
                // «visibles» y «cerradas» salían en el mismo segundo. La puerta guiding se
                // abre con retardo para caer después del parada del coordinator.
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    KoveState.navRunning.value = true
                    KoveLog.add("banco", "la puerta guiding abierta tras el retardo del coordinator")
                }, 500)
                KoveLog.add(
                    "banco",
                    "navegación simulada: 3 paradas por RouteOps y la puerta guiding abierta",
                )
                paintBench(ctx, KoveState.mapType.value, 0f, false)
            }
            ACTION_BURST -> burstBench(context)
            ACTION_RING -> ringBench(context)
            ACTION_RINGKEY -> ringKeyBench(intent)
            ACTION_REMOTE -> {
                // El banco del enrutado de teclas con la pantalla apagada (campo 2026-12-08):
                // dos interruptores independientes, `--es switch silentAudio|reclaimOnScreenOff`
                // y `--ez on true|false`, para probar la matriz por separado y combinada.
                val sw = intent.getStringExtra("switch")
                val on = intent.getBooleanExtra("on", true)
                when (sw) {
                    "silentAudio" -> {
                        SilentAudioPrefs.setEnabled(context, on)
                        KoveLog.add("debug", "banco: interruptor silentAudio=$on (persistido; el player lo lee al arrancar)")
                    }
                    "reclaimOnScreenOff" -> {
                        ReclaimOnScreenOffPrefs.setEnabled(context, on)
                        KoveLog.add("debug", "banco: interruptor reclaimOnScreenOff=$on")
                    }
                    else -> KoveLog.add("debug", "banco: switch desconocido \"$sw\" (silentAudio | reclaimOnScreenOff)")
                }
            }
            ACTION_STREAM -> {
                // Ver en el PC el cuadro que de verdad se manda a la TFT: esta puerta arranca el banco del
                // espejo (camino pintado, sin hotspot de la moto) y el stream pinza el cuadro que entra al
                // encoder (`debugFrameTap`) y lo manda en PNG por TCP (adb forward tcp:PUERTO tcp:PUERTO).
                // El puerto viene por `--ei port 9010`. La app tiene que estar en primer plano (Android 14
                // no deja arrancar el servicio en primer plano desde atrás), como en la puerta DEBUG_TFT.
                KoveRuntime.startMirror(context.applicationContext, "", "", benchPaint = true)
                val port = intent.getIntExtra("port", 9010)
                TftFrameStream.start(context, port)
            }
            ACTION_STREAM_STOP -> {
                TftFrameStream.stop()
            }
            ACTION_FIX -> {
                // Fix de banco: el telefono del banco no se mueve y el GPS crudo no da rumbo, asi que
                // el heading-up con guia no se puede ver aqui. Esta puerta inyecta un fix sintetico en el
                // flujo crudo (`rideFix`) y en `position` (el icono y el seguimiento), y con la guia
                // abierta la carta del movil y el panel pintado giran con el rumbo inyectado. Solo debug:
                // en release esta puerta no existe. `--ez off true` limpia el fix y vuelve a rumbo 0.
                if (intent.getBooleanExtra("off", false)) {
                    rideFix.value = null
                    KoveLog.add("banco", "fix de banco limpiado: sin fix crudo, la camara vuelve a rumbo 0")
                    return
                }
                val lat = extraDouble(intent, "lat", 41.6539)
                val lng = extraDouble(intent, "lng", -4.7245)
                val speed = extraDouble(intent, "speed", 8.0)
                val bearing = extraDouble(intent, "bearing", 0.0)
                rideFix.value = RideFix(lat, lng, speed.toFloat(), bearing.toFloat(), 5f, System.currentTimeMillis())
                KoveState.position.value = LatLng(lat, lng)
                KoveLog.add(
                    "banco",
                    "fix de banco: %.4f, %.4f a %.0f m/s y rumbo %.0f grados".format(lat, lng, speed, bearing),
                )
            }
            ACTION_TBT -> {
                // Tbt de banco: con la carta OSM el SDK no manda tbt (el NavView ni entra en
                // la composición), así que la carta de giro del móvil y la cabecera de la TFT
                // se ven aquí con un tbt sintético. Solo debug: en release esta puerta no existe.
                val instr = intent.getStringExtra("instr") ?: "Gire a la derecha por C. del Pez"
                val dist = intent.getIntExtra("dist", 250)
                val rem = intent.getIntExtra("rem", 5200)
                KoveState.tbt.value = TbtInfo(
                    maneuver = 2,
                    road = "C. del Pez",
                    distanceToStepMeters = dist,
                    remainingMeters = rem,
                    remainingSeconds = (rem * 60) / 1000,
                    totalMeters = rem + dist,
                    guidanceText = instr,
                )
                KoveLog.add("banco", "tbt de banco: «$instr», a $dist m, quedan $rem m")
            }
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
            // El banco de la app como fuente no tiene display: la medida del teléfono se pasa con la panel, y
            // el productor de pintado no la usa (la usa la mesa del espejo).
            phoneW = w,
            phoneH = h,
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

    /**
     * The burst bench (the reading of 2026-11-24: *no se muestra el aviso del modo y no se marcan los
     * iconos activos en modo UI*, con el jinete sin poder estar a la vez en la moto y en el USB). The
     * press cannot be driven from adb (the key arrives over BLE), so the bench calls the **core door**
     * the press uses: `RemoteControlManager.modeCardLines` + `ModeBurstRules.burst`. With the burst
     * live the panel is invalidated and the frame source composes once, so the two PNGs say what the
     * paint path produced: `tft_panel_layer.png` is the panel canvas alone (the cards, the ring canvas,
     * the burst), and `tft_burst_frame.png` is the composed frame the encoder receives. `tools/png-probe.py`
     * counts the accent pixels inside the band centre, and the reading is a number, not an impression.
     */
    private fun burstBench(context: Context) {
        val w = 600
        val h = 1024
        val ctx = context.applicationContext.createConfigurationContext(
            android.content.res.Configuration().apply { densityDpi = 320 },
        )
        val panel = TftPanelOverlay(ctx)
        // The collectors of the panel (the burst collector, the focus collector) live in `wireUi`, which
        // the service installs from `TftPaintPanel`; the bench installs them with a main-thread scope, so
        // the panel reacts to the state the same way the service panel does.
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main)
        panel.wireUi(scope)
        panel.ring.treeLive = true
        val ms = TftMapSource(context.applicationContext, w, h)
        val src = TftFrameSource(panel, ms, w, h)
        CameraMirror.publishPanel(
            CamSnap(40.4164, -3.7028, 15.0f, 0f, 0f, CameraMirror.FROM_PANEL), true,
        )
        val burstPath = java.io.File(context.getExternalFilesDir(null), "tft_burst_frame.png").absolutePath
        val done = java.util.concurrent.CountDownLatch(1)
        Thread {
            RemoteControlManager.mode.value = RemoteControlManager.Mode.MAP_ZOOM
            val (t, k) = RemoteControlManager.modeCardLines()
            RemoteControlManager.modeBurst.value =
                es.penlopjo.kovenav.core.ModeBurstRules.burst(t, k, System.currentTimeMillis())
            KoveLog.add(
                "debug",
                "banco del estallido: puerta del núcleo publicada (\"$t\" · \"$k\") · caja " +
                    panel.burstEdgesLog(),
            )
            // The panel layer is repainted on the compose that takes the dirty flag; the burst lives
            // 2000 ms, so the compose runs inside the life and the layer probe writes its PNG.
            panel.invalidate()
            val bmp = src.compose()
            runCatching {
                java.io.FileOutputStream(burstPath).use { f ->
                    bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, f)
                }
            }
            KoveLog.add("debug", "estallido: frame compuesto y volcado en $burstPath · ${src.statusLine()}")
            done.countDown()
        }.start()
        done.await(20, java.util.concurrent.TimeUnit.SECONDS)
    }

    /**
     * The ring bench (the second half of the reading of 2026-11-24: *no se marcan los iconos activos en
     * modo UI*). The field log said the owner was the phone (`modo UI: foco en + (mapa del móvil)`), and
     * `paintRing` answers on the chip of the focused key **of the panel**, so the question is a number:
     * does the panel register a measured chip for the key the ring is walking? The bench reproduces the
     * field state (UI mode, phone awake, owner `map`), warms the tiles so the panel is laid out, sets the
     * focus on `+` (the zoom tile), composes once and dumps the frame. The log prints the ring gates in
     * the same words `paintRing` reads, so the answer is `ringLive`, the focused key, the panel keys the
     * ring map has, and the yellow pixels `tools/png-probe.py` counts in the frame.
     */
    /**
     * Banco del anillo sin manillar: la ventana del PC (o un `am broadcast`) inyecta la tecla
     * por la **misma puerta** que el mando (`RemoteControlManager.onKey`), así el modo y la
     * propiedad de la cámara mandan igual: con la cámara de la TFT, ▲▼● zoom y recentran el
     * panel; con la del móvil, el móvil. Códigos DPAD a propósito: los VOLUME el sistema se los
     * lleva (volumePassesToSystem) y la tecla del banco no llegaría al mando.
     */
    private fun ringKeyBench(intent: Intent) {
        val word = intent.getStringExtra("key") ?: ""
        val code = when (word) {
            "up" -> KeyEvent.KEYCODE_DPAD_UP
            "down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "left" -> KeyEvent.KEYCODE_DPAD_LEFT
            "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "center" -> KeyEvent.KEYCODE_DPAD_CENTER
            else -> {
                KoveLog.add("banco", "banco: tecla del anillo desconocida: \"$word\" (up|down|left|right|center)")
                return
            }
        }
        // El foco lo fija el banco con `--es focus tft|map`: los modos de mapa sólo viven donde
        // hay mapa en frente (RemoteControlManager.mapScreenInFront); con el menú del móvil en
        // frente el anillo camina el menú y la tecla del banco movería el foco, no la cámara.
        val focusWord = intent.getStringExtra("focus") ?: ""
        if (focusWord.isNotEmpty()) {
            val owner = when (focusWord) {
                "tft" -> RemoteUiFocus.OWNER_TFT
                "map" -> "map"
                else -> {
                    KoveLog.add("banco", "banco: foco del anillo desconocido: \"$focusWord\" (tft|map)")
                    return
                }
            }
            RemoteUiFocus.activeOwner.value = owner
            KoveLog.add("banco", "banco: foco del anillo fijado a $focusWord")
        }
        // El modo lo fija el banco con `--es mode map-zoom|map-pan|ui`: con el menú del móvil
        // en frente el modo queda en UI y ▲▼ mueven el foco, no la cámara (campo 2026-12-23).
        val modeWord = intent.getStringExtra("mode") ?: ""
        if (modeWord.isNotEmpty()) {
            val m = when (modeWord) {
                "map-zoom" -> RemoteControlManager.Mode.MAP_ZOOM
                "map-pan" -> RemoteControlManager.Mode.MAP_PAN
                "ui" -> RemoteControlManager.Mode.UI
                else -> {
                    KoveLog.add("banco", "banco: modo desconocido: \"$modeWord\" (map-zoom|map-pan|ui)")
                    return
                }
            }
            RemoteControlManager.mode.value = m
            KoveLog.add("banco", "banco: modo del mando fijado a $modeWord")
        }
        val t = SystemClock.uptimeMillis()
        RemoteControlManager.onKey(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0, 0))
        RemoteControlManager.onKey(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0, 0))
        KoveLog.add("banco", "banco: tecla del anillo inyectada: $word (la puerta del mando manda)")
    }

    private fun ringBench(context: Context) {
        val w = 600
        val h = 1024
        val ctx = context.applicationContext.createConfigurationContext(
            android.content.res.Configuration().apply { densityDpi = 320 },
        )
        val panel = TftPanelOverlay(ctx)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main)
        panel.wireUi(scope)
        panel.ring.treeLive = true
        val ms = TftMapSource(context.applicationContext, w, h)
        val src = TftFrameSource(panel, ms, w, h)
        CameraMirror.publishPanel(
            CamSnap(40.4164, -3.7028, 15.0f, 0f, 0f, CameraMirror.FROM_PANEL), true,
        )
        val ringPath = java.io.File(context.getExternalFilesDir(null), "tft_ring_frame.png").absolutePath
        val done = java.util.concurrent.CountDownLatch(1)
        Thread {
            src.compose()
            val layer = KoveState.mapType.value
            val cells = ms.boxCells(40.4164, -3.7028, 15.0, layer, 0f)
            val t0 = android.os.SystemClock.elapsedRealtime()
            var cached = ms.countCached(40.4164, -3.7028, 15.0, layer, 0f)
            while (cached < cells && android.os.SystemClock.elapsedRealtime() - t0 < 12_000) {
                Thread.sleep(300)
                cached = ms.countCached(40.4164, -3.7028, 15.0, layer, 0f)
            }
            // The render registers the keys, so the lists are read **after** a compose, not before it.
            val appKeys = RemoteUiFocus.activeTargets().joinToString(" ") { it.key }
            RemoteUiFocus.activeOwner.value = RemoteUiFocus.OWNER_TFT
            val tftKeys = RemoteUiFocus.activeTargets().joinToString(" ") { it.key }
            // The field state, in the same flags the gate reads.
            KoveState.phoneAwake.value = true
            RemoteUiFocus.activeOwner.value = "map"
            RemoteControlManager.mode.value = RemoteControlManager.Mode.UI
            RemoteUiFocus.focused.value = es.penlopjo.kovenav.core.RemoteUiKeys.TILE_ZOOM_IN
            val live = RemoteControlManager.ringLive(RemoteControlManager.Mode.UI, "map")
            KoveLog.add(
                "debug",
                "banco del anillo: state del paseo reproducido (modo UI, móvil despierto, dueño map) · " +
                    "ringLive=$live · foco \"${RemoteUiFocus.focused.value}\" · treeLive=true · " +
                    "claves del dueño en frente: $appKeys · claves de la TFT: $tftKeys · " +
                    "ringAll del panel: ${panel.ring.ringAll.keys.joinToString(" ")} · " +
                    "calentado ${android.os.SystemClock.elapsedRealtime() - t0} ms · teselas $cached de $cells",
            )
            panel.invalidate()
            val bmp = src.compose()
            runCatching {
                java.io.FileOutputStream(ringPath).use { f ->
                    bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, f)
                }
            }
            KoveLog.add("debug", "anillo: frame compuesto y volcado en $ringPath")
            done.countDown()
        }.start()
        done.await(20, java.util.concurrent.TimeUnit.SECONDS)
    }

    companion object {
        const val ACTION_START = "es.penlopjo.kovenav.DEBUG_TFT"
        const val ACTION_PROBE = "es.penlopjo.kovenav.DEBUG_TFT_PROBE"
        const val ACTION_PROBE_AGAIN = "es.penlopjo.kovenav.DEBUG_TFT_PROBE_AGAIN"
        const val ACTION_PROBE_SURFACE = "es.penlopjo.kovenav.DEBUG_TFT_PROBE_SURFACE"
        const val ACTION_PAN = "es.penlopjo.kovenav.DEBUG_TFT_PAN"
        const val ACTION_PAN_ARM = "es.penlopjo.kovenav.DEBUG_TFT_PAN_ARM"
        const val ACTION_PAINT = "es.penlopjo.kovenav.DEBUG_TFT_PAINT"
        const val ACTION_PAINT_CLEAN = "es.penlopjo.kovenav.DEBUG_TFT_PAINT_CLEAN"
        const val ACTION_HYBRID = "es.penlopjo.kovenav.DEBUG_TFT_HYBRID"
        const val ACTION_SATELLITE = "es.penlopjo.kovenav.DEBUG_TFT_SATELLITE"
        const val ACTION_NIGHT = "es.penlopjo.kovenav.DEBUG_TFT_NIGHT"
        const val ACTION_NAV = "es.penlopjo.kovenav.DEBUG_TFT_NAV"
        const val ACTION_VENTANA = "es.penlopjo.kovenav.DEBUG_TFT_VENTANA"
        const val ACTION_DUMPNAV = "es.penlopjo.kovenav.DEBUG_TFT_DUMPNAV"
        const val ACTION_BURST = "es.penlopjo.kovenav.DEBUG_TFT_BURST"
        const val ACTION_RING = "es.penlopjo.kovenav.DEBUG_TFT_RING"
        const val ACTION_RINGKEY = "es.penlopjo.kovenav.DEBUG_TFT_RINGKEY"
        const val ACTION_TOUCH = "es.penlopjo.kovenav.DEBUG_TFT_TOUCH"
        const val ACTION_KEY = "es.penlopjo.kovenav.DEBUG_TFT_KEY"
        const val ACTION_MIRROR_DOOR = "es.penlopjo.kovenav.DEBUG_TFT_MIRROR"
        const val ACTION_A11Y = "es.penlopjo.kovenav.DEBUG_TFT_A11Y"
        const val ACTION_SWIPE = "es.penlopjo.kovenav.DEBUG_TFT_SWIPE"
        const val ACTION_REMOTE = "es.penlopjo.kovenav.DEBUG_REMOTE"
        const val ACTION_STREAM = "es.penlopjo.kovenav.DEBUG_TFT_STREAM"
        const val ACTION_TBT = "es.penlopjo.kovenav.DEBUG_TFT_TBT"
        const val ACTION_STREAM_STOP = "es.penlopjo.kovenav.DEBUG_TFT_STREAM_STOP"
        const val ACTION_FIX = "es.penlopjo.kovenav.DEBUG_TFT_FIX"

        /** El extra numerico como sea que llegue: el `am` del telefono del banco no manda los `--ef`
         *  (medido 2026-12-23: `--ei` si, `--ef` no), asi que la puerta acepta Number o String y
         *  deja el defecto si no llega ninguno. */
        private fun extraDouble(intent: Intent, key: String, def: Double): Double {
            val e = intent.extras?.get(key) ?: return def
            return when (e) {
                is Number -> e.toDouble()
                is String -> e.toFloatOrNull()?.toDouble() ?: def
                else -> def
            }
        }
    }
}
