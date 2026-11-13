package es.penlopjo.kovenav.core

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Records the ride while mirroring is on, as a GPX track in the app's own folder
 * (`Android/data/es.penlopjo.kovenav/files/routes/track-fecha.gpx`), so the rider can
 * share it later and open it in a touring app.
 *
 * Only the position points are stored (no speed): the bike's own dashboard has the
 * telemetry, and the Kove panel is fed by the phone. The file is written incrementally
 * so a crash or a process kill does not lose the ride, and the header is flushed at
 * start, so a half-finished GPX is a valid file.
 */
class TrackRecorder(private val context: Context) {

    private var writer: FileWriter? = null
    private var client: FusedLocationProviderClient? = null
    private var callback: LocationCallback? = null
    private var file: File? = null
    private var points = 0

    private val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT)
    private val fmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT)

    @SuppressLint("MissingPermission")
    fun start() {
        if (writer != null) return
        val dir = File(context.getExternalFilesDir(null), "routes")
        if (!dir.exists()) dir.mkdirs()
        val f = File(dir, "track-${fmt.format(Date())}.gpx")
        try {
            val w = FileWriter(f)
            w.write(
                """<?xml version="1.0" encoding="UTF-8"?>
<gpx version="1.1" creator="KoveNav" xmlns="http://www.topografix.com/GPX/1/1">
<metadata><name>KoveNav ride</name><time>${stamp.format(Date())}</time></metadata>
<trk><name>KoveNav ride</name><trkseg>
""",
            )
            w.flush()
            writer = w
            file = f
            KoveLog.add("track", "grabando rodada en ${f.name}")
        } catch (e: Exception) {
            KoveLog.add("track", "abrir el fichero de rodada falló: ${e.message}")
            return
        }

        val c = LocationServices.getFusedLocationProviderClient(context)
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { record(it) }
            }
        }
        client = c
        callback = cb
        try {
            val req = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5_000L)
                .setMinUpdateDistanceMeters(15f)
                .build()
            c.requestLocationUpdates(req, cb, null)
            KoveLog.add("track", "actualizaciones de posición activadas (5 s / 15 m)")
        } catch (e: SecurityException) {
            KoveLog.add("track", "sin permiso de ubicación: no se graba la rodada")
        } catch (e: Exception) {
            KoveLog.add("track", "requestLocationUpdates falló: ${e.message}")
        }
    }

    private fun record(loc: Location) {
        val w = writer ?: return
        val t = stamp.format(Date(loc.time))
        try {
            w.write("<trkpt lat=\"${loc.latitude}\" lon=\"${loc.longitude}\"><ele>${loc.altitude}</ele><time>$t</time></trkpt>\n")
            w.flush()
            points += 1
            if (points % 60 == 0) KoveLog.add("track", "$points puntos de rodada grabados")
        } catch (e: Exception) {
            KoveLog.add("track", "escribir el punto falló: ${e.message}")
        }
    }

    /** Closes the file and returns it, so the rider can share it. */
    fun stop(): File? {
        callback?.let { cb -> client?.removeLocationUpdates(cb) }
        callback = null
        client = null
        val w = writer ?: return file
        writer = null
        try {
            w.write("</trkseg></trk>\n</gpx>\n")
            w.close()
        } catch (e: Exception) {
            KoveLog.add("track", "cerrar el fichero falló: ${e.message}")
        }
        KoveLog.add("track", "$points puntos grabados (${file?.name})")
        return file
    }
}
