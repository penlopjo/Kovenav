package es.penlopjo.kovenav.core

import es.penlopjo.kovenav.nav.OsmRouter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Todo T3.2 «Rutas circulares»: el pegamento que mide la vuelta al origen — sin tests JVM
 * (precedente: [MaintenanceWatcher], [ElevationWatcher]); la geometría y la regla de ajuste son
 * [RoundTrip], puras y testeadas.
 *
 * El bucle: cada candidato son los [RoundTrip.POINTS] puntos del círculo **+ el origen al
 * final** (la vuelta cierra), medidos con [OsmRouter.requestPlan] — la petición **sin efectos**
 * de T3.2: nada se escribe en la carta ni en la guía hasta que el rider pulsa «Usar»
 * ([RouteOps.replaceRoute]). Si la medida no queda en ±15 % (`TOLERANCE`), se reescala el radio
 * y se intenta de nuevo, hasta `MAX_TRIES` medidas: **sin abusar del servidor público**.
 *
 * Cada puerta del rider deja su línea de log (norma dura 5), en sus palabras.
 */
object RoundTripPlanner {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Pide una vuelta de `km` desde `origin` (la posición del rider), en el sentido elegido.
     *  Publica el resultado en [KoveRuntime.roundTrip] (o `null` si no hubo vuelta ajustable).
     *  Síncrono para quien llama: el trabajo va en `Dispatchers.IO`. */
    fun run(origin: Pair<Double, Double>, km: Double, clockwise: Boolean) {
        if (km <= 0.0) {
            KoveLog.add("circular", "km inválidos: la circular no se calcula")
            return
        }
        if (KoveRuntime.roundTripBusy.value) {
            KoveLog.add("circular", "ya hay una circular calculándose: espera a que termine")
            return
        }
        KoveRuntime.roundTripBusy.value = true
        KoveLog.add(
            "circular",
            "circular de " + km.toInt() + " km pedida (" +
                (if (clockwise) "horario" else "antihorario") + ")",
        )
        scope.launch(Dispatchers.IO) {
            var radius = RoundTrip.radiusKm(km)
            var preview: RoundTrip.Preview? = null
            var tries = 0
            while (tries < RoundTrip.MAX_TRIES && preview == null) {
                tries++
                val loop = RoundTrip.points(origin, km, clockwise, radiusKm = radius) + origin
                val plan = OsmRouter.requestPlan(loop)
                if (plan == null) {
                    KoveLog.add("circular", "el router no ha dado camino: intento $tries de ${RoundTrip.MAX_TRIES}")
                    break
                }
                val actualKm = plan.totalMeters / 1000.0
                KoveLog.add("circular", "medida $tries de ${RoundTrip.MAX_TRIES}: " + "%.1f km de $km pedidos".format(actualKm))
                when (val fit = RoundTrip.fit(actualKm, km, tries, radius)) {
                    is RoundTrip.Fit.Ok ->
                        preview = RoundTrip.Preview(RoundTrip.pinsOf(loop), actualKm, plan.totalSeconds, tries)
                    is RoundTrip.Fit.Retry -> {
                        radius = fit.radiusKm
                        KoveLog.add("circular", "fuera del ±15 %: se ajusta el radio y se intenta de nuevo")
                    }
                    is RoundTrip.Fit.GiveUp ->
                        KoveLog.add("circular", "sin circular ajustable: el router no queda en ±15 %")
                }
            }
            KoveRuntime.roundTripBusy.value = false
            KoveRuntime.roundTrip.value = preview
            if (preview == null) KoveLog.add("circular", "la carta no se toca: sin circular")
        }
    }
}