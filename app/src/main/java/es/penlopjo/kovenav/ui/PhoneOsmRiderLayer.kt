package es.penlopjo.kovenav.ui

import androidx.compose.ui.graphics.toArgb
import com.google.android.gms.maps.model.LatLng
import org.mapsforge.core.graphics.Canvas
import org.mapsforge.core.graphics.Paint
import org.mapsforge.core.graphics.Style
import org.mapsforge.core.model.BoundingBox
import org.mapsforge.core.model.Point
import org.mapsforge.core.model.Rotation
import org.mapsforge.core.util.MercatorProjection
import org.mapsforge.map.android.graphics.AndroidGraphicFactory
import org.mapsforge.map.layer.Layer
import es.penlopjo.kovenav.ui.theme.CartWhite
import es.penlopjo.kovenav.ui.theme.GoogleBlue
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.RiderHalo

/**
 * El icono del rider sobre la carta OSM del móvil: la misma palabra que pinta [TftRoutePaint] en
 * la TFT cuando planifica — el punto azul de Google con su anillo blanco y el halo de precisión
 * (`RiderHalo`, la tabla de colores) —, proyectado al píxel de la carta.
 *
 * El campo, 2026-12-23: con la carta en OSM la TFT enseñaba la ruta y el icono y el móvil nada;
 * la ruta ya tenía puerta (`PhoneOsmRouteLayer`, ahora por el sobre), el icono no tenía ninguna.
 *
 * El contrato es el de [PhoneOsmRouteLayer]: el `LayerManager` del `MapView` rota el lienzo él
 * mismo alrededor del pivote, así que aquí no hay rotación que añadir — cada punto cae en
 * `píxel-de-mundo − topLeftPoint`, con `mapSize` del zoom de la capa. La cámara sigue al rider,
 * así que el punto nace sobre el rider esté donde esté la cámara.
 */
internal class PhoneOsmRiderLayer(factory: AndroidGraphicFactory) : Layer() {

    /** El punto pegado a la carretera; `null` hasta el primer fix (la carta pinta sin icono). */
    @Volatile
    var pos: LatLng? = null

    /** Píxeles por dp de la ventana, para pagar los radios en el tamaño real. */
    @Volatile
    var dpPx = 3f

    private val halo: Paint = factory.createPaint().apply {
        setStyle(Style.FILL)
        setColor(RiderHalo.toArgb())
    }
    private val ring: Paint = factory.createPaint().apply {
        setStyle(Style.STROKE)
        setColor(CartWhite.toArgb())
    }
    private val dot: Paint = factory.createPaint().apply {
        setStyle(Style.FILL)
        setColor(GoogleBlue.toArgb())
    }

    override fun draw(
        boundingBox: BoundingBox,
        zoomLevel: Byte,
        canvas: Canvas,
        topLeftPoint: Point,
        rotation: Rotation,
    ) {
        val p = pos ?: return
        // El ancho del anillo se paga en cada dibujo: `dpPx` llega con la densidad de la ventana
        // después de construir la capa (el `MapBuilder` la crea antes de medir).
        ring.setStrokeWidth(1.5f * dpPx)
        val mapSize = MercatorProjection.getMapSize(zoomLevel, displayModel.tileSize)
        val x = MercatorProjection.longitudeToPixelX(p.longitude, mapSize) - topLeftPoint.x
        val y = MercatorProjection.latitudeToPixelY(p.latitude, mapSize) - topLeftPoint.y
        val dotR = KoveSize.TILE * dpPx * 0.32f
        canvas.drawCircle(x.toInt(), y.toInt(), (dotR * 2.4f).toInt(), halo)
        canvas.drawCircle(x.toInt(), y.toInt(), dotR.toInt(), ring)
        canvas.drawCircle(x.toInt(), y.toInt(), (dotR * 0.78f).toInt(), dot)
    }
}