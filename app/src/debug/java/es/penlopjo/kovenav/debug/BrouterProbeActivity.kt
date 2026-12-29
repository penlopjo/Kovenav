package es.penlopjo.kovenav.debug

import android.app.Activity
import android.os.Bundle
import btools.router.RoutingContext
import btools.router.RoutingEngine
import btools.router.RoutingParamCollector
import es.penlopjo.kovenav.core.KoveLog
import java.io.File

/**
 * Sondeo L3a de T4.4 (paridad DMD2): enrutar **en el dispositivo** con el motor BRouter
 * (`brouter-core`, MIT) sobre los segmentos `rd5` de la zona, para medir tamaño, tiempo y heap
 * antes de integrar (norma del lote: sin dato bueno no se integra). Puerta de banco:
 * `adb shell am start -n es.penlopjo.kovenav/.debug.BrouterProbeActivity` (actividad y no
 * broadcast porque MIUI mata el proceso en segundo plano y el broadcast no entraba). Sólo
 * existe en la build de debug; la ruta de prueba es la fixture de campo Fuensaldaña→Traspinedo
 * (lon,lat;lon,lat, el formato que lee `RoutingParamCollector`).
 */
class BrouterProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // El router sobre 88 MB de rd5 puede tardar: fuera del hilo principal para no colgar
        // onCreate (el dado lo escribe el log, la pantalla es sólo el banco).
        Thread { probe() }.start()
    }

    private fun probe() {
        val dir = File(getExternalFilesDir(null) ?: filesDir, "brouter")
        val profile = File(dir, "Trekking-SmallRoads.brf")
        val rd5 = File(dir, "W5_N40.rd5")
        val rt = Runtime.getRuntime()
        KoveLog.add(
            "router-probe",
            "start: dir ${dir.absolutePath} · profile ${profile.exists()} (${profile.length()} B) · " +
                "rd5 ${rd5.exists()} (${rd5.length()} B) · heap libre ${(rt.maxMemory() - rt.totalMemory() + rt.freeMemory()) / 1048576} MB",
        )
        val t0 = System.nanoTime()
        try {
            val rc = RoutingContext()
            rc.localFunction = profile.absolutePath
            val wps = RoutingParamCollector().getWayPointList("-4.7637721,41.7066036;-4.4746989,41.5759433")
            val engine = RoutingEngine(null, null, dir, wps, rc, RoutingEngine.BROUTER_ENGINEMODE_ROUTING)
            engine.quite = true
            engine.doRun(60_000)
            val ms = (System.nanoTime() - t0) / 1_000_000
            val err = engine.errorMessage
            val track = engine.foundTrack
            val pts = track?.nodes?.size ?: -1
            // bbox de la pista para comprobar que la tesela rd5 cubre la zona. Ojo: BRouter
            // guarda E6 con offset, ilat=(lat+90)*1e6 e ilon=(lon+180)*1e6 (RoutingParamCollector);
            // dividing by 1e7 puts the bbox in Chad and lies to the field log.
            var laMin = 90.0; var laMax = -90.0; var loMin = 180.0; var loMax = -180.0
            track?.nodes?.forEach { n ->
                val la = n.getILat() / 1e6 - 90.0; val lo = n.getILon() / 1e6 - 180.0
                if (la < laMin) laMin = la; if (la > laMax) laMax = la
                if (lo < loMin) loMin = lo; if (lo > loMax) loMax = lo
            }
            KoveLog.add(
                "router-probe",
                "done: ${ms} ms · puntos ${pts} · bbox ${laMin},${loMin}..${laMax},${loMax} · error «$err» · heap usado " +
                    "${(rt.totalMemory() - rt.freeMemory()) / 1048576} MB · pico heap " +
                    "${(rt.totalMemory() - rt.freeMemory()) / 1048576} / ${rt.maxMemory() / 1048576} MB",
            )
        } catch (t: Throwable) {
            val ms = (System.nanoTime() - t0) / 1_000_000
            KoveLog.add("router-probe", "FAIL tras ${ms} ms: ${t.javaClass.simpleName}: ${t.message}")
        }
    }
}