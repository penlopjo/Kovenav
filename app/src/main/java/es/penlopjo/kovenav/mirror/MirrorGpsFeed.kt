package es.penlopjo.kovenav.mirror

import com.google.android.gms.location.LocationListener
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import es.penlopjo.kovenav.core.CameraMirror
import es.penlopjo.kovenav.core.KoveLog

/**
 * **Elfeed de GPS de la ruta pintada, solo.** Sale de `MirrorService.kt` por la regla dura 9 de AGENTS.md:
 * el GPS alimenta la cámara fuera de la guía SDK; durante la guía manda el proveedor del navegador.
 * La puerta de arranque y la de cierre viven juntas.
 */
/** The fallback GPS feed for the panel when SDK guidance is not supplying the position. */
internal fun MirrorService.startGpsFeed() {
    val l = LocationListener { loc -> CameraMirror.panelLocation(loc) }
    gpsListener = l
    runCatching {
        val req = LocationRequest.create().apply {
            setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            // 1 Hz was the measure the rider reads as steps: at 60 km/h one second is 16 m of road,
            // so the follow map jumped once per second. 300 ms keeps the rider on the line, and the
            // paint loop only answers when the camera really moved.
            setInterval(300L)
            setFastestInterval(150L)
        }
        LocationServices.getFusedLocationProviderClient(this).requestLocationUpdates(req, l, handler.looper)
        KoveLog.add("svc", "la TFT pide posición cada 300 ms (el seguidor de la pintura necesita el rider)")
    }.onFailure { e ->
        KoveLog.add(
            "svc",
            "la TFT no pudo pedir posición en segundo plano: ${e.javaClass.simpleName}: ${e.message} " +
                "(revisa el permiso de ubicación con la app en segundo plano)",
        )
    }
}

internal fun MirrorService.stopGpsFeed() {
    gpsListener?.let { l ->
        runCatching { LocationServices.getFusedLocationProviderClient(this).removeLocationUpdates(l) }
    }
    gpsListener = null
}
