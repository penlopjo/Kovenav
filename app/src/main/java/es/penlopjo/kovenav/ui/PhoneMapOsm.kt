package es.penlopjo.kovenav.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.CamSnap
import es.penlopjo.kovenav.core.Geo
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.MapBottomBand
import es.penlopjo.kovenav.core.MapLeftBand
import es.penlopjo.kovenav.core.MapTopBand
import es.penlopjo.kovenav.core.MapTrackStore
import es.penlopjo.kovenav.core.MapTracks
import es.penlopjo.kovenav.core.carriedBearing
import es.penlopjo.kovenav.core.mapHeadingBearing
import es.penlopjo.kovenav.core.rideFix
import es.penlopjo.kovenav.core.onRouteCourse
import es.penlopjo.kovenav.core.OfflineMapsStore
import es.penlopjo.kovenav.ui.theme.KoveSp
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.Rotation
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.android.view.MapView
import org.mapsforge.map.layer.cache.InMemoryTileCache
import org.mapsforge.map.layer.renderer.TileRendererLayer
import com.google.android.gms.maps.model.LatLng
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * La carta del móvil con la cartografía descargada (P5a): el mismo `.map` que pinta la TFT, en la
 * ventana del teléfono, cuando el rider escoge «OSM (Mapsforge)» en Ajustes. El motor no cambia y
 * el conmutador tampoco: esta puerta sólo cambia **qué** pinta el hueco `map` de [PhoneMapScreen],
 * nunca cómo se dibuja la carta (norma dura 3: la regla vive en `MapSourceStore`/`OfflineMapsStore`
 * y las dos superficies leen los mismos Flows).
 *
 * A diferencia de la TFT (`mirror/TftOsmMap.kt`) aquí **sí** hay ventana: el `MapView` de Mapsforge
 * se hospeda en un `AndroidView` y su `LayerManager` trabaja solo. El seguimiento es el mismo punto
 * que pegó a la carretera la guía (`KoveState.position`), z15 por ahora. **La carta gira con el
 * rumbo del GPS crudo, con guía o sin ella** (decisión del rider 2026-12-26, que canceló la 5a
 * «norte arriba fuera de guía»: sin destino, con seguimiento, la carta no giraba), la misma regla
 * que el follow del panel (`core/RideFix.kt: mapHeadingBearing`), y el icono del rider lleva
 * flecha cuando el GPS trae dirección. Los botones del raíl (norte, centrar, zoom) pagan por
 * [PhoneOsmControls] (decisión 3a).
 *
 * La lección del spike (`ffbfa55`) viaja aquí: la `GraphicFactory` se crea **siempre** con un context
 * real de la aplicación; comprobar `INSTANCE == null` no basta porque nace con context nulo y revienta
 * en `getCacheDir()` al primer uso.
 */
@Composable
internal fun PhoneOsmMap(modifier: Modifier = Modifier, zone: String?) {
    if (zone == null) {
        // Sin zona no hay carta que pintar: la palabra suave vive aquí y el aviso contextual ya lo
        // dio Ajustes al conmutar (`MapSource.warnsNoZone`). Una sola línea por zona (norma dura 5).
        LaunchedEffect(zone) {
            KoveLog.add(
                "mapa",
                "escogiste OSM y no has descargado ninguna zona: la carta del móvil se queda sin mapa",
            )
        }
        Box(modifier = modifier.background(kovePalNow().screen), contentAlignment = Alignment.Center) {
            Text("Descarga una zona en Ajustes → Mapas offline", color = kovePalNow().soft)
        }
        return
    }
    val position by KoveState.position.collectAsState()
    val envelope by KoveState.routeEnvelope.collectAsState()
    val navRunning by KoveState.navRunning.collectAsState()
    val fix by rideFix.collectAsState()
    val northLock by KoveState.northLock.collectAsState()
    // Las bandas medidas (norma dura 4): el encuadre centro a su centroide en el centro del área
    // que el rider ve, no en el centro de píxeles del `MapView` (campo 2026-12-28: la carta
    // encuadró la ruta y su centro quedó bajo el raíl de la izquierda).
    val bandLeft by MapLeftBand.edgePx.collectAsState()
    val bandTop by MapTopBand.bandPx.collectAsState()
    val bandBottom by MapBottomBand.topPx.collectAsState()
    val density = LocalDensity.current
    var mapView by remember { mutableStateOf<MapView?>(null) }
    // El pan del dedo pausa al seguidor (queja del rider 2026-12-29); el punto de pausa es la
    // medida para reanudar solo cuando la moto se mueve (la regla pura: `MapCentre.osmFollowStep`).
    var panPaused by remember { mutableStateOf(false) }
    var pausePoint by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    // La ventana medida (norma dura 4: las bandas se miden, nunca se presupuestan): el zoom de
    // encuadre necesita los píxeles reales del hueco del mapa, no un ancho de catálogo.
    var viewPx by remember { mutableStateOf(0) }
    var viewPy by remember { mutableStateOf(0) }
    var routeLayer by remember { mutableStateOf<PhoneOsmRouteLayer?>(null) }
    var trackLayer by remember { mutableStateOf<PhoneOsmTrackLayer?>(null) }
    var riderLayer by remember { mutableStateOf<PhoneOsmRiderLayer?>(null) }
    var heading by remember { mutableStateOf(0f) }
    // El rumbo que lleva la flecha del icono del rider: el del GPS crudo cuando lo trae válido
    // (parado, conserva el último — la regla de la flecha, `carriedBearing`). Vivo aunque el
    // norte del raíl bloquee la carta: la flecha señala el camino aunque el mapa esté al norte.
    var gpsBearing by remember { mutableStateOf<Float?>(null) }
    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned {
                    viewPx = it.size.width
                    viewPy = it.size.height
                },
            factory = { ctx ->
                AndroidGraphicFactory.createInstance(ctx.applicationContext)
                val store = OfflineMapsStore.mapFile(ctx, zone)
                MapView(ctx).apply {
                    val layer = TileRendererLayer(
                        InMemoryTileCache(TILE_CACHE_TILES),
                        MapFile(store),
                        model.mapViewPosition,
                        AndroidGraphicFactory.INSTANCE,
                    )
                    layer.setXmlRenderTheme(MapsforgeThemes.OSMARENDER)
                    addLayer(layer)
                    // Las capas GPX del rider (Todo Fase D, D5): debajo de la ruta planificada,
                    // la track es contexto y la carretera activa manda. El mismo Flow que leen el
                    // overlay de Google y la TFT (norma dura 3): el campo 2026-12-28 importó una
                    // track con la carta OSM puesta y no se pintó nada — D5 faltaba en esta superficie.
                    val tl = PhoneOsmTrackLayer(AndroidGraphicFactory.INSTANCE)
                    addLayer(tl)
                    trackLayer = tl
                    // La ruta planificada (P5c): en OSM el SDK no pinta línea, así que la capa la
                    // paga con el estilo de la línea de Google: azul continuo sin caja (decisión
                    // del rider 2026-12-28). La TFT mantiene su amarillo sobre caja negra.
                    val rl = PhoneOsmRouteLayer(AndroidGraphicFactory.INSTANCE)
                    addLayer(rl)
                    routeLayer = rl
                    // El icono del rider (la misma palabra que la TFT: punto azul, anillo y halo).
                    val rider = PhoneOsmRiderLayer(AndroidGraphicFactory.INSTANCE)
                    addLayer(rider)
                    riderLayer = rider
                    model.mapViewPosition.setZoomLevel(ZOOM)
                    mapView = this
                }
            },
            onRelease = { it.destroy() },
        )
        // La atribución ODbL (P6) cuelga de la carta que la lleva: la misma palabra que «Atribuciones»
        // en Ajustes, en la fuente meta y la tinta suave de la tabla (norma dura 1, sin literales).
        Text(
            "© OpenStreetMap contributors · BBBike · mapsforge",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .background(kovePalNow().fill),
            fontSize = KoveSp.META.sp,
            color = kovePalNow().soft,
        )
    }
    // El seguimiento: cada punto pegado a la carretera manda el centro; el `LayerManager` del
    // `MapView` repinta solo al cambiar la posición (no hace falta un repaint manual).
    LaunchedEffect(position, zone) {
        val p = position ?: return@LaunchedEffect
        // La misma regla que la Google (`MapPreviewCamera`: overview fuera de guía y con ruta):
        // con ruta y fuera de guía el cuadro es de la ruta y del rider; el seguimiento lo tiraría
        // de vuelta al rider en cada fix (campo 2026-12-28: el corredor encuadrado volvía a ti).
        if (KoveState.navRunning.value || KoveState.routeEnvelope.value.isEmpty()) {
            val mv = mapView?.model?.mapViewPosition ?: return@LaunchedEffect
            val c = mv.center ?: return@LaunchedEffect
            val pp = pausePoint
            val step = MapCentre.osmFollowStep(
                panPaused,
                Geo.meters(c.latitude, c.longitude, p.latitude, p.longitude),
                pp?.let { Geo.meters(it.first, it.second, p.latitude, p.longitude) } ?: 0.0,
            )
            when (step) {
                MapCentre.OsmFollowStep.FOLLOW_RIDER -> mv.setCenter(LatLong(p.latitude, p.longitude))
                MapCentre.OsmFollowStep.HOLD_PAN -> if (!panPaused) {
                    panPaused = true
                    pausePoint = p.latitude to p.longitude
                    // Puerta del rider (norma dura 5): la pausa se ve en el log de campo.
                    KoveLog.add("mapa", "carta OSM: pan del rider: el seguidor se pausa hasta que la moto se mueva")
                }
                MapCentre.OsmFollowStep.RESUME -> {
                    panPaused = false
                    pausePoint = null
                    mv.setCenter(LatLong(p.latitude, p.longitude))
                    KoveLog.add("mapa", "carta OSM: la moto se mueve: el seguidor vuelve al rider solo")
                }
            }
        }
    }
    // La puerta del rider, en sus palabras: qué zona pinta esta carta. Dentro del cuerpo del
    // efecto, nunca envolviéndolo (la lección del guard de la norma dura 5).
    LaunchedEffect(zone) {
        KoveLog.add("mapa", "carta OSM del móvil: $zone (gira con el rumbo del GPS, z$ZOOM)")
    }
    // La ruta de la carta: la **misma puerta que la TFT**, `KoveState.routeEnvelope` (la carretera
    // que escriben `NavCoordinator` y `OsmRoute`). No `RouteStore.pointsOf`: las coords de los
    // waypoints solo las llena el FetchPlace de Places, y una ruta restaurada o sembrada sin ese
    // fetch dejaba la carta del móvil sin línea mientras la TFT (que pinta el sobre) sí la tenía —
    // la queja del campo, 2026-12-23. Un repintado pedido para que la línea aparezca sin esperar
    // a que el rider mueva el mapa.
    LaunchedEffect(envelope, routeLayer) {
        val rl = routeLayer ?: return@LaunchedEffect
        rl.dpPx = density.density
        rl.coords = envelope.map { LatLong(it.latitude, it.longitude) }
        rl.requestRedraw()
        if (rl.coords.size >= 2) {
            KoveLog.add("mapa", "carta OSM del móvil: la ruta pinta sobre la carta (${rl.coords.size} pts)")
        }
    }
    // Las capas GPX del rider (Todo Fase D, D5): el mismo Flow del store que pintan el overlay de
    // Google y la TFT; visibilidad e inversión las paga `MapTracks`, el estilo la mesa `TrackStyles`.
    LaunchedEffect(trackLayer) {
        val tl = trackLayer ?: return@LaunchedEffect
        tl.dpPx = density.density
        MapTrackStore.tracks.collect { list ->
            val visible = MapTracks.visible(list)
            tl.tracks = visible
            tl.requestRedraw()
            KoveLog.add("mapa", "carta OSM del móvil: ${visible.size} track(s) visibles sobre la carta")
        }
    }
    // El encuadre (campo 2026-12-28): `Calcular` dio la carretera pero la carta seguía en su z15
    // fijo sobre el rider, con el corredor fuera del cuadro. Cuando el sobre cambia y no hay guía,
    // la carta zoom al sobre y centro a su centroide: el mismo overview que paga la Google.
    LaunchedEffect(envelope, navRunning, viewPx, viewPy, bandLeft, bandTop, bandBottom) {
        if (navRunning) return@LaunchedEffect
        if (envelope.size < 2 || viewPx <= 0 || viewPy <= 0) return@LaunchedEffect
        val mv = mapView ?: return@LaunchedEffect
        val lats = envelope.map { it.latitude }
        val lngs = envelope.map { it.longitude }
        val centreLat = lats.sum() / lats.size
        val centreLng = lngs.sum() / lngs.size
        val z = MapCentre.osmFitZoom(
            latSpanDeg = lats.max() - lats.min(),
            lngSpanDeg = lngs.max() - lngs.min(),
            centerLatDeg = centreLat,
            viewPx = viewPx,
            minZoom = MIN_ZOOM.toInt(),
            maxZoom = MAX_ZOOM.toInt(),
        )
        val shift = MapCentre.osmCentreShiftDeg(bandLeft, bandTop, bandBottom, viewPx, viewPy, z, centreLat)
        val pos = mv.model.mapViewPosition
        pos.setZoomLevel(z.toByte())
        pos.setCenter(LatLong(centreLat + shift.first, centreLng + shift.second))
        KoveLog.add("mapa", "carta OSM del móvil: encuadra la ruta (${envelope.size} pts, z$z)")
    }
    // Encuadre de apertura: sin punto pegado a la carretera (el planificado no lo tiene) la
    // carta abre sobre la ruta del rider, no sobre (0,0). Cuando el punto llega, el efecto de
    // seguimiento manda y esta deja de mover la cámara.
    LaunchedEffect(envelope, zone) {
        if (KoveState.position.value != null) return@LaunchedEffect
        if (envelope.isEmpty()) return@LaunchedEffect
        val lat = envelope.sumOf { it.latitude } / envelope.size
        val lng = envelope.sumOf { it.longitude } / envelope.size
        mapView?.model?.mapViewPosition?.setCenter(LatLong(lat, lng))
    }
    // El heading-up con el rumbo del GPS crudo (`rideFix`, la misma regla que la flecha y el
    // follow del panel), **con guía o sin ella**: la 5a «norte arriba fuera de guía» la canceló el
    // rider el 2026-12-26 (sin destino, con seguimiento, la carta no giraba). El giro es alrededor
    // del centro de la ventana; el botón norte del raíl la deja a 0 hasta el siguiente fix, igual
    // que en la TFT.
    LaunchedEffect(navRunning, fix, envelope, position, northLock) {
        val view = mapView ?: return@LaunchedEffect
        if (view.width <= 0 || view.height <= 0) return@LaunchedEffect
        // El norte a mano (botón N del raíl) manda mientras esté bloqueado: sin este cerco el
        // efecto del rumbo pisaba el norte en el siguiente fix y el botón «no se quedaba»
        // (queja del rider 2026-12-23). ◎ lo suelta y vuelve el rumbo del GPS.
        // El rumbo de la ruta en el punto proyectado: manda cuando el GPS no trae rumbo válido
        // (banco parado medido 2026-12-23); en la moto el rumbo del GPS ya ganó antes.
        val course = onRouteCourse(
            envelope.map { it.latitude to it.longitude },
            position?.let { it.latitude to it.longitude },
        )
        val b = if (northLock) 0f else mapHeadingBearing(navRunning, fix, heading, course)
        heading = b
        // El signo lo manda Mapsforge: el LayerManager gira el lienzo con `rotation.degrees`
        // (Android: positivo = horario), así que para que el rumbo quede **arriba** la vista gira
        // a −rumbo. Medido 2026-12-23: con +rumbo la carta giraba pero el rumbo quedaba a doble
        // ángulo («se gira pero no se orienta en vertical»). La TFT aplica −bearing igual.
        view.model.mapViewPosition.setRotation(Rotation(-b, view.width / 2f, view.height / 2f))
    }
    // La flecha del icono del rider: el rumbo del GPS cuando lo trae válido (a paso de andar ya
    // vale), y parado conserva el último — la regla de la flecha (`carriedBearing`).
    LaunchedEffect(fix) {
        val f = fix ?: return@LaunchedEffect
        val b = carriedBearing(f.speedMps, f.bearingDeg, gpsBearing ?: -1f)
        if (b >= 0f) gpsBearing = b
    }
    // El icono del rider: la misma palabra que la TFT (punto azul con anillo blanco y halo de
    // precisión) y la flecha del rumbo del GPS cuando la trae, proyectado a la carta; un
    // repintado pedido para que aparezca con el primer fix.
    LaunchedEffect(position, gpsBearing, riderLayer) {
        val rl = riderLayer ?: return@LaunchedEffect
        rl.dpPx = density.density
        rl.pos = position
        rl.bearingDeg = gpsBearing
        rl.requestRedraw()
    }
    // El raíl del móvil (norte, centrar, zoom) llega a esta carta por una sola mano: mientras la
    // carta OSM esté en pantalla, las puertas protegidas de la activity pagan por aquí en vez de
    // por la `GoogleMap` (decisión 3a del rider, 2026-12-23). Al salir de la composición, la
    // mano desaparece y las puertas vuelven a la `GoogleMap`.
    DisposableEffect(mapView) {
        val view = mapView
        if (view != null) {
            PhoneOsmControls.publish(
                object : PhoneOsmControls.Handle {
                    override fun northUp() {
                        view.model.mapViewPosition.setRotation(Rotation(0f, 0f, 0f))
                        // Puerta del rider (norma dura 5): el bloqueo se ve en el log de campo,
                        // una línea por cambio de estado, no por pulsación repetida.
                        if (!KoveState.northLock.value) {
                            KoveState.northLock.value = true
                            KoveLog.add("mapa", "raíl: norte arriba a mano: la carta se queda al norte hasta que centres")
                        }
                    }

                    override fun recenter() {
                        val p = KoveState.position.value ?: return
                        view.model.mapViewPosition.setCenter(LatLong(p.latitude, p.longitude))
                        // `◎` rearma el seguidor tras un pan (la puerta manda sobre la pausa).
                        panPaused = false
                        pausePoint = null
                        if (KoveState.northLock.value) {
                            KoveState.northLock.value = false
                            KoveLog.add("mapa", "raíl: el bloqueo de norte suelto: la carta vuelve al rumbo del GPS")
                        }
                    }

                    override fun zoomIn() {
                        val pos = view.model.mapViewPosition
                        val z = (pos.zoomLevel + 1).coerceIn(MIN_ZOOM.toInt(), MAX_ZOOM.toInt())
                        pos.setZoomLevel(z.toByte())
                    }

                    override fun zoomOut() {
                        val pos = view.model.mapViewPosition
                        val z = (pos.zoomLevel - 1).coerceIn(MIN_ZOOM.toInt(), MAX_ZOOM.toInt())
                        pos.setZoomLevel(z.toByte())
                    }
                },
            )
        }
        onDispose { PhoneOsmControls.publish(null) }
    }
    // El espejo de cámara: la carta OSM se une al mirror y publica su cámara a 10 Hz sólo cuando
    // ha cambiado, así los botones del raíl, los dedos y el seguimiento llegan a la TFT por la
    // misma puerta que la carta Google (los listeners de Mapsforge avisan al **principio** del
    // gesto y no garantizan fin: el sondeo es la única puerta que cubre los tres). La regla
    // (owner, eco, publish) vive en CameraMirror; aquí sólo hay vista.
    LaunchedEffect(mapView, zone) {
        val view = mapView ?: return@LaunchedEffect
        val mirror = OsmPhoneMirror(view)
        CameraMirror.attachPhone(mirror)
        var last: CamSnap? = null
        try {
            while (currentCoroutineContext().isActive) {
                val s = mirror.snap()
                if (s != null && !CameraMirror.agrees(last, s)) {
                    last = s
                    CameraMirror.publishPhone(s, false)
                }
                delay(100)
            }
        } finally {
            CameraMirror.detachPhone()
        }
    }
}

/**
 * La carta OSM paga por el espejo con su `MapViewPosition` (el bearing es su rotación viva, el
 * tilt a 0): el mismo contrato que [CameraMirror.PhoneMirror] paga la carta Google en `MapPreviewCamera`.
 * Pegamento de vista, no estado: la regla del owner y del eco vive en `CameraMirror`.
 */
private class OsmPhoneMirror(private val view: MapView) : CameraMirror.PhoneMirror {
    override fun snap(): CamSnap? {
        val pos = view.model.mapViewPosition
        val c = pos.center ?: return null
        // El espejo lleva el **rumbo** (la dirección que va arriba), no la rotación de la vista:
        // la carta gira a −rumbo (signo de Mapsforge) y la TFT vuelve a girar a −rumbo igual,
        // así las dos superficies pintan el mismo mundo. Con la 5a cancelada (rider 2026-12-26)
        // el rumbo ya no es 0 fuera de guía: la TFT copia el giro haya o no destino.
        val course = ((-pos.rotation.degrees) % 360f + 360f) % 360f
        return CamSnap(c.latitude, c.longitude, pos.zoomLevel.toFloat(), course, 0f, 0)
    }

    override fun move(s: CamSnap) {
        val pos = view.model.mapViewPosition
        pos.setCenter(LatLong(s.lat, s.lng))
        pos.setZoomLevel(s.zoom.coerceIn(MIN_ZOOM.toFloat(), MAX_ZOOM.toFloat()).toInt().toByte())
    }

    override fun zoom(inZoom: Boolean) {
        val pos = view.model.mapViewPosition
        val z = (pos.zoomLevel.toInt() + if (inZoom) 1 else -1)
            .coerceIn(MIN_ZOOM.toInt(), MAX_ZOOM.toInt()).toByte()
        pos.setZoomLevel(z)
    }

    override fun recenter(pos: LatLng) {
        view.model.mapViewPosition.setCenter(LatLong(pos.latitude, pos.longitude))
        KoveLog.add("map", "ENTER centra la carta OSM en el rider")
    }

    override fun adoptFraming(s: CamSnap, usable: Boolean, target: LatLng, zoom: Float) {
        if (usable) move(s) else move(
            s.copy(lat = target.latitude, lng = target.longitude, zoom = zoom),
        )
    }

    /** No hay seguidor de la SDK en esta carta: el seguimiento lo pinta el efecto de posición. */
    override fun armFollow(zoom: Float) = Unit
}

/**
 * La mano por la que pagan las puertas del raíl del móvil (norte, centrar, zoom) cuando la carta
 * del hueco `map` es OSM. Es pegamento de vista, no estado: no hay regla que aquí viva, las
 * cuatro puertas son llamadas protegidas de la activity que ya existían para la `GoogleMap`.
 */
internal object PhoneOsmControls {
    interface Handle {
        fun northUp()
        fun recenter()
        fun zoomIn()
        fun zoomOut()
    }

    var handle: Handle? = null
        private set

    fun publish(h: Handle?) {
        handle = h
    }
}

/** Teselas vivas de la carta del móvil: la ventana del teléfono las paga, no el lienzo de la TFT. */
private const val TILE_CACHE_TILES = 200

/** Zoom de partida: ciudad y alrededores, el mismo que usa el banco de la TFT. */
private const val ZOOM: Byte = 15

/** Los pasos del raíl respetan los extremos que el propio `MapViewPosition` reconoce. */
private const val MIN_ZOOM: Byte = 3
private const val MAX_ZOOM: Byte = 21