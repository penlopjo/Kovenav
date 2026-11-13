package es.penlopjo.kovenav

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.MapStyleOptions
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.mirror.MapRouteOverlay
import es.penlopjo.kovenav.ui.Prediction
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The map on the phone screen: a plain `MapView` (the Maps SDK classes come with the
 * Navigation SDK, so no extra dependency) showing the rider's position and the
 * planned route — the same overlay the TFT panel draws.
 *
 * The phone preview does not need the Navigation SDK guidance UI, so this activity
 * forwards the `MapView` lifecycle exactly as the Maps SDK requires, and nothing
 * else: the Kove panel (NavView on the virtual display) keeps its own lifecycle in
 * [TftActivity].
 *
 * The route line is redrawn when a waypoint is added/removed or its coordinates
 * arrive from Places, and the night style follows the rider's switch in the phone
 * UI (the style here is a JSON map style; the TFT panel uses the SDK night mode).
 */
class MapPreviewActivity : ComponentActivity() {

    private var mapView: MapView? = null
    private var mapRef: GoogleMap? = null
    private var overlay: MapRouteOverlay? = null
    private val typeButtons = mutableListOf<Button>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = MapView(this)
        mapView = view
        view.onCreate(savedInstanceState)
        val root = FrameLayout(this)
        root.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ),
        )
        setContentView(root)

        // Map-type bar, Google Maps style: Mapa · Relieve · Foto · Mixto. The bar
        // floats over the map at the top; the choice persists and the TFT follows.
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.setPadding(24, 32, 24, 0)
        TYPE_LABELS.forEach { (label, type) ->
            val b = Button(this)
            b.text = label
            b.setOnClickListener { applyMapType(type) }
            typeButtons.add(b)
            bar.addView(b, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
        root.addView(
            bar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            ),
        )

        view.getMapAsync { map ->
            mapRef = map
            map.isBuildingsEnabled = false
            map.isIndoorEnabled = false
            map.uiSettings.isMapToolbarEnabled = false
            map.uiSettings.isZoomControlsEnabled = true
            overlay = MapRouteOverlay(map)
            applyNight(KoveState.nightMode.value)
            enableMyLocation(map)
            drawRoute()
            applyMapType(KoveState.mapType.value, log = false)
            // A waypoint added while the preview is open redraws the line, and the
            // rider's night switch moves the style: both are Flows, no polling.
            lifecycleScope.launch {
                combine(KoveRuntime.route, RouteStore.coords) { route, _ -> route }
                    .collect { drawRoute(it) }
            }
            lifecycleScope.launch {
                KoveState.nightMode.collectLatest { applyNight(it) }
            }
        }
        KoveLog.add("map", "preview del mapa en el teléfono")
    }

    /** Night style on the phone map: the classic Play-services style JSON (the SDK
     *  night mode is for NavView). `setMapStyle` with a JSON without `stylers` is
     *  invalid and leaves the map **blank** (observed on this phone), so the dark
     *  style uses the classic `stylers` format, and the reset passes null. */
    private fun applyNight(on: Boolean) {
        val map = mapRef ?: return
        try {
            val ok = map.setMapStyle(if (on) MapStyleOptions(DARK_STYLE) else null)
            KoveLog.add("map", "estilo ${if (on) "nocturno" else "diurno"} aplicado (parse=${if (ok) "ok" else "rechazado"})")
        } catch (e: Exception) {
            KoveLog.add("map", "estilo ${if (on) "nocturno" else "diurno"} rechazado: ${e.message}")
        }
    }

    /** Blue dot: the layer needs the location permission the app already requests. */
    private fun enableMyLocation(map: GoogleMap) {
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                this, Manifest.permission.ACCESS_COARSE_LOCATION,
            ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            KoveLog.add("map", "sin permiso de ubicación: el preview no muestra tu posición")
            return
        }
        try {
            map.isMyLocationEnabled = true
        } catch (e: SecurityException) {
            KoveLog.add("map", "capa de ubicación denegada: ${e.message}")
            return
        }
        // The Navigation SDK's getMyLocation() NPEs when the location is not known
        // yet (`Location.set(null)` inside the SDK), which crashed the preview. Every
        // read of myLocation goes through runCatching, and the camera centres when
        // the first fix arrives via the location-change listener.
        runCatching {
            val loc = map.myLocation
            if (loc != null) centerOn(loc.latitude, loc.longitude, map)
        }.onFailure { e ->
            KoveLog.add("map", "myLocation rechazado por el SDK: ${e.message}")
        }
        runCatching {
            map.setOnMyLocationChangeListener { loc ->
                if (loc != null && !centered) {
                    centered = true
                    centerOn(loc.latitude, loc.longitude, map)
                }
            }
        }
    }

    private var centered = false

    private fun centerOn(lat: Double, lng: Double, map: GoogleMap) {
        runCatching {
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(lat, lng), 15f))
        }.onFailure { e ->
            KoveLog.add("map", "centrar en el usuario rechazado: ${e.message}")
        }
    }

    /** Waypoints with known coordinates, in order, as line + markers. */
    private fun drawRoute(route: List<Prediction> = KoveRuntime.route.value) {
        val o = overlay ?: return
        val labelled = route.filter { RouteStore.coords.value[it.placeId] != null }
        val pts = labelled.map { RouteStore.coords.value[it.placeId]!! }
        if (pts.isEmpty()) {
            KoveLog.add("map", "la ruta del preview aún no tiene coordenadas (${route.size} waypoint(s))")
            return
        }
        o.draw(pts, labelled.map { it.primary })
    }

    /** Applies the picked map type (normal/terrain/satellite/hybrid) to the phone
     *  preview, persists it, publishes it on [KoveState.mapType] for the TFT panel
     *  and highlights the pressed button. */
    private fun applyMapType(type: Int, log: Boolean = true) {
        val map = mapRef
        if (map != null) {
            try {
                map.setMapType(type)
            } catch (e: Exception) {
                KoveLog.add("map", "tipo de mapa $type rechazado: ${e.message}")
                return
            }
        }
        KoveState.mapType.value = type
        PreferenceManager.getDefaultSharedPreferences(this)
            .edit()
            .putInt(MainActivity.KEY_MAP_TYPE, type)
            .apply()
        typeButtons.forEachIndexed { i, b ->
            b.setBackgroundColor(
                if (TYPE_LABELS[i].second == type) 0xFFBBDEFB.toInt() else 0xFFE0E0E0.toInt(),
            )
        }
        if (log) {
            KoveLog.add("map", "tipo de mapa: ${TYPE_LABELS.firstOrNull { it.second == type }?.first ?: type}")
        }
    }

    // The Maps SDK lifecycle is the activity's: each transition exactly once.
    override fun onStart() {
        super.onStart()
        mapView?.onStart()
    }

    override fun onResume() {
        super.onResume()
        mapView?.onResume()
    }

    override fun onPause() {
        mapView?.onPause()
        super.onPause()
    }

    override fun onStop() {
        mapView?.onStop()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        mapView?.onSaveInstanceState(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        mapView?.onDestroy()
        mapView = null
        overlay = null
        mapRef = null
        super.onDestroy()
    }

    private companion object {
        /** Bar labels in the Google Maps order, with the Maps SDK constants. */
        val TYPE_LABELS = listOf(
            "Mapa" to GoogleMap.MAP_TYPE_NORMAL,
            "Relieve" to GoogleMap.MAP_TYPE_TERRAIN,
            "Foto" to GoogleMap.MAP_TYPE_SATELLITE,
            "Mixto" to GoogleMap.MAP_TYPE_HYBRID,
        )

        /** Classic dark style for the Play-services renderer: each entry needs a
         *  `stylers` array (the cloud `styling` format is invalid here). */
        val DARK_STYLE = """
            [
              { "featureType": "all", "elementType": "geometry", "stylers": [ { "color": "#212121" } ] },
              { "featureType": "all", "elementType": "labels.text.fill", "stylers": [ { "color": "#757575" } ] },
              { "featureType": "all", "elementType": "labels.text.stroke", "stylers": [ { "color": "#212121" } ] },
              { "featureType": "administrative", "elementType": "geometry.fill", "stylers": [ { "color": "#333333" } ] },
              { "featureType": "administrative", "elementType": "labels.text.fill", "stylers": [ { "color": "#757575" } ] },
              { "featureType": "landscape", "elementType": "geometry", "stylers": [ { "color": "#1c1c1c" } ] },
              { "featureType": "poi", "elementType": "labels.icon", "stylers": [ { "visibility": "off" } ] },
              { "featureType": "poi", "elementType": "labels.text.fill", "stylers": [ { "color": "#616161" } ] },
              { "featureType": "road", "elementType": "geometry", "stylers": [ { "color": "#1a1a1a" } ] },
              { "featureType": "road", "elementType": "labels.text.fill", "stylers": [ { "color": "#8a8a8a" } ] },
              { "featureType": "road.highway", "elementType": "geometry.fill", "stylers": [ { "color": "#2a2a2a" } ] },
              { "featureType": "road.highway", "elementType": "geometry.stroke", "stylers": [ { "color": "#2a2a2a" } ] },
              { "featureType": "transit", "stylers": [ { "visibility": "off" } ] },
              { "featureType": "water", "elementType": "geometry", "stylers": [ { "color": "#000000" } ] },
              { "featureType": "water", "elementType": "labels.text.fill", "stylers": [ { "color": "#363636" } ] }
            ]
        """
    }
}
