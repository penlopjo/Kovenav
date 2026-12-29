package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.core.AemetAlertWatcher
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RadarStore
import es.penlopjo.kovenav.core.RangeWatcher
import es.penlopjo.kovenav.core.TrackGuideStore
import es.penlopjo.kovenav.core.WeatherWatcher
import es.penlopjo.kovenav.core.TripWatcher
import es.penlopjo.kovenav.core.WaypointWatcher
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RouteStore
import android.widget.FrameLayout
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.kove.expireBurst
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

    /** The collectors: each flow event repaints the panel with the current values. They
     *  run in the **mirroring service** scope (the window context has no lifecycle of its
     *  own), so the mirror lives exactly as long as the mirroring session: with them in
     *  the shell activity, the overlay text froze the moment the rider touched the phone
     *  UI and the shell was destroyed. */
fun TftPanelOverlay.wireUi(scope: CoroutineScope?) {
        scope ?: return
        scope.launch { KoveState.tftUiMirror.collect { renderAll() } }
        scope.launch { KoveState.searchQuery.collect { renderAll() } }
        scope.launch { KoveRuntime.searchResults.collect { renderAll() } }
        scope.launch { KoveRuntime.route.collect { renderAll() } }
        scope.launch { KoveState.radarAhead.collect { renderAll() } }
        scope.launch { KoveState.radarWatchOn.collect { renderAll() } }
        // El aviso de autonomía y repostaje (Todo T1.3, receta C): el estado lo publica `RangeWatcher`
        // (core) y la firma lo firma como texto pintado (`rangeBanner`), así que un evento del Flow
        // repinta sólo la sección `autonomía` si el texto cambió (norma dura 3: una mesa, dos superficies).
        scope.launch { RangeWatcher.status.collect { renderAll() } }
        // El aviso del tiempo en ruta (Todo T1.4, receta C): los puntos los publica `WeatherWatcher`
        // (core, a demanda al abrir la sección) y la firma los firma como texto pintado (`weatherWarning`),
        // así que un evento del Flow repinta sólo la sección `tiempo` si el texto cambió (norma dura 3).
        scope.launch { WeatherWatcher.weather.collect { renderAll() } }
        // El aviso AEMET en ruta (Todo Fase D, D2): los avisos los publica `AemetAlertWatcher`
        // (core) y la firma los firma como texto pintado (`aemetWarning`), así que un aviso nuevo
        // repinta sólo la sección `avisos` si el texto cambió (norma dura 3).
        scope.launch { AemetAlertWatcher.alerts.collect { renderAll() } }
        // Los parciales A/B (Todo T2.1): un colector por Flow; la firma los firma como etiqueta
        // pintada (`partialA`/`partialB`, sólo si su fila está encendida), así que acumulan y
        // repintan sólo la sección `telemetría` (norma dura 3).
        scope.launch { TripWatcher.kmA.collect { renderAll() } }
        scope.launch { TripWatcher.kmB.collect { renderAll() } }
        // La cabecera de la moto y las filas de la carta (Todo T2.4, receta C punto 4): `bike`
        // publica odómetro, presión, autonomía y litros, y `telemetryFlags` conmuta las filas en
        // Ajustes; sin colector, la carta sólo se refresca con el latido de la GPS. La firma
        // (`odo`/`tire`/`telemetryFlags`) decide si el repintado paga la sección `telemetría`.
        scope.launch { KoveState.bike.collect { renderAll() } }
        scope.launch { KoveState.telemetryFlags.collect { renderAll() } }
        // El rumbo a la siguiente parada (Todo T2.1, receta C): lo publica `WaypointWatcher`; la firma
        // del panel es el texto pintado (`WaypointBearing.label`), así que sólo repinta `rumbo`.
        scope.launch { WaypointWatcher.next.collect { renderAll() } }
        scope.launch { KoveState.navRunning.collect { guidance.render(); renderAll() } }
        scope.launch { KoveState.tbt.collect { guidance.render(); renderAll() } }
        scope.launch { KoveState.nightMode.collect { guidance.render(); renderAll() } }
        // La guía desde track (Todo §3.2, lote G3): la cabecera de la TFT pinta el giro que
        // viene aunque el SDK no guíe; la mesa es la misma que lee el móvil (norma dura 3).
        scope.launch { TrackGuideStore.activeId.collect { guidance.render(); renderAll() } }
        scope.launch { TrackGuideStore.step.collect { guidance.render(); renderAll() } }
        // La transparencia de las cartas es una carta nueva: el fill de la píldora, la carta de ruta y
        // el chip se escribe al dibujar el árbol, así que un slider movido en Ajustes tiene que
        // repintar la capa de la TFT (el móvil y la moto leen la misma mesa, y la moto solo cambia
        // cuando algo del árbol cambió). No hay anillo aquí: la forma Ajustes no se espeja.
        scope.launch { KoveState.panelTransparency.collect { renderAll() } }
        scope.launch {
            KoveState.tftVisibleInsets.collect { insets ->
                if (paintsGuidance) {
                    (guidance.header.layoutParams as FrameLayout.LayoutParams).let {
                        it.topMargin = insets.top
                        guidance.header.layoutParams = it
                    }
                    (guidance.footer.layoutParams as FrameLayout.LayoutParams).let {
                        it.bottomMargin = insets.bottom
                        guidance.footer.layoutParams = it
                    }
                }
                requestLayout()
                invalidateTagged("franjas-TFT")
            }
        }
        scope.launch { KoveState.mapType.collect { renderAll() } }
        scope.launch { KoveState.trafficEnabled.collect { renderAll() } }
        scope.launch { KoveState.layersOpen.collect { renderAll() } }
        scope.launch { KoveState.routesOpen.collect { renderAll() } }
        scope.launch { KoveState.routeCardOpen.collect { renderAll() } }
        scope.launch { KoveState.routeEnvelope.collect { renderAll() } }
        scope.launch { KoveState.osmPlan.collect { renderAll() } }
        scope.launch { KoveState.poisOpen.collect { renderAll() } }
        scope.launch { KoveRuntime.roadPois.collect { renderAll() } }
        scope.launch { KoveRuntime.roadPoiCats.collect { renderAll() } }
        scope.launch { KoveRuntime.radars.collect { renderAll() } }
        scope.launch { KoveState.position.collect { renderAll() } }
        scope.launch { RouteStore.coords.collect { renderAll() } }
        scope.launch { CameraMirror.owner.collect { renderAll() } }
        scope.launch { RadarStore.census.collect { renderAll() } }
        scope.launch { KoveState.routeType.collect { renderAll() } }
        scope.launch { KoveState.voiceGuidance.collect { renderAll() } }
        scope.launch { KoveState.mirrorOn.collect { renderAll() } }
        // The routes of the sweep: the probe answers row by row, and `Calcular` pressed on the
        // panel is answered by the SDK, so the list must be rebuilt on each answer. Without these
        // the panel showed `Calcular` as a dead word. The `Alternativas` switch is not drawn on
        // the panel (it is a form switch of the phone), so there is no collector for it here.
        scope.launch { KoveState.routeVariants.collect { renderAll() } }
        scope.launch { KoveState.variantsBusy.collect { renderAll() } }
        scope.launch { RemoteUiFocus.focused.collect { invalidate() } }
        scope.launch { RemoteUiFocus.activeOwner.collect { invalidate() } }
        scope.launch { RemoteControlManager.mode.collect { invalidate() } }
        // The burst of the press is collected, and its expiry is **posted**: the core answers `visible`
        // with the clock it is given, so the panel posts the end of the life and the words go out of the
        // band by themselves (the rider asked for a small time, not a panel that has to be dismissed).
        scope.launch {
            RemoteControlManager.modeBurst.collect { b ->
                if (b != null) {
                    postDelayed(
                        { RemoteControlManager.expireBurst(System.currentTimeMillis()) },
                        b.lifeMs.toLong(),
                    )
                }
                invalidate()
            }
        }
        // El latido de la huella vive con la ventana: en el pintado (sin ventana) sólo escribe
        // la huella el layout, que es cuando las piezas cambian de tamaño de verdad.
        wireTrace()
    }
