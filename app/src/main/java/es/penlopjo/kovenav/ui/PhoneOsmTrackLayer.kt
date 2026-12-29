package es.penlopjo.kovenav.ui

import org.mapsforge.core.graphics.Canvas
import org.mapsforge.core.graphics.Cap
import org.mapsforge.core.graphics.Paint
import org.mapsforge.core.graphics.Style
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.LatLong
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rotation
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.layer.Layer
import es.penlopjo.kovenav.core.MapTrack
import es.penlopjo.kovenav.core.MapTracks

/**
 * Todo Fase D, D5 — las capas GPX del rider sobre la **carta OSM del móvil**: el store emite el
 * mismo Flow que leen el overlay del mapa Google (`MapRouteOverlay.drawTracks`) y la TFT
 * (`TftRoutePaint.drawTracks`), y esta capa es la tercera superficie de la mesa (norma dura 3:
 * el campo 2026-12-28 importó una track con la carta OSM puesta y no se pintó nada — D5 sólo
 * estaba cableado en Google y TFT).
 *
 * El contrato es el de [PhoneOsmRouteLayer]: el `LayerManager` rota el lienzo él mismo, así que
 * cada punto cae en `píxel-de-mundo − topLeftPoint`. El color, el grosor y la transparencia salen
 * de [TrackStyles] (norma dura 1: ni literales de paleta ni números locales), y las puntos
 * dibujados de [MapTracks.drawnPoints] (invertir da la vuelta a la línea). La capa se añade
 * **debajo** de la ruta planificada: la track es contexto, la carretera activa manda.
 */
internal class PhoneOsmTrackLayer(factory: AndroidGraphicFactory) : Layer() {

    /** Las tracks a pintar (ya filtradas por visibilidad: `MapTracks.visible`). */
    @Volatile
    var tracks: List<MapTrack> = emptyList()

    /** Píxeles por dp de la ventana, para pagar los anchos de la tabla en el tamaño real. */
    @Volatile
    var dpPx = 3f

    private val graphicFactory = factory

    private val paints = HashMap<Long, Paint>()

    private fun paintFor(colorArgb: Int, widthPx: Float): Paint {
        val key = (colorArgb.toLong() shl 32) or (widthPx * 100).toLong()
        return paints.getOrPut(key) {
            graphicFactory.createPaint().apply {
                setColor(colorArgb)
                setStyle(Style.STROKE)
                setStrokeCap(Cap.ROUND)
                strokeWidth = widthPx
                // Discontinuo (campo 2026-12-29): la track se lee como track, no como ruta.
                setDashPathEffect(TrackStyles.dash(widthPx))
            }
        }
    }

    override fun draw(
        boundingBox: BoundingBox,
        zoomLevel: Byte,
        canvas: Canvas,
        topLeftPoint: Point,
        rotation: Rotation,
    ) {
        val list = tracks
        if (list.isEmpty()) return
        val mapSize = MercatorProjection.getMapSize(zoomLevel, displayModel.tileSize)
        for (track in list) {
            val pts = MapTracks.drawnPoints(track)
            if (pts.size < 2) continue
            val paint = paintFor(
                TrackStyles.argb(track.style),
                TrackStyles.widthDp(track.style.width) * dpPx,
            )
            // El par es `(lat, lng)` (la forma de `MapTrack.points`): la X es la longitud, la Y la latitud.
            var px = MercatorProjection.longitudeToPixelX(pts[0].second, mapSize) - topLeftPoint.x
            var py = MercatorProjection.latitudeToPixelY(pts[0].first, mapSize) - topLeftPoint.y
            for (i in 1 until pts.size) {
                val x = MercatorProjection.longitudeToPixelX(pts[i].second, mapSize) - topLeftPoint.x
                val y = MercatorProjection.latitudeToPixelY(pts[i].first, mapSize) - topLeftPoint.y
                canvas.drawLine(px.toInt(), py.toInt(), x.toInt(), y.toInt(), paint)
                px = x
                py = y
            }
        }
    }
}