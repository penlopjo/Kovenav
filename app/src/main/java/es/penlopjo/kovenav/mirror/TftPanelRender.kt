package es.penlopjo.kovenav.mirror
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.isNotEmpty
import androidx.core.view.isVisible
import com.google.android.gms.maps.GoogleMap
import es.penlopjo.kovenav.MainActivity
import es.penlopjo.kovenav.R
import es.penlopjo.kovenav.core.AemetAlerts
import es.penlopjo.kovenav.core.AemetAlertWatcher
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.OsmViewStore
import es.penlopjo.kovenav.core.MapViews
import es.penlopjo.kovenav.core.MapViewKind
import es.penlopjo.kovenav.core.MapSourceStore
import es.penlopjo.kovenav.core.MapSource
import es.penlopjo.kovenav.core.PanelLayers
import es.penlopjo.kovenav.core.RangeWarning
import es.penlopjo.kovenav.core.nightPreferenceLabel
import es.penlopjo.kovenav.core.RangeWatcher
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.core.WeatherPlan
import es.penlopjo.kovenav.core.WeatherWatcher
import es.penlopjo.kovenav.core.WaypointBearing
import es.penlopjo.kovenav.core.WaypointWatcher
import es.penlopjo.kovenav.core.TripWatcher
import kotlin.math.min
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RouteCardRules
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RouteRoad
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.kove.HandlebarKey
import es.penlopjo.kovenav.kove.HandlebarKeyManager
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.ui.PlacesSearch
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.ui.categoryLabel
import es.penlopjo.kovenav.ui.distanceLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import es.penlopjo.kovenav.ui.theme.KoveShape
import es.penlopjo.kovenav.ui.theme.KoveSp
import es.penlopjo.kovenav.ui.theme.KoveSpace
import es.penlopjo.kovenav.ui.theme.KoveStroke
import es.penlopjo.kovenav.ui.theme.KoveSize

/**
 * The render of the map-side painted cards, split from [TftPanelOverlay]: the radar
 * card, the progress strip (line), the telemetry card and the layers panel.
 * They are extension functions of the overlay: every one re-builds its container from
 * the current Flows, registers its ring keys ([PanelRing.ringSpec]) and its page window
 * ([PanelRing.sectionViewport]), and the presses go through [TftUiOps] with the phone's
 * keys, exactly as before the split. The search rows live in [TftPanelRenderSearch] and
 * the route card in [TftPanelRenderRouteCard], both split by surface (norma dura 9).
 */

    // --------------------------------------------------------- the radar card
    /** The top-left radar card. [uiMirrored] is `UI en TFT`: with the mirror off the phone's cards
     *  are not drawn on the bike screen, so the card is GONE and its (read-only) rows are not on
     *  the screen. The tiles and the panels of the top slot are **not** gated by it. */
    internal fun TftPanelOverlay.renderRadar(p: PanelSkin.Pal, uiMirrored: Boolean) {
        ring.beginSection(PanelLayers.RADAR)
        val ahead = KoveState.radarAhead.value
        val show = uiMirrored && KoveState.radarWatchOn.value && ahead != null
        radarCard.visibility = if (show) View.VISIBLE else View.GONE
        if (ahead == null) return
        val meters = if (ahead.meters < 950) "${ahead.meters} m" else "%.1f km".format(ahead.meters / 1000.0)
        radarCard.paint(p, p.warn)
        radarCircle.text = ahead.limitKmh?.toString() ?: "📷"
        // The letters of a filled yellow sign are CartoDroid's dark brown: white on `#FFFF00` is
        // 1.7:1, so a 30 km/h limit painted in white is not a limit the rider reads.
        radarCircle.setTextColor(p.onWarn)
        radarCircle.background = skin.rounded(21f, p.warn, KoveStroke.NONE, 0)
        radarTitle.text = context.getString(R.string.tft_radar_title, meters)
        radarTitle.setTextColor(p.ink)
        radarLabel.text = ahead.label
        radarLabel.setTextColor(p.soft)
        radarLabel.visibility = if (ahead.label.isNotBlank()) View.VISIBLE else View.GONE
        radarMode.text = if (KoveState.navRunning.value) "aviso activo" else "lista de la ruta"
        radarMode.setTextColor(p.warn)
    }

    // ------------------------------------------------- el banner de autonomía (Todo T1.3)
    /**
     * **El banner del aviso de autonomía y repostaje** (Todo T1.3, receta C): pinta el texto que
     * [RangeWarning.bannerText] escribe en `core` — la misma mesa que lee el banner del teléfono
     * (norma dura 3). Cuelga del `radarStack` (top-left), encima de la carta de radar, y sale por
     * [RangeWatcher] (el muestreo vive en `core`).
     *
     * **Superficie de solo lectura**: `beginSection` limpia su viewport y la carta no registra ninguna
     * clave (norma dura 2: el precedente es la línea de progreso y la carta de telemetría). El borde es
     * el acento de aviso (`p.warn`, la misma carta de lenguaje que la carta de radar): un aviso que no
     * destaca no es un aviso.
     */
    internal fun TftPanelOverlay.renderRange(p: PanelSkin.Pal, uiMirrored: Boolean) {
        ring.beginSection(PanelLayers.RANGE)
        val text = RangeWarning.bannerText(RangeWatcher.status.value)
        rangeCard.visibility = if (uiMirrored && text != null) View.VISIBLE else View.GONE
        if (text == null) return
        rangeCard.paint(p, p.warn)
        rangeText.text = text
        rangeText.setTextColor(p.ink)
    }

    // ------------------------------------------------- el aviso del tiempo en ruta (Todo T1.4)
    /**
     * **El aviso del tiempo en ruta** (Todo T1.4, receta C): pinta el texto que [WeatherPlan.threatLine]
     * escribe en `core` — la misma mesa que lee la línea de aviso de la carta del teléfono (norma dura 3).
     * Cuelga del `radarStack` (top-left), junto al banner de autonomía, y sale por [WeatherWatcher] (la
     * carga vive en `core`, a demanda al abrir la sección).
     *
     * **Superficie de solo lectura**: `beginSection` limpia su viewport y la carta no registra ninguna
     * clave (norma dura 2). El borde es el acento de aviso (`p.warn`): un aviso que no destaca no es un
     * aviso. Sin amenaza cargada, la carta queda `GONE` (no se pinta).
     */
    internal fun TftPanelOverlay.renderWeather(p: PanelSkin.Pal, uiMirrored: Boolean) {
        ring.beginSection(PanelLayers.WEATHER)
        val text = WeatherPlan.threatLine(WeatherWatcher.weather.value)
        weatherCard.visibility = if (uiMirrored && text != null) View.VISIBLE else View.GONE
        if (text == null) return
        weatherCard.paint(p, p.warn)
        // Sin icono ni interpolación (como el banner de autonomía): el aviso lo marca el **borde** `p.warn`
        // y la tinta, no un prefijo en el texto — evita `SetTextI18n` y deja el texto de `core` igual
        // que pinta la carta del móvil (norma dura 3).
        weatherText.text = text
        weatherText.setTextColor(p.ink)
    }

    // --------------------------------------- el aviso AEMET en ruta (Todo Fase D, D2)
    /**
     * **El aviso AEMET en ruta** (Todo Fase D, D2, receta C): pinta la línea que
     * [AemetAlerts.cardLine] escribe en `core` — la misma mesa que pinta la carta del móvil (norma
     * dura 3). Cuelga del `radarStack` (top-left), junto al aviso del tiempo, y sale por
     * [AemetAlertWatcher] (el watcher pide los avisos; la firma es el texto pintado).
     *
     * **Superficie de solo lectura**: `beginSection` limpia su viewport y la carta no registra
     * ninguna clave (norma dura 2). El borde es el acento de aviso (`p.warn`): un aviso que no
     * destaca no es un aviso. Sin aviso activo que pise la ruta, la carta queda `GONE`.
     */
    internal fun TftPanelOverlay.renderAemet(p: PanelSkin.Pal, uiMirrored: Boolean) {
        ring.beginSection(PanelLayers.AEMET)
        val text = AemetAlerts.cardLine(AemetAlertWatcher.alerts.value)
        aemetCard.visibility = if (uiMirrored && text != null) View.VISIBLE else View.GONE
        if (text == null) return
        aemetCard.paint(p, p.warn)
        aemetText.text = text
        aemetText.setTextColor(p.ink)
    }

    // --------------------------------------- el rumbo a la siguiente parada (Todo T2.1)
    /**
     * **El rumbo a la siguiente parada** (Todo T2.1, receta C): pinta la flecha relativa (glifo de
     *  ocho direcciones) y el texto que [WaypointBearing] escribe en `core` — la misma mesa que lee el
     *  lectura del teléfono (norma dura 3). Cuelga del `radarStack` (top-left), junto al banner de
     *  autonomía y al aviso del tiempo.
     *
     * **Superficie de solo lectura**: `beginSection` limpia su viewport y la carta no registra ninguna
     *  clave (norma dura 2). El borde es el acento informativo (`p.accent`): es un dato de navegación,
     *  no un aviso. Sin parada objetivo, la carta queda `GONE` (no se pinta).
     */
    internal fun TftPanelOverlay.renderWaypoint(p: PanelSkin.Pal, uiMirrored: Boolean) {
        ring.beginSection(PanelLayers.WAYPOINT)
        val next = WaypointWatcher.next.value
        waypointCard.visibility = if (uiMirrored && next != null) View.VISIBLE else View.GONE
        if (next == null) return
        waypointCard.paint(p, p.accent)
        waypointArrow.text = WaypointBearing.arrowGlyph(next.arrowDeg)
        waypointArrow.setTextColor(p.accent)
        waypointText.text = WaypointBearing.label(next)
        waypointText.setTextColor(p.ink)
    }

    // ------------------------------------------------------- the progress strip
    /** The progress strip, in the same stack as the radar card. [uiMirrored] is `UI en TFT`: with
     *  the mirror off the stack is closed, so the strip is not drawn and not in the ring. */
    /**
     * La **línea de la izquierda** en la TFT: la misma carta, la misma [RouteLine] y el mismo color
     * semántico que `ui/PhoneRouteLine.kt`. La barra horizontal de arriba **ya no existe**: la
     * línea es la carretera pintada a la izquierda, llena del origen al rider, con la marca de cada POI y
     * las letras de lo que **hay por delante** del rider (`⛽ 2,4 km`, `📷 950 m`, `🏁 35,6 km`).
     *
     * **Read-only**: la carta no registra clave, no hay `●` que la pulse. La puerta del aviso de radar
     * (1 Hz, voz + biiiz) sigue siendo `📷` de las capas (`LAYERS_RADAR_WATCH`), y el `📷` de la línea es
     * el signo de la categoría encendida, no una puerta.
     *
     * El **rail** es el hueco medido del `lineView` en la carta `radarStack`: la Kove usa la altura real
     * del raíl cuando ya está layout, y `railHdp` solo como fallback antes de medir. El `lay` se hace en
     * esas px, con `rowHpx` de `KoveSize.BAR_ROW`. Las filas se reparten por todo el raíl; el panel no
     * tiene scroll: `lay` conserva las marcas que caben en la altura medida, sin moverlas.

     */
    internal fun TftPanelOverlay.renderLine(p: PanelSkin.Pal, uiMirrored: Boolean) {
        ring.beginSection(PanelLayers.BAR)
        val route = KoveRuntime.route.value
        val coords = RouteStore.coords.value
        val pts = route.mapNotNull { pt -> coords[pt.placeId] }
        val pos = KoveState.position.value
        // el mismo par `(kmNow, totalKm)` de la línea, sobre la misma carretera
        val road = RouteRoad.of(pts, KoveState.routeEnvelope.value)
        val linePair = RouteLine.progress(road, KoveState.navRunning.value, KoveState.tbt.value.totalMeters,
            KoveState.tbt.value.remainingMeters, pos?.latitude, pos?.longitude)
        val total = linePair.second
        val km = linePair.first
        val kinds = KoveRuntime.roadPoiCats.value
        val marks = RouteLine.marks(
            route, coords, KoveRuntime.roadPois.value, KoveRuntime.radars.value, kinds, km, total, road,
        )
        val railHpx = if (lineView.height > 0) lineView.height else skin.dp(railHdp.toInt())
        val rowHpx = skin.dp(KoveSize.BAR_ROW.toInt())
        val placed = RouteLine.lay(marks, total, railHpx, rowHpx, RouteLine.origin(km, total))
        lineCard.visibility = if (uiMirrored && total > 0.0 && placed.isNotEmpty()) View.VISIBLE else View.GONE
        // el stack del top-left: la carta de radar, el banner de autonomía (Todo T1.3) y la línea de la
        // ruta; la barra horizontal pintada ya no existe, así que la línea es la única carta de progreso
        // del panel. El banner cuenta: si sólo él está visible, el stack sigue abierto.
        radarStack.visibility = if (uiMirrored && (radarCard.isVisible || lineCard.isVisible || rangeCard.isVisible || weatherCard.isVisible || aemetCard.isVisible || waypointCard.isVisible)) View.VISIBLE else View.GONE
        if (lineCard.visibility != View.VISIBLE) {
            // la **razón de la carta cerrada** se escribe una vez (norma dura 5): sin `UI en TFT`, sin carretera
            // medida o sin filas, la carta no se pinta, y medido en el banco del 2026-11-28 la sesión entera no
            // escribió `línea TFT` — la puerta estaba cerrada y el log no lo decía. La puerta de la Kove se
            // comprueba en la carretera, y la razón tiene que estar en el log.
            val gate = lineGateLog(uiMirrored, road.size, placed.size)
            if (gate != null) KoveLog.add("pintado", "línea TFT: $gate")
            return
        }
        lineCard.paint(p, p.accent)
        lineTitle.text =
            if (km != null) "${"%.1f".format(km)} km de ${"%.1f".format(total)}"
            else "${"%.1f".format(total)} km de ruta"
        lineTitle.includeFontPadding = false
        lineTitle.setTextColor(p.ink)
        lineView.placed = placed
        lineView.totalKm = total
        lineView.kmNow = km
        lineView.pal = p
        lineView.invalidate()
        lineLabels.removeAllViews()
        for (pl in placed) {
            val ink = when (pl.mark.kind) {
                RouteLine.DEST, "radar" -> p.warn
                RouteLine.WP -> p.ink
                else -> p.accent
            }
            val tv = skin.tv(
                RouteLine.tag(pl.mark),
                KoveSp.META,
                ink,
            ).apply {
                includeFontPadding = false
                gravity = Gravity.CENTER_VERTICAL
            }
            val lp = skin.fl(ViewGroup.LayoutParams.MATCH_PARENT, rowHpx, Gravity.TOP)
            lp.topMargin = pl.y
            lineLabels.addView(tv, lp)
        }
        // la carta no pinta resumen de POIs debajo del raíl (el rider lo sacó de la línea el 2026-11-23):
        // el raíl es la escala, y lo que la escala se come se dice en el log de pintado, no en la carta
        val rows = placed.size
        val fallen = RouteLine.dropped(marks, placed).size
        val corridor = KoveRuntime.roadPois.value.size
        // la **cota de lo que se ve desde el manillar** se escribe en el log de las dos superficies, con la
        // medida (la más lejos que entra, la más cerca que se queda fuera): es la línea que fija la banda de
        // 100-200 m en campo (A32, `hay POIs en la línea que no están en la vía real`). El dedup y la carta
        // cerrada viven en `TftPanelLineLog.kt`.
        val line = linePaintLog(railHpx, rows, fallen, corridor, KoveRuntime.roadPois.value, road, kinds)
        if (line != null) KoveLog.add("pintado", line)
    }

    // ---------------------------------------------------------- the telemetry card
    /**
     * **La carta de telemetría pintada** (A35, la petición del rider del 2026-11-27): `Bat`, `Aut`, `Comb`,
     *  pegada al **borde de abajo a la derecha**, ajustada al texto (letra `KoveSp.META`),
     *  y la carta de ruta cuelga a la izquierda. Las filas vienen de `Telemetry.rows` (`core`) — la misma regla
     *  que el teléfono pinta (norma dura 3) — y los rótulos salen de `Telemetry.rowLine`: `Bat 87 %`, `Aut - km`,
     *  `Comb - l` (el valor que falta es `-`, y la unidad se queda).
     *
     * **Superficie de solo lectura**: `beginSection` limpia su viewport, y la carta no registra ninguna clave
     *  (norma dura 2: el precedente es la **línea de progreso**). La altura medida de la carta es la banda de
     *  abajo (`bottomBandPx`), y el **centro pintado** la lee, así que la **flecha** sube con la carta.
     */
    internal fun TftPanelOverlay.renderTelemetry(p: PanelSkin.Pal, uiMirrored: Boolean) {
        ring.beginSection(PanelLayers.TELEMETRY)
        val flags = KoveState.telemetryFlags.value
        val rows = Telemetry.rows(flags)
        // **La fila de presión** (Todo T2.4): sólo existe si la cabecera reporta > 0 (medido en
        // campo: `tire_pressure` llega a 0), y la condiciona el dato, no un interruptor de Ajustes.
        val tire = Telemetry.tireLine(KoveState.bike.value)
        telemetryCard.paint(p)
        // **La carta se pinta sin rótulo** (la regla del rider del 2026-11-27): las filas son la carta, y
        // la carta entera es la sección pagada, así que las filas se reconstruyen todas.
        while (telemetryCard.isNotEmpty()) telemetryCard.removeViewAt(telemetryCard.childCount - 1)
        // Parciales A/B (Todo T2.1): la misma mesa que lee la carta del teléfono (norma dura 3).
        // Sólo se pintan si su fila está encendida; el colector de `TripWatcher` repinta la sección.
        val values = Telemetry.valuesOf(
            KoveState.batteryPct.value,
            KoveState.bike.value,
            partialA = TripWatcher.kmA.value,
            partialB = TripWatcher.kmB.value,
        )
        rows.forEach { label ->
            val lp = skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (telemetryCard.isNotEmpty()) lp.topMargin = skin.dp(KoveSpace.XS.toInt())
            telemetryCard.addView(
                skin.tv(Telemetry.rowLine(label, values.getValue(label)), KoveSp.META, p.ink).apply {
                    typeface = Typeface.MONOSPACE
                },
                lp,
            )
        }
        // La fila de presión al final de la carta (Todo T2.4): misma letra y tinta que las filas.
        if (tire != null) {
            val lp = skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            if (telemetryCard.isNotEmpty()) lp.topMargin = skin.dp(KoveSpace.XS.toInt())
            telemetryCard.addView(
                skin.tv(tire, KoveSp.META, p.ink).apply { typeface = Typeface.MONOSPACE },
                lp,
            )
        }
        telemetryCard.visibility =
            if (uiMirrored && (rows.isNotEmpty() || tire != null)) View.VISIBLE else View.GONE
        // la puerta es audible, y dice la altura que la banda paga (norma dura 5)
        val painted = rows.size + if (tire != null) 1 else 0
        if (lastTelemetryRows != painted) {
            lastTelemetryRows = painted
            KoveLog.add(
                "pintado",
                "${Telemetry.paintLine(flags, if (tire != null) 1 else 0)} · banda de abajo " +
                    "${bottomBandPx()}px",
            )
        }
    }

    // ---------------------------------------------------------- the layers panel
    internal fun TftPanelOverlay.renderLayers(p: PanelSkin.Pal, night: Boolean, availW: Int) {
        ring.beginSection(PanelLayers.LAYERS)
        layersCard.visibility = if (KoveState.layersOpen.value) View.VISIBLE else View.GONE
        if (layersCard.visibility != View.VISIBLE) return
        layersCard.removeAllViews()
        val src = MapSourceStore.source.value
        // Las vistas que existen en el motor en vigor (regla pura, la misma del móvil):
        // con OSM la única vista es la suya y se pinta quieta, sin clave de anillo.
        val views: List<TextView> = MapViews.viewsOf(src).map { view ->
            when (view) {
                MapViewKind.OSM -> chip(RemoteUiKeys.osmView(MapViewKind.OSM), OsmViewStore.view.value == MapViewKind.OSM, p, action = { ops.osmView(MapViewKind.OSM) })
                MapViewKind.ORTO -> chip(RemoteUiKeys.osmView(MapViewKind.ORTO), OsmViewStore.view.value == MapViewKind.ORTO, p, action = { ops.osmView(MapViewKind.ORTO) })
                MapViewKind.NORMAL -> chip(RemoteUiKeys.CHIP_MAP, KoveState.mapType.value == GoogleMap.MAP_TYPE_NORMAL, p, action = { ops.mapType(GoogleMap.MAP_TYPE_NORMAL, "Mapa") })
                MapViewKind.SATELLITE -> chip(RemoteUiKeys.CHIP_SATELLITE, KoveState.mapType.value == GoogleMap.MAP_TYPE_SATELLITE, p, action = { ops.mapType(GoogleMap.MAP_TYPE_SATELLITE, "Foto") })
                MapViewKind.HYBRID -> chip(RemoteUiKeys.CHIP_HYBRID, KoveState.mapType.value == GoogleMap.MAP_TYPE_HYBRID, p, action = { ops.mapType(GoogleMap.MAP_TYPE_HYBRID, "Híbrida") })
                MapViewKind.TERRAIN -> chip(RemoteUiKeys.CHIP_TERRAIN, KoveState.mapType.value == GoogleMap.MAP_TYPE_TERRAIN, p, action = { ops.mapType(GoogleMap.MAP_TYPE_TERRAIN, "Relieve") })
            }
        }
        layersCard.paint(p)
        val box = LinearLayout(context).apply { orientation = skin.VERTICAL }
        layersCard.addView(box, skin.lin(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        skin.chipFlow(
            box,
            listOf(
                // Every chip is a control of the ring, with the key the phone control carries
                // (the phone's four switches are 44 dp glyph tiles, so `Tráfico` carries the
                // key `🚗`, `Voz` the key `🔊`, `Noche` `🌙` and the radar watch `📷`), and the
                // press is the state write of [TftUiOps] with the phone's prefs key, so the
                // phone shows the same chip ticked when it wakes.
                // Motor de cartografía (rider 2026-12-30): la tarjeta pinta el motor y las
                // vistas que existen en él (`MapViews.viewsOf`, regla pura en core), así que
                // con carta OSM no nacen las cuatro claves de Google que no pintan nada.
                chip("Google", src == MapSource.Google, p, key = RemoteUiKeys.mapSource(MapSource.Google), action = { ops.mapSource(MapSource.Google) }),
                chip("OSM", src == MapSource.Osm, p, key = RemoteUiKeys.mapSource(MapSource.Osm), action = { ops.mapSource(MapSource.Osm) }),
                *views.toTypedArray(),
                chip("Tráfico", KoveState.trafficEnabled.value, p, key = RemoteUiKeys.LAYERS_TRAFFIC, action = { ops.traffic(!KoveState.trafficEnabled.value) }),
                chip("Voz", KoveState.voiceGuidance.value, p, key = RemoteUiKeys.LAYERS_VOICE, action = { ops.voice(!KoveState.voiceGuidance.value) }),
                // El `🌙` cicla el modo (Todo T1.5): la etiqueta dice el modo (Día/Noche/Auto),
                // el relleno es el valor efectivo; la puerta es la única (`cycleNightMode`).
                chip(nightPreferenceLabel(KoveState.nightPreference.value), night, p, key = RemoteUiKeys.LAYERS_NIGHT, action = { ops.night(!night) }),
                chip("Radares avisos", KoveState.radarWatchOn.value, p, key = RemoteUiKeys.LAYERS_RADAR_WATCH, action = { ops.radarWatch(!KoveState.radarWatchOn.value) }),
                chip(RemoteUiKeys.CHIP_MIRROR, KoveState.mirrorOn.value, p, action = { ops.mirrorCam(!KoveState.mirrorOn.value) }),
                chip(RemoteUiKeys.CHIP_UI_IN_TFT, KoveState.tftUiMirror.value, p, action = { ops.tftUi(!KoveState.tftUiMirror.value) }),
            ),
            // The chips wrap at the **card's inner width** ([cardInner] of `renderAll`), not at the
            // width of the panel: the card is the surface the rider reads, and a row that wraps at a
            // wider number hangs outside its border.
            availW,
            maxRows = 4,
        )
        // `Ver ruta` frames the route on the **panel** map: the phone card is planning-only, so
        // the chip is drawn here when the rider is planning, and `●` frames the panel camera
        // (the phone frames its own map when it is awake).
        if (!KoveState.navRunning.value) {
            box.addView(
                chip(RemoteUiKeys.CHIP_OVERVIEW, false, p, action = { ops.overview() }),
                skin.lin(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = skin.dp(KoveSpace.SM.toInt()) },
            )
        }
        // The line of who drives the camera is not painted here, as it is not painted in the phone
        // panel: the two mirror chips above say what travels to the TFT, which is the switch the
        // rider of the bike uses, and the sentence is diagnosis, so it lives in the log
        // (`CameraMirror.ownerLine()` is written by `MirrorService` with the mirror state).
        // The state of the radar census and its refresh button are **not** here either: the phone
        // moved them to the Ajustes form (the panel de capas is the switchboard of the map, and
        // the census is a dataset that never appears painted on it), and this screen has no Ajustes
        // form. The key lives only in the menu, so a ring painted in this card for a control this
        // screen does not have would be an anillo mentira for the rider of the bike.
    }
