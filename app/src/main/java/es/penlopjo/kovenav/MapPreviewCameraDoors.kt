package es.penlopjo.kovenav
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.location.Geocoder
import android.os.Bundle
import android.speech.RecognizerIntent
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapsInitializer
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.FollowMyLocationOptions
import com.google.android.gms.maps.model.LatLng
import com.google.android.libraries.navigation.ForceNightMode
import com.google.android.libraries.navigation.NavigationView
import com.google.android.libraries.navigation.RoadSnappedLocationProvider
import com.google.android.libraries.navigation.R as NavR
import com.google.android.libraries.navigation.SpeedometerUiOptions
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.MapBottomBand
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.MapLeftBand
import es.penlopjo.kovenav.core.MapTopBand
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RadarOnRoute
import es.penlopjo.kovenav.core.RadarWatch
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.RoadPoi
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.ui.theme.KoveSize
import es.penlopjo.kovenav.mirror.MapRouteOverlay
import es.penlopjo.kovenav.nav.NavDestination
import es.penlopjo.kovenav.core.OsmGuidance
import es.penlopjo.kovenav.ui.PhoneMapScreen
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.RemoteUiScreen
import es.penlopjo.kovenav.ui.coordPin
import es.penlopjo.kovenav.ui.isManualPin
import es.penlopjo.kovenav.ui.theme.KoveNavTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * **Las puertas de la pantalla del mapa, solas.** Sale de `MapPreviewCamera.kt` por la regla dura 9 de
 * AGENTS.md, y por la norma dura 5: cada puerta (`◎` norte, `+`/`−`, la larga pulsación, `📍` de la guía de
 * voz, la capa del mapa, el paso de `nav`) escribe la línea de log con la palabra que el rider lee.
 */
    /**
     * The SDK's bottom ETA/arrival card has the id `nav_sheet_content`; the fallback is the content
     * description the accessibility label carries (`33 min, ...`). The search is depth-first: a card with
     * a zero height child is not on screen, so the parent that is laid out is the slot the app pays.
     */
    internal fun MapPreviewActivity.findViewByContent(v: View, needle: String): View? {
        if (v.isVisible && v.height > 0) {
            val d = v.contentDescription?.toString()?.lowercase()
            if (d?.contains(needle) == true) return v
        }
        if (v is android.view.ViewGroup) {
            for (i in 0 until v.childCount) {
                val hit = findViewByContent(v.getChildAt(i), needle)
                if (hit != null) return hit
            }
        }
        return null
    }

    /** Blue dot + the follow camera, both guarded (permission + navigator). */
    internal fun MapPreviewActivity.enableMyLocation(map: GoogleMap) {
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
        runCatching { map.isMyLocationEnabled = true }
            .onFailure { e -> KoveLog.add("map", "capa de ubicación denegada: ${e.message}") }

        // `getMyLocation()` NPEs inside the SDK when no fix is known yet
        // (`Location.set(null)`), so every read is guarded, and the camera centres on
        // the first fix from the location listener.
        runCatching {
            val loc = map.myLocation
            if (loc != null) lastLoc = LatLng(loc.latitude, loc.longitude)
        }
        runCatching {
            map.setOnMyLocationChangeListener { loc ->
                if (loc != null) {
                    val ll = LatLng(loc.latitude, loc.longitude)
                    lastLoc = ll
                    // The shared position is published from the raw fix **only while it is
                    // empty**: the road-snapped feed (guidance) owns it as soon as it exists,
                    // and a raw fix inside a building must never replace the point on the road.
                    // This is the door that gives `◎` and the handlebar ENTER a point to centre
                    // on while planning, where the snapped provider never came up.
                    if (KoveState.position.value == null) KoveState.position.value = ll
                    if (!centered) {
                        centered = true
                        // El primer fix cede igual que el seguidor mientras la track del
                        // rider sostiene la cámara (campo 2026-12-28): el fix puede llegar
                        // **después** del encuadre de la track y re-centraba el rider encima.
                        if (overlay?.trackFrameHolds() == true) {
                            KoveLog.add("map", "la carta lleva la track y la última petición fue encuadrarla: el primer fix no roba la cámara")
                        } else {
                            runCatching {
                                map.animateCamera(
                                    CameraUpdateFactory.newLatLngZoom(LatLng(loc.latitude, loc.longitude), 16f),
                                )
                            }
                        }
                    }
                }
            }
        }
        // The follow camera needs the Navigator (the SDK throws otherwise), so it
        // goes through the same ready callback the TFT panel uses.
        KoveRuntime.nav?.onNavigatorReady {
            // El seguidor cede mientras la track del rider sostiene la cámara (campo
            // 2026-12-28): el navegador listo llega **después** del encuadre de la track y
            // `followMyLocation` re-centraba el rider encima, ganando la última llamada.
            if (overlay?.trackFrameHolds() == true) {
                KoveLog.add("map", "la carta lleva la track y la última petición fue encuadrarla: el seguidor no roba la cámara")
                return@onNavigatorReady
            }
            runCatching {
                map.followMyLocation(
                    GoogleMap.CameraPerspective.TILTED,
                    FollowMyLocationOptions(16f),
                )
            }.onSuccess { KoveLog.add("map", "el mapa sigue al usuario (punto azul + cámara)") }
                .onFailure { e -> KoveLog.add("map", "followMyLocation rechazado: ${e.message}") }
        }
    }

    /** Subscribes to the SDK's road-snapped position (guarded, the SDK throws without a navigator). */
    internal fun MapPreviewActivity.wireSnapped() {
        val coordinator = KoveRuntime.nav ?: run {
            KoveLog.add("map", "sin navegador: el preview usa el GPS raw")
            return
        }
        coordinator.onNavigatorReady {
            if (!isFinishing && !isDestroyed) {
                val provider = coordinator.roadSnapped
                if (provider == null) {
                    KoveLog.add("map", "sin proveedor road-snapped: el preview usa el GPS raw")
                } else {
                    runCatching { provider.addLocationListener(snappedListener) }
                        .onSuccess { KoveLog.add("map", "el preview escucha la posición pegada a la carretera") }
                        .onFailure { e -> KoveLog.add("map", "addLocationListener(road-snapped) rechazado: ${e.message}") }
                }
            }
        }
    }

    /**
     * The Google Maps drop-a-pin: a long press on the map adds that point as a stop.
     * The address comes from the reverse geocoder in the background, so the pin gets
     * a readable name (the rider can rename it in the phone panel later).
     */
    internal fun MapPreviewActivity.wireLongPress(map: GoogleMap) {
        runCatching {
            map.setOnMapLongClickListener { ll ->
                val id = "coord:${ll.latitude},${ll.longitude}"
                val p = Prediction(
                    placeId = id,
                    primary = "Punto en el mapa",
                    secondary = "%.5f, %.5f".format(ll.latitude, ll.longitude),
                )
                RouteStore.rememberCoord(id, ll.latitude, ll.longitude)
                addToRoute(p)
                KoveLog.add("map", "pin por pulsación larga: ${p.secondary}")
                lifecycleScope.launch(Dispatchers.IO) {
                    val name = runCatching {
                        Geocoder(this@wireLongPress, Locale("es"))
                            .getFromLocation(ll.latitude, ll.longitude, 1)
                            ?.firstOrNull()
                            ?.let { a ->
                                (0..a.maxAddressLineIndex.coerceAtMost(1))
                                    .joinToString(", ") { i -> a.getAddressLine(i) }
                            }
                    }.getOrNull()
                    if (!name.isNullOrBlank()) {
                        val next = KoveRuntime.route.value.map {
                            if (it.placeId == id) it.copy(primary = name) else it
                        }
                        KoveRuntime.route.value = next
                        RouteStore.save(this@wireLongPress, next)
                        KoveLog.add("map", "el pin se nombra: $name")
                    }
                }
            }
        }.onFailure { e -> KoveLog.add("map", "pulsación larga rechazada: ${e.message}") }
    }

    internal fun MapPreviewActivity.applyMapType(type: Int) {
        KoveState.mapType.value = type
        prefs().edit { putInt(MainActivity.KEY_MAP_TYPE, type) }
        KoveLog.add("map", "tipo de mapa: ${labelOf(type)}")
    }

    internal fun MapPreviewActivity.labelOf(type: Int) = when (type) {
        GoogleMap.MAP_TYPE_TERRAIN -> "Relieve"
        GoogleMap.MAP_TYPE_SATELLITE -> "Foto"
        GoogleMap.MAP_TYPE_HYBRID -> "Mixto"
        else -> "Mapa"
    }

    internal fun MapPreviewActivity.launchVoice() {
        try {
            voiceLauncher.launch(
                Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(
                        RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                    )
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-ES")
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, "Di el destino"),
            )
        } catch (e: Exception) {
            KoveLog.add("voz", "el teléfono no tiene reconocimiento de voz: ${e.message}")
        }
    }

    internal fun MapPreviewActivity.prefs() = PreferenceManager.getDefaultSharedPreferences(this)

    /** One SDK transition, recorded instead of crashing the process. */
    internal fun MapPreviewActivity.navStep(name: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            KoveLog.add("map", "$name rechazado por el SDK: ${e.message}")
        }
    }
