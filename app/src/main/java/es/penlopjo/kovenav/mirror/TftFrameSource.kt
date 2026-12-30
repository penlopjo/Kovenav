package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.os.SystemClock
import android.view.View
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import es.penlopjo.kovenav.core.CamSnap
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapLayers
import es.penlopjo.kovenav.core.MapSource
import es.penlopjo.kovenav.core.MapViewKind
import es.penlopjo.kovenav.core.OsmViewStore
import es.penlopjo.kovenav.core.MapSourceStore
import es.penlopjo.kovenav.core.MapTrackStore
import es.penlopjo.kovenav.core.ModeBurstRules
import es.penlopjo.kovenav.core.OfflineMapsStore
import es.penlopjo.kovenav.core.PanelLayers
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.kove.RemoteControlManager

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
 * The app has everything needed to draw the frame: the map tiles (cached), the panel view tree, the
 * ring and the tiles. [compose] puts them in one 600x1024 [Bitmap], the same size as the bike screen,
 * and the GL writer gives that bitmap to the encoder. No display, no screen, no compositor: the phone
 * can be in the pocket and asleep, and the head unit shows what the app painted.
 *
 * **The map is a tile cache, not one image per camera.** The frame composes from the tiles already in
 *  memory, so a handlebar pan slides the road under the rider at the frame rate, and the network only
 *  answers the edge tiles that enter the screen (see [TftMapSource]). The first model — one Static Maps
 *  picture per camera — jumped: the picture arrived 1–2 s after each pan, centred on the new camera.
 *
 * **The route is drawn by the app, from the road the SDK published.** Paint mode has no `GoogleMap`, so
 *  [MapRouteOverlay] (polylines added to a live map) cannot exist here. `KoveState.routeEnvelope` is the
 *  polyline `Navigator.routeSegments` gave the phone, and [TftRoutePaint] draws it with [MapProject] —
 *  the same projection the tiles are painted with, inside the same rotation, so the blue line lands on
 *  the road, not beside it. The pins and the chevron are drawn in screen space: the HUD does not turn.
 *
 * **The map is heading-up.** The tile layer is rotated by `-bearing` around the camera, so the road the
 *  rider drives is up, and the tile box the fetcher asks is the square the rotated screen sweeps (see
 *  [MapProject.tileBox]). The panel layer is painted **outside** the transform: the cards, the ring and
 *  the letters never rotate around the rider.
 *
 * **The panel is a cached layer.** The view tree is drawn into [panelBmp] **only when it invalidated
 *  itself** (the ring focus, a chip row, a panel opening, a card that rebuilt), and a normal frame is
 *  the map blits plus one blit of that layer. The measured cost of the first paint loop was a full
 *  `renderAll` + `measure` + `layout` + `draw` of the whole tree every frame, which put the loop at
 *  8–17 Hz. A frame that changes nothing in the panel pays one bitmap blit; the tile blits and the
 *  upload are measured per stage in [costLine], so the field log says where the time goes.
 *
 * **A frame is painted only when something changed** ([needsPaint]): the camera moved, the panel
 *  invalidated, or tiles arrived. Nothing changed means no bitmap work, no upload, no encoder frame:
 *  the head unit keeps showing the last picture, and the battery keeps the cycles.
 *
 * The view tree is touched on **one** thread: the service composes on the main thread, and the panel
 * renders the state changes on the main thread too. The map request runs on the fetcher thread in
 * [TftMapSource] (the network on the main thread was measured as `NetworkOnMainThreadException` in the
 * bench).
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

    private var bitmap: Bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap)

    /** The panel layer: the view tree drawn once, blitted on every frame. */
    private val panelBmp: Bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
    private val panelCanvas = Canvas(panelBmp)

    /** The camera the last painted frame used, so a press that did not move the camera costs nothing. */
    private var lastCamKey = ""
    private var lastRouteKey = ""
    private var lastDrawn = -1

    /** La carta OSM (Mapsforge) de este frame source: `null` hasta que el rider escoge OSM y una
     *  zona carga. Vive aquí porque [compose] decide por frame qué carta pinta (Google o Mapsforge).
     *  Ver [TftOsmMap] para la rejilla de 512 px y el giro clonado de [MapProject.tilesTransform]. */
    private var osmMap: TftOsmMap? = null

    /** Llegadas del cache OSM en el último cuadro pintado: la puerta de repaint del camino OSM,
     *  igual que `lastDrawn` en el de Google. */
    @Volatile private var lastOsmArrivals = 0

    /** Si el último cuadro pintó la carta OSM: lo leen la lavada nocturna y [statusLine]. */
    @Volatile private var osmPainting = false

    /** Zona cuyo `.map` no cargó: no se reintenta cada latido (una línea, y la carta sigue con
     *  Google hasta reinicio o hasta que el rider escoja otra zona). */
    private var osmFailedZone: String? = null

    /** Si la línea «escogiste OSM y no hay .map» ya se escribió (norma dura 5: una por cambio). */
    private var osmNoZoneLogged = false

    /** The measured stages, printed in [costLine] so the field reads the frame cost, not a guess. */
    @Volatile private var panelMs = 0L
    @Volatile private var tilesMs = 0L
    @Volatile private var routeMs = 0L
    @Volatile private var blitMs = 0L
    @Volatile private var frameMs = 0L
    /** The sections the panel painted on the last pass, printed in the cost line. */
    @Volatile private var lastDirty = emptySet<String>()
    /** El clip del último pintado de capa, en px del lienzo. */
    @Volatile private var lastClip: IntArray? = null
    /** La última puerta que invalidó el lienzo entero (el anillo, el modo, la gate). */
    @Volatile private var lastFull = ""
    /** El centro del área que el rider ve (las bandas medidas), en px del lienzo. Se lee en la línea de
     *  coste, y el campo lo compara con la flecha y la bandera de llegada. */
    @Volatile private var lastCentre = intArrayOf(0, 0)
    /** La vista que trajo el rect sucio más grande del frame. */
    @Volatile private var lastWho = ""

    /** The last handlebar step (a pan, a zoom, a follow), stamped by the kick. The number the rider
     *  feels is not the frame cost alone: it is the time from the press to the frame that carries it. */
    @Volatile private var lastStepAt = 0L
    @Volatile private var stepLatMs = 0L

    /** The service stamps the press from the kick door, so the compose measures the press→frame time. */
    fun markStep() { lastStepAt = SystemClock.elapsedRealtime() }

    /** Is there a new picture to send? The camera, the panel layer and the tiles that arrived are the
     *  three things that can change what the rider sees. */
    fun needsPaint(): Boolean {
        val cam = CameraMirror.panelCam.value
        val key = keyOf(cam)
        val rk = routeKeyOf()
        val osm = osmMap
        val osmZone = osmZoneToOpen()
        val tileSignal = when {
            // La carta OSM abierta y al día: la puerta de repaint es la llegada de teselas a su cache
            // (Mapsforge no expone tamaño de cache; las llegadas sí, ver TftOsmMap.onChange).
            osm != null && osm.slug == osmZone -> osm.arrivals() != lastOsmArrivals
            // Se quiere OSM y la carta aún no está abierta (o la zona cambió): hay una puerta que
            // abrir; pinta un cuadro.
            osmZone != null -> true
            // Google: teselas que han llegado a su cache.
            cam != null -> mapSrc.countCached(cam.lat, cam.lng, cam.zoom.toDouble(), KoveState.mapType.value, cam.bearing,
                lastCentre[0].toFloat(), lastCentre[1].toFloat()) > lastDrawn
            else -> false
        }
        // The flag is peeked here and taken in [compose]: a tick that skips the frame must leave the
        // panel repaint for the next tick.
        return key != lastCamKey || rk != lastRouteKey || panel.peekPanelDirty() || tileSignal
    }

    /** The painted frame. The GL writer receives it, and the bench dumps it as PNG. */
    fun compose(): Bitmap {
        val t0 = SystemClock.elapsedRealtime()
        val cam = CameraMirror.panelCam.value
        val key = keyOf(cam)
        val rk = routeKeyOf()
        // The panel layer is repainted only when the tree invalidated: `renderAll` + layout + draw of
        // the whole tree is the expensive part of a frame, and the tree changes on presses, not on
        // every frame tick. **El banco midió el precio del paso de todo el árbol**: `panel 46 ms` en el
        // peor latido (`tmp/bench/2026-11-27-bank5/`), porque la firma era única y un latido de GPS
        // reconstruía cada carta. El paso es por sección ([PanelLayers]), y el `measure` + `layout` del
        // árbol se paga sólo cuando cambió una sección que puede empujar la banda.
        if (panel.takePanelDirty() || panel.bandLayoutPending) {
            val t1 = SystemClock.elapsedRealtime()
            tftTrace("KoveNav TFT panel render") { panel.renderAll() }
            val dirty = panel.takeDirtySections()
            lastDirty = dirty
            if (PanelLayers.needsLayout(dirty) || panel.isLayoutRequested || panel.bandLayoutPending) {
                tftTrace("KoveNav TFT panel layout") {
                    panel.layoutPaintedPanel(width, height)
                }
                // Moving or closing a card also exposes its old pixels in the cached layer.
                panel.invalidateTagged("panel-layout")
            }
            // **El `draw` de la capa se paga por rect, no por pantalla.** Los rects que las vistas
            // invalidaron desde el último frame ([TftPanelOverlay.invalidateChildInParent]) se unen, y el
            // lienzo se recorta a esa unión: la barra que se mueve a 1 Hz paga su rect, no los 600x1024
            // (`panel 17 ms ninguna` en `tmp/bench/2026-11-27-bank6/`). Sin rects no hay pintado de capa.
            val (rects, whoTag) = panel.takeDirty()
            lastWho = whoTag
            // Include explicit view invalidations as well as section bounds: guidance and focus can
            // change without changing a section signature. Full doors still repaint the whole layer.
            val sectionsRect = PanelLayers.union(panel.sectionRects(dirty) + rects)
            val clip = if (panel.takeFullDoor()) intArrayOf(0, 0, width, height) else sectionsRect
            lastClip = clip
            if (clip != null) {
                panelCanvas.withClip(clip[0], clip[1], clip[2], clip[3]) {
                    // La capa se borra **dentro del rect sucio** (CLEAR). La `eraseColor` de la bitmap entera
                    // estaba justo antes de este bloque, y vaciaba la capa **fuera** del rect: las cartas del
                    // rider desaparecían y el árbol tenía que repintarse entero para volver a llenarlas
                    // (`quien raiz` en los 749 frames de `tmp/bench/2026-11-27-bank17/`).
                    panelCanvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    tftTrace("KoveNav TFT panel draw") { panel.draw(panelCanvas) }
                }
            }
            lastFull = panel.takeFullTag()
            panelMs = SystemClock.elapsedRealtime() - t1
            probePanelLayer()
        }
        // Norma dura 5: la puerta pintada también suelta línea, y fuera del `if` de capa sucia:
        // el panel pintado no está attachado a ninguna ventana (el cuadro se compone fuera de
        // pantalla), así que `post`/`postDelayed` se quedarían en cola, y con la guía quieta no hay
        // capa sucia que dispare el bloque de arriba. El tick se llama directo desde el hilo de
        // pintado y la puerta está sincronizada (PanelTraceGate.line).
        panel.traceTick(SystemClock.uptimeMillis())
        val t2 = SystemClock.elapsedRealtime()
        canvas.drawColor(Color.rgb(20, 27, 34))
        var drawn = 0
        // **El centro del área que el rider ve** (las bandas medidas, `MapCentre.visibleCentre`). La cámara,
        // la flecha del rider y la bandera de llegada se pintan aquí, no en `(w/2, h/2)`.
        val centre = panel.visibleCentre()
        lastCentre = centre
        if (cam != null) {
            // La carta que el rider escogió: Mapsforge (`.map` descargado) o teselas de Google. La
            // decisión es la misma que lee [needsPaint] ([osmZoneToOpen]), para que las dos puertas
            // no se contradigan.
            val osmZone = osmZoneToOpen()
            val osm: TftOsmMap? = if (osmZone != null) {
                val m = osmMap ?: TftOsmMap(panel.context, width, height).also { osmMap = it }
                if (m.open(osmZone)) {
                    osmFailedZone = null
                    osmNoZoneLogged = false
                    m
                } else {
                    // open() ya escribió su línea; hasta que el `.map` exista pinta Google.
                    osmFailedZone = osmZone
                    null
                }
            } else {
                osmMap?.close()
                osmMap = null
                if (MapSourceStore.source.value != MapSource.Osm) osmNoZoneLogged = false
                else if (OfflineMapsStore.library.value.zones.isEmpty() && !osmNoZoneLogged) {
                    osmNoZoneLogged = true
                    KoveLog.add("mapa", "escogiste OSM y no has descargado ninguna zona: la carta sigue con Google")
                }
                null
            }
            osmPainting = osm != null
            if (osm != null) {
                // Misma rejilla y mismo giro que la ruta ([MapProject.tilesTransform], 512 px):
                // la ruta cae sobre la carretera sin tocar TftRoutePaint.
                drawn = tftTrace("KoveNav TFT osm draw") {
                    osm.draw(canvas, cam.lat, cam.lng, cam.zoom.toInt().coerceIn(3, 21), cam.bearing,
                        centre[0].toFloat(), centre[1].toFloat())
                    1
                }
                lastOsmArrivals = osm.arrivals()
            } else {
                tftTrace("KoveNav TFT tile request") {
                    mapSrc.request(cam.lat, cam.lng, cam.zoom.toDouble(), KoveState.mapType.value, cam.bearing, centre[0].toFloat(), centre[1].toFloat())
                }
                // Tiles from memory only: the road slides with the camera at the frame rate, and the edges
                // fill as the fetcher thread answers. A missing tile is the base background, never a black
                // panel with the phone asleep. The tile layer is turned by the rider's bearing (heading-up),
                // and the route line is drawn with the same projection, inside the same transform.
                drawn = tftTrace("KoveNav TFT tile draw") {
                    mapSrc.drawTiles(canvas, cam.lat, cam.lng, cam.zoom.toDouble(), frameMapType(), cam.bearing, centre[0].toFloat(), centre[1].toFloat())
                }
            }
        }
        tilesMs = SystemClock.elapsedRealtime() - t2
        // Night mode, roads only: the awake map goes through the SDK's FORCE_NIGHT and paints dark
        // navy tiles (#404B65, measured on the phone). The tile server has no night layer, so the
        // asleep frame darkens the day tiles with a translucent navy wash instead — the route, the
        // pins and the panel keep their bright colours. Satellite/hybrid has no night variant in
        // either mode, so it is left untouched.
        // Night mode: the official 2D Tiles tiles already carry the dark style, so the wash is
        // only the fallback for the mt1 path (roads, prototype off) and for satellite/hybrid/terrain,
        // where no night variant exists.
        val roads = KoveState.mapType.value == com.google.android.gms.maps.GoogleMap.MAP_TYPE_NORMAL
        // La carta OSM siempre es tema de día (OSMARENDER): de noche se lava con el mismo navy que
        // el Google asleep. La regla de Google queda como estaba (no reescribir lo vivo).
        val osmWash = osmPainting && KoveState.nightMode.value
        val googleWash = KoveState.nightMode.value && !(roads && Tft2DTiles.enabled) &&
            !MapLayers.isSatellite(KoveState.mapType.value) &&
            KoveState.mapType.value != com.google.android.gms.maps.GoogleMap.MAP_TYPE_TERRAIN
        if (osmWash || googleWash) {
            canvas.drawColor(Color.argb(170, 0x40, 0x4B, 0x65))
        }
        val tR = SystemClock.elapsedRealtime()
        if (cam != null) {
            // The route the SDK published, the trail the rider drove, the pins of the stops and the
            // rider's chevron. Paint mode has no `GoogleMap`, so the app draws the road itself
            // (`TftRoutePaint`), from `KoveState.routeEnvelope`.
            tftTrace("KoveNav TFT route draw") {
                TftRoutePaint.draw(canvas, cam, width, height, panel.resources.displayMetrics.density * TftFrameScale.ELEMENT_SCALE, centre[0].toFloat(), centre[1].toFloat())
            }
        }
        routeMs = SystemClock.elapsedRealtime() - tR
        val t3 = SystemClock.elapsedRealtime()
        tftTrace("KoveNav TFT panel blit") { canvas.drawBitmap(panelBmp, 0f, 0f, null) }
        blitMs = SystemClock.elapsedRealtime() - t3
        lastCamKey = key
        lastRouteKey = rk
        lastDrawn = drawn
        frameMs = SystemClock.elapsedRealtime() - t0
        frameWindow.add(frameMs.toInt())
        if (key != keyOf(cam) && lastStepAt > 0) stepLatMs = SystemClock.elapsedRealtime() - lastStepAt
        return bitmap
    }

    /** La fuente de cartografía viaja en la clave: conmutar Google↔OSM es un cambio que fuerza un
     *  cuadro (el que abre o cierra [TftOsmMap]), igual que un paneo. */
    /**
     * La zona que este cuadro debe abrir con Mapsforge, o `null` si pinta Google: el rider no ha
     * escogido OSM, no hay zona descargada, o el `.map` de la zona ya falló ([osmFailedZone], que no
     * se reintenta cada latido). Pura: sin log ni efectos, para que [needsPaint] y [compose] decidan
     * lo mismo sin doble escritura.
     */
    private fun osmZoneToOpen(): String? {
        if (MapSourceStore.source.value != MapSource.Osm) return null
        // Con la vista en ortofoto no se abre Mapsforge: la foto es el fondo y las teselas
        // llegan por el WMTS del IGN ([OrtoSource]), no por el `.map`.
        if (OsmViewStore.view.value == MapViewKind.ORTO) return null
        val zone = OfflineMapsStore.library.value.zones.firstOrNull()?.slug ?: return null
        return if (zone == osmFailedZone) null else zone
    }

    /** La capa que pinta el cuadro: con motor OSM y vista en ortofoto, la tesela del WMTS del
     *  IGN ([MapLayers.ORTO_MAP_TYPE]); el resto, la capa de Google en vigor. */
    private fun frameMapType(): Int =
        if (MapSourceStore.source.value == MapSource.Osm && OsmViewStore.view.value == MapViewKind.ORTO) {
            MapLayers.ORTO_MAP_TYPE
        } else {
            KoveState.mapType.value
        }

    private fun keyOf(cam: CamSnap?): String =
        cam?.let {
            "${it.lat}-${it.lng}-${it.zoom}-${it.bearing}-${it.tilt}-${MapSourceStore.source.value.key}-" +
                OsmViewStore.view.value.name
        } ?: "null"

    /** The route data the frame draws: the road the SDK published, the trail driven, the stops whose
     *  coordinates have arrived, the palette the line colors come from, and the GPX layers of the
     *  rider ([trackKey]). A point that arrives is a new line the rider must see, so the sizes are
     *  the key, not a flag the panel owns. */
    private fun routeKeyOf(): String =
        "${KoveState.routeEnvelope.value.size}-${KoveState.traveledRoute.value.size}-" +
            "${RouteStore.coords.value.size}-${KoveState.nightMode.value}-${KoveState.navRunning.value}-" +
            trackKey()

    /** Las capas GPX (Todo Fase D, D5): su firma es el recuento y el estado de cada track
     *  (puntos, visible, invertida, estilo), así que importar, esconder, invertir o ciclar el
     *  estilo repinta el cuadro aunque la cámara no se mueva. */
    private fun trackKey(): String = MapTrackStore.tracks.value.joinToString("-") {
        "${it.id.hashCode()}:${it.points.size}:${it.visible}:${it.inverted}:" +
            "${it.style.color}:${it.style.width}:${it.style.alpha}"
    }

    /** The bench line: the picture the app painted, with the counters the field reads. */
    fun statusLine(): String {
        val osmTag = when {
            frameMapType() == MapLayers.ORTO_MAP_TYPE -> " · Ortofoto PNOA (IGN, CC-BY)"
            osmPainting -> " · OSM ${osmMap?.slug ?: "?"} · llegadas ${osmMap?.arrivals() ?: 0}"
            else -> ""
        }
        return "${mapSrc.statusLine()} · tejas ${panel.javaClass.simpleName} · ${width}x$height · ${costLine()} · frame TILE_PX ${TftFrameScale.TILE_PX} x ELEMENT_SCALE ${TftFrameScale.ELEMENT_SCALE}$osmTag"
    }

    /** Cierre explícito de la carta OSM: [MirrorService] la llama al morir para soltar el `.map` y
     *  el cache de teselas (48 teselas de 512 px no deben vivir más que el servicio). */
    fun disposeOsm() {
        osmMap?.close()
        osmMap = null
    }

    /** The frame cost, measured in the phone: the panel layer, the tile blits, the layer blit, and the
     *  whole compose. The GL upload is measured by [GlFrameWriter] in its own line. */
    fun costLine(): String =
        "frame ${frameMs} ms (panel ${panelMs} ms ${PanelLayers.logOf(lastDirty)} ${PanelLayers.clipLog(lastClip)}${if (lastWho.isEmpty()) "" else " quien $lastWho"}${if (lastFull.isEmpty()) "" else " full $lastFull"} · teselas ${tilesMs} · ruta ${routeMs} · capa ${blitMs} · centro ${lastCentre[0]},${lastCentre[1]}) · " +
            "paso→frame ${stepLatMs} ms · ${frameWindowLine()}"

    /** **La ventana de frames, no la última muestra.** El banco (`tools/tft-bank.ps1`) cogía `frame N ms` del
     *  latido: una muestra por segundo, y la muestra caía en el frame de la puerta (`frame p50 16 · p90 22`
     *  idéntico en cinco builds, `tmp/bench/2026-11-27-bank17..bank21/`). La meta `frame p90 < 13 ms` se
     *  mide sobre **todos** los frames de la ventana: los ms de cada frame se acumulan aquí, y el latido
     *  escribe los percentiles. La ventana se vacía al escribir.
     */
    private val frameWindow = ArrayList<Int>()

    private fun frameWindowLine(): String {
        if (frameWindow.isEmpty()) return "frame ms en 0 frames"
        val s = frameWindow.sorted()
        val p50 = s[(s.size * 50) / 100]
        val p90 = s[((s.size - 1) * 90 + 99) / 100]
        val out = "frame ms en ${s.size} frames · p50 $p50 · p90 $p90 · max ${s.last()}"
        frameWindow.clear()
        return out
    }

    /** TEMPORARY FIELD PROBE (`tft_panel_layer.png`), the reading of 2026-11-24: *no se muestra el
     *  aviso del modo y no se marcan los iconos activos en modo UI*. The ring canvas (the ring, the key
     *  label, the burst) is drawn in `dispatchDraw`, and the rider reads nothing. The probe dumps the
     *  panel layer once per burst, so the PNG says if the ring canvas reaches the layer the frame blits.
     *  It is removed after the reading. */
    private var probeWords = ""
    private fun probePanelLayer() {
        val b = RemoteControlManager.modeBurst.value ?: return
        if (!ModeBurstRules.visible(b, System.currentTimeMillis())) return
        val words = "${b.title}|${b.keys}"
        if (words == probeWords) return
        probeWords = words
        runCatching {
            java.io.FileOutputStream(
                java.io.File(panel.context.getExternalFilesDir(null), "tft_panel_layer.png"),
            ).use { f -> panelBmp.compress(Bitmap.CompressFormat.PNG, 100, f) }
        }
    }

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

    /** Copy on the paint thread; compression can then run without blocking it. */
    internal fun snapshot(): Bitmap = checkNotNull(bitmap.copy(Bitmap.Config.ARGB_8888, false))
}
