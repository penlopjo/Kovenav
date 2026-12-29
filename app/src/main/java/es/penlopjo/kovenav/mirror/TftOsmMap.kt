package es.penlopjo.kovenav.mirror

import android.content.Context
import android.graphics.Canvas
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.MapProject
import es.penlopjo.kovenav.core.OfflineMapsStore
import org.mapsforge.core.graphics.GraphicFactory
import org.mapsforge.core.model.Dimension
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rotation
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.datastore.MapDataStore
import org.mapsforge.map.layer.cache.InMemoryTileCache
import org.mapsforge.map.layer.cache.TileCache
import org.mapsforge.map.layer.renderer.TileRendererLayer
import org.mapsforge.map.model.DisplayModel
import org.mapsforge.map.model.MapViewPosition
import org.mapsforge.map.model.common.Observer
import org.mapsforge.map.reader.MapFile
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes
import org.mapsforge.map.util.MapPositionUtil
import org.mapsforge.core.util.MercatorProjection

/**
 * **La carta OSM (Mapsforge) de la TFT, pintada a mano y sin ventana.**
 *
 * El bucle de pintado ([TftFrameSource.compose]) compone el cuadro **fuera de pantalla**: un servicio
 * no tiene ventana donde attachar un `MapView`, y el panel ya se pinta igual (árbol de vistas sin
 * attachar, `measure`+`layout` a mano y `draw` a un canvas). Aquí el mismo truco con Mapsforge: una
 * `TileRendererLayer` **headless** que el hilo de pintado dibuja кадр a кадр. Las teselas que faltan
 * las renderiza el `MapWorkerPool` dueño de la capa (arranca en `onAdd`, vive en sus propios hilos)
 * y las deja en el cache; el siguiente latido las pinta. No hay `LayerManager` ni framebuffer: el
 * latido manda, como manda en el camino de Google.
 *
 * **La rejilla es la pintada, [TftFrameScale.TILE_PX] (392 px), no la de 512 ni la de Mapsforge.**
 * El camino de Google pinta sus teselas a 392 px y la ruta se proyecta con esa misma rejilla
 * (`TftRoutePaint` → `MapProject.screenPx(..., TftFrameScale.TILE_PX, ...)`); esta capa estaba en
 * 512 (`MapProject.TILE_PX`) y la línea caía 23 % recogida hacia el centro de la cámara: campo y
 * banco 2026-12-29, «la línea de guiado no encaja con la cartografía» (el móvil encaja porque sus
 * dos capas comparten proyección). Con `setFixedTileSize(392)` el mundo de las teselas y el de la
 * ruta son el mismo (`392 · 2^z`) y el trazo vuelve a la carretera. Y la
 * dirección de datos no depende del tamaño de tesela: `Tile.getBoundingBox` usa sólo `tileX/tileY/z`,
 * así que un `.map` generado con 256 sirve igual (la tesela (x,y,z) cubre la misma región del mundo).
 *
 * **El giro es el de las teselas de Google, clonado.** [MapProject.tilesTransform] es
 * `translate(cx,cy) → rotate(-bearing) → translate(-c)`: el centro visible [cx], [cy] queda fijo y
 * el resto gira. Aquí el lienzo **no** se lleva al espacio de mundo: el `draw` de Mapsforge pinta
 * cada tesela en `píxel-de-mundo − topLeftPoint`, así que el lienzo sólo gira alrededor del pivote
 * (`rotate(-bearing, cx, cy)`) y `topLeftPoint` es el píxel de mundo de la cámara menos el pivote.
 * (El primer intento transformó el lienzo al espacio de mundo y pasó `topLeft = (0,0)`: las
 * teselas cayeron en píxeles de mundo de millones, fuera del lienzo, y el cuadro sólo mostró el
 * fondo — medido en el teléfono 2026-12-23, `tmp/device/2026-12-23-p5b-osm/`.) La caja geográfica
 * se pide ya expandida por el barrido rotado ([MapPositionUtil.getBoundingBox] con la misma
 * rotación), como hace el `LayerManager` de Mapsforge.
 *
 * **Llegadas, no recuentos.** El cache de Mapsforge no expone tamaño; lo que sí notifica es cada
 * `put` (observer). [TftOsmMap] cuenta llegadas y [TftFrameSource.needsPaint] compara con las del
 * último cuadro pintado: igual que `countCached` en el camino de Google, sin duplicar contadores.
 */
internal class TftOsmMap(
    private val context: Context,
    private val width: Int,
    private val height: Int,
) : Observer {

    /** 392 px pintados por tesela: la rejilla de [TftFrameScale], la de la ruta y de Google (ver la KDoc). */
    private val displayModel = DisplayModel().apply { setFixedTileSize(TftFrameScale.TILE_PX) }
    private val position = MapViewPosition(displayModel)
    private val tileCache = InMemoryTileCache(TILE_CACHE_TILES)

    private var mapFile: MapFile? = null
    private var layer: KickLayer? = null

    /** El slug del `.map` abierto; abrir otra zona cierra y reabre (y purga el cache). */
    var slug: String? = null
        private set

    /** Teselas renderizadas desde que nació la capa. Crece; nunca se reinicia (el comparador vive
     *  en [TftFrameSource], como `lastDrawn` en el camino de Google). */
    @Volatile private var arrivals = 0

    /** Si esta instancia está registrada como observer del cache. El `Observable` de Mapsforge
     *  lanza en las dos direcciones si el estado no cuadra (y no hay `containsObserver`): el primer
     *  `close()` de una capa que nunca abrió borraría un observer que nunca se registró. */
    private var observing = false

    init {
        // La GraphicFactory se crea SIEMPRE con un context real (lección del spike 2026-12-23):
        // INSTANCE nace con context nulo y comprobar `== null` no basta; sin context real el
        // renderizador revienta en getCacheDir(). Es estática y vive con la aplicación: no fuga.
        AndroidGraphicFactory.createInstance(context.applicationContext)
    }

    val isOpen: Boolean get() = layer != null

    /** Abre (o reabre) el `.map` de [zone]. `false` si no hay fichero o no carga: quien llama decide
     *  el camino de emergencia (la carta sigue con Google y una línea lo dice). */
    fun open(zone: String): Boolean {
        if (layer != null && slug == zone) return true
        close()
        val file = OfflineMapsStore.mapFile(context, zone)
        if (!file.exists()) {
            KoveLog.add("mapa", "no hay .map de $zone en ${file.absolutePath}")
            return false
        }
        return runCatching {
            val store = MapFile(file)
            val newLayer = KickLayer(tileCache, store, position, AndroidGraphicFactory.INSTANCE)
            // OSMARENDER casa con el estilo «osm» con el que BBBike genera el .map (spike 2026-12-23).
            newLayer.setXmlRenderTheme(MapsforgeThemes.OSMARENDER)
            // Sin `Layers` (su constructor es package-private): la dirección del modelo y el arranque
            // del worker se dan a mano. `Layers.add` haría exactamente esto (setDisplayModel + assign
            // + onAdd); `assign` sólo engancha un redibujado que el latido ya hace él.
            newLayer.setDisplayModel(displayModel)
            newLayer.kick()
            tileCache.addObserver(this)
            observing = true
            mapFile = store
            layer = newLayer
            slug = zone
            KoveLog.add("mapa", "cartografía OSM: $zone abierta (${file.length()} bytes)")
            true
        }.getOrElse {
            KoveLog.add("mapa", "el .map de $zone no carga: ${it.message}")
            false
        }
    }

    /**
     * Pinta la carta en [canvas] (el lienzo del cuadro, 600x1024) con la cámara en ([lat], [lng])
     * y el zoom entero [z] —el mismo `cam.zoom.toInt().coerceIn(3, 21)` que la ruta y las teselas de
     * Google—. El heading-up es el de [MapProject.tilesTransform]: giro `-bearing` alrededor del
     * centro visible ([cx], [cy]), nunca alrededor del centro del lienzo (regla dura 4: las bandas
     * se miden).
     */
    fun draw(canvas: Canvas, lat: Double, lng: Double, z: Int, bearing: Float, cx: Float, cy: Float) {
        val l = layer ?: return
        position.setCenter(LatLong(lat, lng))
        position.setZoom(z.toDouble())
        val rotation = Rotation(-bearing, 0f, 0f)
        // La caja que barre la pantalla rotada, expandida como hace el LayerManager de Mapsforge.
        // El centro normalizado desplaza la caja al centro visible (la cámara no vive en w/2, h/2).
        val bbox = MapPositionUtil.getBoundingBox(
            position.mapPosition, rotation, TftFrameScale.TILE_PX, Dimension(width, height),
            cx / width, cy / height,
        )
        // El píxel de mundo que va al pivote: Mapsforge pinta cada tesela en `mundo − topLeft`,
        // así que con el pivote en el centro visible la cámara queda donde el rider la espera.
        val mapSize = MercatorProjection.getMapSize(z.toByte(), TftFrameScale.TILE_PX)
        val topLeft = Point(
            MercatorProjection.longitudeToPixelX(lng, mapSize) - cx,
            MercatorProjection.latitudeToPixelY(lat, mapSize) - cy,
        )
        canvas.save()
        canvas.rotate(-bearing, cx, cy)
        val mfCanvas = AndroidGraphicFactory.createGraphicContext(canvas)
        l.draw(bbox, z.toByte(), mfCanvas, topLeft, rotation)
        mfCanvas.destroy()
        canvas.restore()
    }

    /** Llegadas acumuladas; [TftFrameSource] compara con las del último cuadro pintado. */
    fun arrivals(): Int = arrivals

    /** El cache avisa de cada tesela que llega (y de cada desalojo): cuenta para el repaint. */
    override fun onChange() {
        arrivals++
    }

    /** Cierra la capa y el fichero; el cache se purga (teselas de otra zona no deben quedarse). */
    fun close() {
        slug = null
        layer?.stop()
        if (observing) {
            tileCache.removeObserver(this)
            observing = false
        }
        tileCache.purge()
        mapFile?.close()
        mapFile = null
        layer = null
    }

    /**
     * La capa con la puerta de arranque abierta. `onAdd` es `protected` en Mapsforge y sólo se llama
     * al entrar la capa en un `Layers` (cuyo constructor es package-private); la subclase la expone
     * porque el latido es quien arranca y detiene la capa, no una ventana.
     */
    private class KickLayer(
        tileCache: TileCache,
        store: MapDataStore,
        position: MapViewPosition,
        factory: GraphicFactory,
    ) : TileRendererLayer(tileCache, store, position, factory) {
        fun kick() = onAdd()
        fun stop() = onRemove()
    }

    private companion object {
        /** 48 teselas de 392 px (~36 MB): la pantalla barre ~20 con el giro y el margen paga el paneado. */
        const val TILE_CACHE_TILES = 48
    }
}