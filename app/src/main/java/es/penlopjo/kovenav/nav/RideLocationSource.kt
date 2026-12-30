package es.penlopjo.kovenav.nav

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Looper
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RideFix
import es.penlopjo.kovenav.core.carriedBearing
import es.penlopjo.kovenav.core.fallbackBearing
import es.penlopjo.kovenav.core.rideFix

/**
 * Todo T0.4: los usuarios del GPS, con contador. El GPS corre mientras el conjunto no está
 * vacío (**sin usuarios, no hay GPS**); el mismo owner dos veces es un solo usuario, y
 * soltar un owner que no está no cambia nada. Las transiciones son puras para que la
 * prueba JVM las camine: [acquire] responde si esta llamada **arrancó** el GPS y
 * [release] si esta llamada lo **paró**.
 */
class RideUsers {
    private val owners = mutableSetOf<String>()

    val count: Int get() = owners.size

    /** `true` cuando esta llamada arrancó el GPS (el conjunto estaba vacío). */
    fun acquire(owner: String): Boolean {
        val wasEmpty = owners.isEmpty()
        owners += owner
        return wasEmpty
    }

    /** `true` cuando esta llamada paró el GPS (el conjunto quedó vacío). */
    fun release(owner: String): Boolean {
        val hadUsers = owners.isNotEmpty()
        owners -= owner
        return hadUsers && owners.isEmpty()
    }

    /** Suelta a todos: devuelve cuántos había. La usa la puerta de «la aplicación se cerró»
     *  (rider 2026-12-30): sin ella el proceso en caché queda con sus peticiones de GPS y los
     *  watchers siguen anunciando con la app fuera de la pantalla. */
    fun releaseEvery(): Int {
        val n = owners.size
        owners.clear()
        return n
    }
}

/**
 * La fuente común de posición con velocidad, rumbo y hora (Todo T0.4). Las funciones la
 * piden con [acquire] cuando la necesitan y la sueltan con [release]: el espejo pintado,
 * el modo noche automático, los parciales, el SOS… **No crees un servicio permanente**: en
 * segundo plano el GPS solo llega con un servicio en primer plano activo (`MirrorService`
 * o el propio de la función, como el `SosService` de T2.2), y esa es cuenta de quien
 * adquiere.
 *
 * Un log por alta y por baja (hard rule 5: una puerta sin línea de log no se puede
 * comprobar en campo). El último fix se queda en [rideFix] cuando el GPS se para: T1.5
 * lee la última posición para el amanecer y el anochecer.
 */
object RideLocationSource {
    private val users = RideUsers()
    private var client: FusedLocationProviderClient? = null
    private var callback: LocationCallback? = null

    /** El último rumbo válido, para conservarlo cuando el rider está parado. */
    private var lastBearing = -1f

    /** Cuántas funciones están pidiendo posición ahora mismo. */
    val userCount: Int get() = users.count

    /**
     * Registra a [owner] como usuario del GPS y, si era el primero, lo pide. Responde si
     * el GPS está corriendo después de la llamada: `false` cuando falta el permiso de
     * ubicación (el owner **no** queda contado, y el log lo dice).
     */
    fun acquire(context: Context, owner: String): Boolean {
        val app = context.applicationContext
        if (ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            KoveLog.add("loc", "posición: $owner no pudo pedir GPS: falta el permiso de ubicación")
            return false
        }
        if (!users.acquire(owner)) return true
        startClient(app, owner)
        return true
    }

    /** Suelta a [owner]; cuando era el último usuario, el GPS se para (el último fix se queda). */
    fun release(context: Context, owner: String) {
        if (!users.release(owner)) return
        stopClient(owner)
    }

    /** Suelta a todos los usuarios de una vez: la puerta de cierre desde recientes llama aquí
     *  y una sola línea de log nombra la baja (hard rule 5). */
    fun releaseAll(context: Context) {
        val n = users.releaseEvery()
        if (n > 0) stopClient("cierre de la aplicacion")
    }

    private fun startClient(app: Context, owner: String) {
        val c = LocationServices.getFusedLocationProviderClient(app)
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                onResult(result)
            }
        }
        val req = LocationRequest.create().apply {
            setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            // 1 Hz es el paso que el rider lee como movimiento; la cámara de la TFT tiene
            // su propio feed a 300 ms (`mirror/MirrorGpsFeed.kt`), éste es la fuente de
            // funciones (noche automática, parciales, SOS…).
            setInterval(1000L)
            setFastestInterval(500L)
        }
        // El permiso se comprueba **antes** de pedir GPS (lint MissingPermission, y la puerta
        // del rider se oye en campo: sin permiso la línea dice por qué no hay posición).
        val granted = ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            runCatching {
                c.requestLocationUpdates(req, cb, Looper.getMainLooper())
                client = c
                callback = cb
                KoveLog.add("loc", "posición: alta de $owner, se pide GPS")
            }.onFailure { e ->
                KoveLog.add(
                    "loc",
                    "posición: no se pudo pedir GPS en segundo plano: ${e.javaClass.simpleName}: ${e.message} " +
                        "(revisa el permiso de ubicación con la app en segundo plano)",
                )
            }
        } else {
            KoveLog.add("loc", "posición: sin permiso de ubicación, KoveNav no puede pedir GPS (revísalo en los ajustes de la app)")
        }
    }

    private fun stopClient(owner: String) {
        runCatching { client?.let { c -> callback?.let { c.removeLocationUpdates(it) } } }
        client = null
        callback = null
        KoveLog.add("loc", "posición: baja de $owner, se deja de pedir GPS")
    }

    /** Una línea por proceso con la primera fix que llega al flujo crudo: sin ella, «el mapa no gira»
     *  no se distingue en el log de campo entre «el GPS no llega» y «llega sin rumbo» (queja del rider
     *  2026-12-23: seguimiento sí, giro no). */
    private var firstFixLogged = false

    /** El fix con el rumbo que vale: el del fix cuando se mueve, el último cuando está parado. */
    private var lastPoint: Pair<Double, Double>? = null

    private fun onResult(result: LocationResult) {
        var bearing = lastBearing
        result.locations.forEach { loc: Location ->
            val speed = if (loc.hasSpeed()) loc.speed else -1f
            // El proveedor puede mandar fix sin rumbo (medido 2026-12-23: crudo −1 con el
            // seguimiento hecho); entonces manda el rumbo del segmento, sólo con desplazamiento.
            val cur = loc.latitude to loc.longitude
            val fixBearing = if (loc.hasBearing()) loc.bearing else fallbackBearing(lastPoint, cur)
            lastPoint = cur
            if (!firstFixLogged) {
                firstFixLogged = true
                KoveLog.add(
                    "loc",
                    "primera fix del GPS crudo: ${"%.4f".format(loc.latitude)}, ${"%.4f".format(loc.longitude)} " +
                        "a ${"%.1f".format(speed)} m/s, rumbo crudo ${"%.0f".format(fixBearing)}, llevado ${"%.0f".format(bearing)}",
                )
            }
            bearing = carriedBearing(speed, fixBearing, bearing)
            rideFix.value = RideFix(
                lat = loc.latitude,
                lng = loc.longitude,
                speedMps = speed,
                bearingDeg = bearing,
                accuracyM = loc.accuracy,
                timeMs = loc.time,
            )
        }
        lastBearing = bearing
    }
}