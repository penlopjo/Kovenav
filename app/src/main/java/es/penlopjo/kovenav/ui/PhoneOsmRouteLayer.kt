package es.penlopjo.kovenav.ui

import androidx.compose.ui.graphics.toArgb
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
import es.penlopjo.kovenav.ui.theme.GoogleBlue
import es.penlopjo.kovenav.ui.theme.KoveStroke

/**
 * La ruta planificada sobre la carta OSM del móvil (P5c): en OSM el SDK no dibuja línea, así que
 * esta capa pinta el camino con el estilo de la línea de Google (decisión del rider 2026-12-28:
 * «como la de google: azul y sin cortes»): un solo trazo continuo de [`GoogleBlue`], sin caja
 * negra, con **capas redondas** en cada segmento para que las juntas no muestren cortes (el
 * `drawPath` de una sola pasada no vale: `AndroidPath` es package-private). El ancho sale de la
 * tabla de diseño (`KoveStroke.ROUTE`, en dp convertidos a píxeles por la densidad de la ventana).
 * La TFT mantiene su amarillo sobre caja negra: es otra superficie y otro contrato de legibilidad.
 *
 * El contrato es el que midió `mirror/TftOsmMap.kt` para el pintado headless: el `LayerManager` del
 * `MapView` **rota el lienzo él mismo** alrededor del pivote antes de llamar a la capa (y lo
 * deshace después), así que aquí no hay rotación que añadir: cada punto cae en
 * `píxel-de-mundo − topLeftPoint`, con `mapSize` del zoom de la capa, como las teselas.
 *
 * Las coordenadas las manda la carta (la misma puerta que la TFT: `KoveRuntime.route` +
 * `RouteStore.pointsOf`), y un cambio de ruta pide un repintado con [requestRedraw] para que la
 * línea aparezca sin esperar a que el rider mueva el mapa.
 */
internal class PhoneOsmRouteLayer(factory: AndroidGraphicFactory) : Layer() {

    /** Los puntos de la ruta en orden (último = destino), en lat/lon del mundo. */
    @Volatile
    var coords: List<LatLong> = emptyList()

    /** Píxeles por dp de la ventana, para pagar los anchos de la tabla en el tamaño real. */
    @Volatile
    var dpPx = 3f

    private val line: Paint = factory.createPaint().apply {
        setColor(GoogleBlue.toArgb())
        setStyle(Style.STROKE)
        setStrokeCap(Cap.ROUND)
    }

    override fun draw(
        boundingBox: BoundingBox,
        zoomLevel: Byte,
        canvas: Canvas,
        topLeftPoint: Point,
        rotation: Rotation,
    ) {
        val pts = coords
        if (pts.size < 2) return
        val mapSize = MercatorProjection.getMapSize(zoomLevel, displayModel.tileSize)
        line.strokeWidth = KoveStroke.ROUTE * dpPx
        var px = MercatorProjection.longitudeToPixelX(pts[0].longitude, mapSize) - topLeftPoint.x
        var py = MercatorProjection.latitudeToPixelY(pts[0].latitude, mapSize) - topLeftPoint.y
        for (i in 1 until pts.size) {
            val x = MercatorProjection.longitudeToPixelX(pts[i].longitude, mapSize) - topLeftPoint.x
            val y = MercatorProjection.latitudeToPixelY(pts[i].latitude, mapSize) - topLeftPoint.y
            canvas.drawLine(px.toInt(), py.toInt(), x.toInt(), y.toInt(), line)
            px = x
            py = y
        }
    }
}