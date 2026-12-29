package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.core.AemetAlerts
import es.penlopjo.kovenav.core.AemetAlertWatcher
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.PanelLayers
import es.penlopjo.kovenav.core.PdfStripStore
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RangeWarning
import es.penlopjo.kovenav.core.RangeWatcher
import es.penlopjo.kovenav.core.RoadbookStore
import es.penlopjo.kovenav.core.RoadbookStrip
import es.penlopjo.kovenav.core.RouteLine
import es.penlopjo.kovenav.core.RouteRoad
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.core.Telemetry
import es.penlopjo.kovenav.core.WeatherPlan
import es.penlopjo.kovenav.core.WeatherWatcher
import es.penlopjo.kovenav.core.TripWatcher
import es.penlopjo.kovenav.core.WaypointBearing
import es.penlopjo.kovenav.core.WaypointWatcher

/**
 * **La firma de la panel pintada, sección por sección.** Sale de `TftPanelOverlay.kt` por la regla dura 9
 * de AGENTS.md: la firma es la lectura que el pintado paga, y su forma vive sola. La respuesta de
 * [PanelLayers.dirtySections] es el conjunto de secciones que cambiaron, y el pintado paga sólo esas
 * (`panel 46 ms` del banco era la firma única que reconstría todo).
 *
 * **La regla que se conserva:** la firma es la lectura pintada, no el estado crudo. La posición cruda no
 * entra (un temblor de 10 m no es repintado), y un temblor de batería tampoco.
 */
internal fun TftPanelOverlay.panelSig(uiMirrored: Boolean, night: Boolean, nav: Boolean): PanelLayers.Sig {
    // La barra lee los km que el rider ha corrido sobre la misma carretera que el SDK publicó, y
    // la firma de la barra es la lectura de la barra: el mismo `RouteRoad`/`RouteLine` de la línea
    // del teléfono. La posición cruda no entra en la firma: un temblor de 10 m no es repintado.
    val pos = KoveState.position.value
    val pts = KoveRuntime.route.value.mapNotNull { pt -> RouteStore.coords.value[pt.placeId] }
    val barRoad = RouteRoad.of(pts, KoveState.routeEnvelope.value)
    val barPair = RouteLine.progress(
        barRoad, nav, KoveState.tbt.value.totalMeters, KoveState.tbt.value.remainingMeters,
        pos?.latitude, pos?.longitude,
    )
    return PanelLayers.Sig(
        uiMirrored = uiMirrored,
        night = night,
        nav = nav,
        searchOpen = KoveState.searchSurfaceAllowed(),
        chipQuery = KoveState.searchChipQuery.value,
        searchQuery = KoveState.searchQuery.value,
        searchResults = KoveRuntime.searchResults.value.size,
        routeCardOpen = KoveState.routeCardOpen.value,
        routesOpen = KoveState.routesOpen.value,
        routeStops = KoveRuntime.route.value.size,
        routeType = KoveState.routeType.value.name,
        layersOpen = KoveState.layersOpen.value,
        traffic = KoveState.trafficEnabled.value,
        mapType = KoveState.mapType.value,
        voice = KoveState.voiceGuidance.value,
        poisOpen = KoveState.poisOpen.value,
        roadPois = KoveRuntime.roadPois.value.size,
        roadCats = KoveRuntime.roadPoiCats.value.size,
        radarWatch = KoveState.radarWatchOn.value,
        radarAhead = KoveState.radarAhead.value?.toString(),
        radars = KoveRuntime.radars.value.size,
        census = RadarStore.census.value,
        variants = KoveState.routeVariants.value.size,
        variantsBusy = KoveState.variantsBusy.value,
        pages = ring.pages.toSortedMap().toString(),
        kmNow = barPair.first?.let { Math.round(it * 10) / 10.0 } ?: -1.0,
        totalKm = Math.round(barPair.second * 10) / 10.0,
        owner = CameraMirror.owner.value,
        // **La firma de la carta de telemetría** (A35): la palabra de las banderas y las tres lecturas, en
        // la forma que la carta imprime. Un temblor de batería no repinta: la firma es la lectura pintada.
        telemetryFlags = Telemetry.rows(KoveState.telemetryFlags.value).joinToString(" "),
        battery = Telemetry.pctLabel(KoveState.batteryPct.value),
        range = Telemetry.rangeLabel(Telemetry.rangeOf(KoveState.bike.value)),
        fuel = Telemetry.fuelLabel(Telemetry.fuelOf(KoveState.bike.value)),
        // **La firma de los parciales** (Todo T2.1): la etiqueta que la carta pinta, sólo si su fila
        // está encendida (apagada, vacía — una carta sin parciales no repinta aunque el medidor
        // acumule). La misma mesa que lee la carta del teléfono (norma dura 3).
        partialA = if (Telemetry.PARTIAL_A in KoveState.telemetryFlags.value)
            Telemetry.partialLabel(TripWatcher.kmA.value) else "",
        partialB = if (Telemetry.PARTIAL_B in KoveState.telemetryFlags.value)
            Telemetry.partialLabel(TripWatcher.kmB.value) else "",
        // **La firma del odómetro y la presión** (Todo T2.4): la etiqueta del odómetro (`457,0 km`)
        // sólo si su fila está encendida, y la fila de presión (`Presión 33`) sólo si la cabecera
        // reporta > 0 (medido en campo: `tire_pressure` llega a 0). Vacías si no se pintan: un dato
        // que la carta no pinta no repinta la sección.
        odo = if (Telemetry.ODO in KoveState.telemetryFlags.value)
            Telemetry.odoLabel(KoveState.bike.value.odometer) else "",
        tire = Telemetry.tireLine(KoveState.bike.value).orEmpty(),
        // **La firma del banner de autonomía** (Todo T1.3): el texto que la carta pinta (vacío si no hay
        // aviso). La firma es la lectura pintada: un aviso que se enciende, se apaga o cambia sus km
        // repinta sólo el banner (`PanelLayers.RANGE`), y el latido de la GPS no lo toca.
        rangeBanner = RangeWarning.bannerText(RangeWatcher.status.value).orEmpty(),
        // **La firma del aviso del tiempo en ruta** (Todo T1.4): el texto que [WeatherPlan.threatLine]
        // escribe en `core` (vacío si no hay amenaza), la misma mesa que pinta la carta del teléfono.
        // Un aviso que se enciende o cambia repinta sólo la sección `tiempo` (`PanelLayers.WEATHER`).
        weatherWarning = WeatherPlan.threatLine(WeatherWatcher.weather.value).orEmpty(),
        // **La firma del aviso AEMET en ruta** (Todo Fase D, D2): el texto que [AemetAlerts.cardLine]
        // escribe en `core` (vacío si no hay aviso activo que pise la ruta), la misma mesa que pinta la
        // carta del teléfono. Un aviso que se enciende o cambia repinta sólo la sección `avisos`
        // (`PanelLayers.AEMET`), el latido de la GPS no lo toca.
        aemetWarning = AemetAlerts.cardLine(AemetAlertWatcher.alerts.value).orEmpty(),
        // **La firma del rumbo a la siguiente parada** (Todo T2.1): el texto que [WaypointBearing.label]
        // escribe en `core` (vacío si no hay parada), la misma mesa que pinta el lectura del teléfono.
        // Un rumbo que cambia repinta sólo la sección `rumbo` (`PanelLayers.WAYPOINT`), el latido de la
        // GPS (`kmNow`) no lo toca.
        waypoint = WaypointWatcher.next.value?.let { WaypointBearing.label(it) }.orEmpty(),
        // **La firma de la tira del roadbook** (Todo T4.2, lote 2d): la lectura pintada
        // (`RoadbookStrip.sigText`: ventana de filas, fila efectiva y corrección manual), vacía si
        // no hay roadbook cargado. El latido de la GPS no la toca: sólo cambia cuando cambia lo
        // que la tira pinta (la misma mesa que lee la sección del móvil, norma dura 3).
        roadbook = RoadbookStore.book.value?.let { b ->
            val off = RoadbookStore.manualOffset.value
            val eff = RoadbookStrip.effectiveIndex(RoadbookStore.gpsIndex.value, off, b.rows.size)
            RoadbookStrip.sigText(b, eff, off)
        }.orEmpty(),
        // **La firma de la tira en PDF** (Todo T4.2, lote 5): tamaño de página y desplazamiento
        // en puntos; la hoja pinta rebanadas de [PdfStripStore], así que sólo cambia cuando
        // cambia la tira o su ventana (cargar, vaciar, ▲/▼).
        pdf = PdfStripStore.strip.value?.let {
            "${it.widthPt.toInt()}x${it.heightPt.toInt()}@${PdfStripStore.offsetPt.value.toInt()}"
        }.orEmpty(),
        lineData = listOf(
            KoveRuntime.route.value, RouteStore.coords.value, KoveState.routeEnvelope.value,
            KoveRuntime.roadPois.value, KoveRuntime.roadPoiCats.value, KoveRuntime.radars.value,
        ).hashCode(),
    )
}
