package es.penlopjo.kovenav.mirror

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.toArgb
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.PositionArrow
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.ui.theme.CartCyan
import es.penlopjo.kovenav.ui.theme.PinShadow

/**
 * The rider's position painted as an **arrow** ([PositionArrow]), on the phone map and on the Kove
 * panel map: the my-location layer (Google's blue dot) is switched **off** and this marker is the
 * only position surface. The arrow carries the heading, the dot does not, and the app's palette is
 * the cyan of `colorAccent` over the map, not Google blue.
 *
 * The marker is `flat` and rotated by the heading, so it is glued to the map: with the SDK's
 * heading-up follow camera the arrow points up the screen, and with the camera parked north-up it
 * points along the road. The anchor is the centre of the square, so the arrow sits **on** the point
 * and not above it (a pin hangs from its tip; an arrow does not).
 *
 * The bitmap is drawn here (the same reason the route pins are bitmaps, see
 * [MapRouteOverlay.pinBitmap]): the Maps SDK bundled in the Navigation SDK has no `PinConfig` in
 * `AdvancedMarkerOptions`, and a bitmap needs no special renderer, so the same arrow shows on the
 * phone **and** on the virtual TFT display.
 *
 * **Physical test required**: the size, the ink and the rotation of the arrow are read on the bike
 * screen at 60 km/h, and the bearing comes from a real GPS fix.
 */
class MapPositionArrow(private val map: GoogleMap, private val density: Float) {

    private var marker: Marker? = null

    /** Moves the arrow to the fix and turns it to the heading the rider is carrying. */
    fun paint(lat: Double, lng: Double, bearingDeg: Float) {
        val ll = LatLng(lat, lng)
        val deg = PositionArrow.normDeg(bearingDeg)
        val m = marker
        if (m == null) {
            marker = runCatching {
                map.addMarker(
                    MarkerOptions()
                        .position(ll)
                        .anchor(0.5f, 0.5f)
                        .zIndex(PositionArrow.Z_INDEX)
                        .flat(true)
                        .rotation(deg)
                        .icon(BitmapDescriptorFactory.fromBitmap(arrowBitmap())),
                )
            }.getOrNull()
            if (marker == null) {
                KoveLog.add("map", "la flecha de posición no pudo pintarse: addMarker rechazado")
            }
            return
        }
        runCatching {
            m.position = ll
            m.rotation = deg
        }.onFailure { e -> KoveLog.add("map", "la flecha de posición no se movió: ${e.message}") }
    }

    /** The marker leaves the map (the map dies with the activity / the window). */
    fun clear() {
        runCatching { marker?.remove() }
        marker = null
    }

    /** The chevron of [PositionArrow.SHAPE] scaled to the `KoveSize.ARROW` square: the cyan of the
     *  action, outlined with the pin hairline so the arrow reads over a white road map and over the
     *  night tiles with one pigment. */
    private fun arrowBitmap(): Bitmap {
        val s = (KoveSize.ARROW * density).toInt().coerceAtLeast(12)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val path = Path()
        PositionArrow.SHAPE.forEachIndexed { i, (x, y) ->
            if (i == 0) path.moveTo(x * s, y * s) else path.lineTo(x * s, y * s)
        }
        path.close()
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        fill.color = CartCyan.toArgb()
        c.drawPath(path, fill)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG)
        edge.style = Paint.Style.STROKE
        edge.strokeJoin = Paint.Join.ROUND
        edge.strokeWidth = s * 0.08f
        edge.color = PinShadow.toArgb()
        c.drawPath(path, edge)
        return bmp
    }
}
