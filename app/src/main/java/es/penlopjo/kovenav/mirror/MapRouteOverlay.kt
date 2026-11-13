package es.penlopjo.kovenav.mirror

import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import es.penlopjo.kovenav.core.KoveLog

/**
 * Draws the planned route on the TFT panel: a line through the waypoints, one marker
 * per stop, and the camera framed on the whole route. Once the Navigation SDK starts
 * guiding it paints its own route line, so this overlay is the preview the rider sees
 * before starting, and the shape of the day's ride while mirroring is on.
 *
 * The Kove panel reserves its top and bottom strips for the bike HUD, so the camera
 * bounds get padding: without it the first and last marker hide under the HUD.
 */
class MapRouteOverlay(private val map: GoogleMap) {

    private var line: Polyline? = null
    private val markers = mutableListOf<Marker>()

    /** [points] are ordered `(lat, lng)` pairs, [names] the stop labels. */
    fun draw(points: List<Pair<Double, Double>>, names: List<String>) {
        clear()
        if (points.isEmpty()) {
            KoveLog.add("route", "no hay coordenadas: la ruta no se dibuja en la TFT")
            return
        }
        val pts = points.map { LatLng(it.first, it.second) }
        pts.forEachIndexed { i, ll ->
            val label = names.getOrNull(i).orEmpty()
            val title = when {
                pts.size == 1 -> label
                i == 0 -> "Salida · $label"
                i == pts.size - 1 -> "Destino · $label"
                else -> "${i + 1}. $label"
            }
            try {
                map.addMarker(MarkerOptions().position(ll).title(title))?.let { markers.add(it) }
            } catch (e: Exception) {
                KoveLog.add("route", "marcador $i rechazado por el mapa: ${e.message}")
            }
        }
        if (pts.size >= 2) {
            try {
                line = map.addPolyline(
                    PolylineOptions()
                        .addAll(pts)
                        .width(14f)
                        .color(0xFF29B6F7.toInt())
                        .zIndex(2f),
                )
            } catch (e: Exception) {
                KoveLog.add("route", "polilínea rechazada por el mapa: ${e.message}")
            }
        }
        frame(pts)
    }

    /** Frame the camera on the whole route, with padding for the Kove HUD strips. */
    private fun frame(pts: List<LatLng>) {
        val bounds = LatLngBounds.builder()
        pts.forEach { bounds.include(it) }
        try {
            map.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds.build(), PADDING_PX))
            KoveLog.add("route", "la cámara de la TFT encuadra ${pts.size} punto(s)")
        } catch (e: Exception) {
            // The panel surface is not sized yet (right after getMapAsync): keep the
            // default camera, the next route change frames it.
            KoveLog.add("route", "encuadrar la ruta rechazado por el mapa: ${e.message}")
        }
    }

    fun clear() {
        line?.remove()
        line = null
        markers.forEach { it.remove() }
        markers.clear()
    }

    private companion object {
        /** Top and bottom HUD strips of the Kove 800X are ~256 px of the 1024 panel. */
        const val PADDING_PX = 260
    }
}
