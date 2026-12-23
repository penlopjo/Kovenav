package es.penlopjo.kovenav.core

import android.annotation.SuppressLint
import android.content.Context
import es.penlopjo.kovenav.nav.RideLocationSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Todo T2.1: el pegamento Android de [WaypointBearing] (norma dura 3: una mesa, dos superficies —
 * la carta del móvil y la TFT leen este mismo [next]).
 *
 * El rumbo **no** está en [KoveState.position] (ése es un punto a planeador, el que pegado a la
 * carretera usan el mapa y la cámara): viene del GPS crudo de [rideFix], y ese flujo sólo se llena
 * cuando alguien pide el GPS. Así que este watcher **lo pide** (owner `rumbo`, como el espejo o el
 * SOS): no crea un servicio permanente —en segundo plano el GPS sólo llega con uno activo, y esa es
 * cuenta de [RideLocationSource]—, sólo suma un usuario más.
 *
 * En cada fix recalcula la siguiente parada no superada y la publica; sin fix, sin rumbo válido o
 * sin ruta, publica `null` (la carta y la TFT no dibujan nada). Es de **solo lectura**: no
 * registra clave de anillo (norma dura 2), y sus líneas de log son las de alta/baja de GPS.
 */
// Singleton de toda la vida de la app (lo arranca `KoveNavApplication` y no se para): el campo `app`
// guarda el *application context*, que vive tanto como el proceso — no es una fuga (el mismo patrón
// que `TripWatcher`/`BleAutoConnect`). El lint lo marca por ser un campo estático con `Context`; se
// suprime aquí, donde nace, en vez de esconderlo en la baseline.
@SuppressLint("StaticFieldLeak")
object WaypointWatcher {

    /** Usuario de GPS de este watcher (sale en las líneas de alta/baja de `RideLocationSource`). */
    private const val OWNER = "rumbo"

    /** La siguiente parada no superada, o `null` (sin ruta, sin posición, sin rumbo o todas superadas). */
    val next = MutableStateFlow<WaypointBearing.Next?>(null)

    private var scope: CoroutineScope? = null
    private var app: Context? = null

    /** Arranque idempotente: pide el GPS (de aquí sale el rumbo) y recalcula en cada fix. */
    fun start(context: Context) {
        if (scope != null) return
        app = context.applicationContext
        RideLocationSource.acquire(context, OWNER)
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope = s
        s.launch {
            rideFix.collect { fix -> next.value = compute(fix) }
        }
    }

    /** Parada idempotente: suelta el GPS y limpia el estado publicado. */
    fun stop() {
        val s = scope ?: return
        scope = null
        s.cancel()
        next.value = null
        val ctx = app ?: return
        app = null
        RideLocationSource.release(ctx, OWNER)
    }

    /** La siguiente parada a partir de un fix: sin fix, sin rumbo válido o sin ruta, `null`. */
    private fun compute(fix: RideFix?): WaypointBearing.Next? {
        if (fix == null || fix.bearingDeg < 0f) return null // aún no hay rumbo que valga
        val stops = RouteOps.routePoints()
        if (stops.isEmpty()) return null
        return WaypointBearing.next(stops, fix.lat to fix.lng, fix.bearingDeg.toDouble())
    }
}