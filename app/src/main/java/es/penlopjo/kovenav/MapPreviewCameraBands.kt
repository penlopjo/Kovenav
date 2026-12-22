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
 * **Las paredes del SDK, medidas, solas.** Sale de `MapPreviewCamera.kt` por la regla dura 9 de AGENTS.md, y
 * por la norma dura 4: el `MapTopBand`/`MapBottomBand` de la app y las dos vistas que el SDK pinta (el panel
 * de indicaciones y la carta de tiempo/llegada) son **medidas**, nunca presupuestadas, y `applyMapPadding`
 * centra el frame en el área que el rider ve.
 */
internal var sdkLayoutListener: ViewTreeObserver.OnGlobalLayoutListener? = null
    /**
     * The map camera padding: the room the SDK's cards take (the turn header at the
     * top, the ETA card + footer at the bottom), plus the height of the system bars, plus
     * the width the **tile column** owns on the right (the 44 dp tile + its 8 dp end
     * padding). `GoogleMap.setPadding` moves the camera target and the SDK's anchored UI,
     * so the blue dot is never left under the notifications zone or the nav bar, and the
     * frame a route asks for (`newLatLngBounds`) centers in the area the rider can see:
     * without the right padding, the right half of the framed route lands under
     * `N ◎ + − 🗺 🛣` (the chips row hangs from the pill, not from a tile, and the whole search surface
     * is drawn **only with an empty card**, [SearchRules], so a framed route never pays a list that is
     * not on the screen).
     *
     * The padding also carries the **top band** the phone is hanging things from ([MapTopBand]):
     * the layers panel `🗺`, the search pill with its chips and results (**empty card only**), the radar
     * card, the progress
     * strip. The band is the **measured** bottom of the tallest top container, and it is what puts a
     * framed route in the **lower part** of the map: the layers panel sits at the top and is not
     * transparent to the route, so the padding grows to its bottom and `newLatLngBounds` centers the
     * route below it. With no band, the base `KoveSize.SDK_TOP` (64 dp) is the top room.
     *
     * The bottom side carries the **bottom band** ([MapBottomBand]): the route card, painted in
     * planning **and** guiding and anchored bottom-left, which is not in the 168 dp the SDK footer
     * pays, and gets taller when `🛣` opens the routes block inside it. The padding is the max of the
     * footer and the room the card measures, so the route the
     * rider asked to see whole is framed **out of the card** (the line is not painted behind a card
     * of stops), and closing the card gives the map back.
     *
     * The left side carries the **left band** ([MapLeftBand]): the route line, the vertical rail hung
     * on the left edge that fills with the ride and labels the POIs beside the road. With the old
     * padding (the safe inset only) the left half of a framed route landed **behind the labels** the
     * rider was reading, so the padding pays the measured right edge of the rail plus a gap, and the
     * visible center moves right (`MapCentre.visibleCenterX`).
     */
    internal fun MapPreviewActivity.applyMapPadding() {
        val m = mapRef ?: return
        val d = resources.displayMetrics.density
        val top = MapCentre.topPaddingPx(
            bandPx = MapTopBand.bandPx.value,
            basePx = (KoveSize.SDK_TOP * d).toInt(),
            sysBarPx = sysBar.top,
            gapPx = (8 * d).toInt(),
        )
        val left = MapCentre.leftPaddingPx(
            edgePx = MapLeftBand.edgePx.value,
            sysBarPx = sysBar.left,
            gapPx = (8 * d).toInt(),
        )
        runCatching {
            m.setPadding(
                left,
                top,
                sysBar.right + (52 * d).toInt(),
                MapCentre.bottomPaddingPx(
                    topPx = MapBottomBand.topPx.value,
                    screenPx = resources.displayMetrics.heightPixels,
                    basePx = (168 * d).toInt(),
                    sysBarPx = sysBar.bottom,
                    gapPx = (8 * d).toInt(),
                ),
            )
        }.onFailure { e -> KoveLog.add("map", "padding del mapa rechazado: ${e.message}") }
        // la carta del SDK cambia de altura con la maniobra (el SDK la repinta), y la banda de arriba
        // es la que mide la app: tras el padding, la carta se mide en el siguiente layout, y la banda
        // mueve el padding otra vez si la medida cambia
        if (KoveState.navRunning.value) navView?.post { measureSdkBand() }
    }

    /**
     * la medida de las dos paredes del SDK se toma en cada pase de layout del `NavigationView` (el SDK
     * infla y repinta sus cartas dentro), y se quita con la ventana (`onDestroy`). Con la guía parada el
     * listener no mide: la app pintada en planning no tiene panel de indicaciones que respetar.
     */
    internal fun MapPreviewActivity.wireSdkBandWatcher() {
        val nv = navView ?: return
        if (sdkLayoutListener != null) return
        val l = ViewTreeObserver.OnGlobalLayoutListener {
            if (KoveState.navRunning.value) measureSdkBand()
        }
        sdkLayoutListener = l
        runCatching { nv.viewTreeObserver.addOnGlobalLayoutListener(l) }
            .onFailure { e -> KoveLog.add("map", "el vigilante del panel SDK no entró: ${e.message}") }
    }

    internal fun MapPreviewActivity.unwireSdkBandWatcher() {
        val nv = navView ?: return
        val l = sdkLayoutListener ?: return
        sdkLayoutListener = null
        runCatching { nv.viewTreeObserver.removeOnGlobalLayoutListener(l) }
    }

    /**
     * el panel de giros del SDK medido en px de la raíz. La app no lo dibuja: el SDK pone la carta de
     * giro y la siguiente maniobra en su propio layout, y la línea de progreso y la carta de la app
     * tienen que pintarse **debajo** del borde inferior del panel, no encima. La medida es la vista del
     * SDK (`trip_pager_container`), no un presupuesto, y el slot se limpia cuando la carta desaparece
     * (guía parada, `NavCamera`), para que la banda vuelva a ser la app sola.
     *
     * la carta de tiempo/llegada del SDK entra en la banda de abajo (`nav_sheet_content`): la línea
     * para antes de su borde de arriba medido, y la cámara deja el hueco del panel de ETA/footer.
     */
    internal fun MapPreviewActivity.measureSdkBand() {
        val nv = navView ?: return
        // El panel de indicaciones que el SDK repinta es el `trip_pager_container`: la carta de giro y la
        // siguiente maniobra viven dentro. La app no lo dibuja, así que la línea y la carta de la app
        // tienen que colgar de su **borde de abajo** medido, no de la carta de giro sola.
        val topPanel = runCatching { nv.findViewById<View>(NavR.id.trip_pager_container) }.getOrNull()
        val prevTop = MapTopBand.slotPx(MapTopBand.SLOT_SDK)
        val topBottom = topPanel?.let { card ->
            if (card.isVisible && card.height > 0) {
                val loc = IntArray(2)
                card.getLocationInWindow(loc)
                loc[1] + card.height
            } else null
        }
        if (topBottom == null) {
            if (prevTop > 0) MapTopBand.clearSlot(MapTopBand.SLOT_SDK)
        } else if (topBottom != prevTop) {
            MapTopBand.setSlot(MapTopBand.SLOT_SDK, topBottom)
            KoveLog.add(
                "map",
                "el panel de indicaciones del SDK ocupa ${topBottom}px de arriba: la línea y la carta de la app se pintan debajo",
            )
        }

        // La carta de tiempo / llegada del SDK es la pared de abajo: su borde de arriba se mide en px
        // de la raíz. La línea de la izquierda para antes de ella, y la cámara paga el hueco que deja.
        val eta = runCatching { nv.findViewById<View>(NavR.id.nav_sheet_content) }.getOrNull()
            ?: findViewByContent(nv, "min")
        val prevBottom = MapBottomBand.slotPx(MapBottomBand.SLOT_SDK)
        if (!sdkProbeLogged) {
            sdkProbeLogged = true
            KoveLog.add(
                "map",
                "sonda del panel SDK: panel ${topPanel?.javaClass?.simpleName} h=${topPanel?.height} " +
                    "vis=${topPanel?.visibility} · eta ${eta?.javaClass?.simpleName} h=${eta?.height} vis=${eta?.visibility}",
            )
        }
        val etaTop = eta?.let { card ->
            if (card.isVisible && card.height > 0) {
                val loc = IntArray(2)
                card.getLocationInWindow(loc)
                loc[1]
            } else null
        }
        if (etaTop == null) {
            if (prevBottom >= 0) MapBottomBand.clearSlot(MapBottomBand.SLOT_SDK)
        } else if (etaTop != prevBottom) {
            MapBottomBand.setSlot(MapBottomBand.SLOT_SDK, etaTop)
            KoveLog.add(
                "map",
                "la carta de tiempo/llegada del SDK empieza en ${etaTop}px: la línea y el encuadre se pintan por encima",
            )
        }
    }
