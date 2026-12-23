package es.penlopjo.kovenav.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * El muestreo del mantenimiento (Todo T2.7): mantiene vivos los contadores del odómetro
 * persistido y avisa al conectar la moto. El mismo patrón que [TripWatcher]/[RangeWatcher]: lee
 * el estado compartido y escribe en [MaintenanceStore] (el único escritor de los datos),
 * **no se testea en JVM** — la regla pura vive en [Maintenance] y se testea en
 * `MaintenanceTest` (precedente: `TripWatcher`/`RangeWatcher`).
 *
 * - **Con BLE**: cada lectura vigente del odómetro rebajea la base ([Maintenance.reconcile],
 *   sin contar doble: los km del hueco GPS ya están dentro del odómetro de la moto).
 * - **Sin BLE**: se suman pasos GPS encima de la base (`rideFix`, T0.4), con el filtro puro
 *   ([Maintenance.gpsStepKm]: saltos, velocidades espurias, precisión mala).
 * - **Al conectar la moto** (`bleConnected` de false a true —también si al arrancar ya estaba
 *   conectada—): una línea de log si hay algo que decir; los elementos **debidos** llevan además
 *   voz ([RideAlerter], episodio `mantenimiento:<nombre>`, dicha una vez por sesión). Si nada
 *   está debido ni pronto, silencio: el aviso por conexión no debe ser ruido.
 */
object MaintenanceWatcher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false
    private var lastFix: Pair<Double, Double>? = null
    private var wasConnected = false

    /** Se llama al arrancar la app (después de [MaintenanceStore.init]). Idempotente: llamarlo
     *  dos veces no arranca dos watchers. */
    fun start(context: Context) {
        if (started) return
        started = true
        // La cabecera (`msg_id` 10) trae el odómetro crudo; cada lectura vigente rebajea la base.
        scope.launch {
            KoveState.bike.collect { bike ->
                if (bike.odometer > 0) {
                    MaintenanceStore.rebase(context, Telemetry.bikeKm(bike.odometer))
                }
            }
        }
        // Sin BLE, el GPS suma km encima de la base; con BLE el fix se olvida (la lectura manda).
        scope.launch {
            rideFix.collect { fix ->
                if (fix == null) return@collect
                if (KoveState.bleConnected.value) {
                    lastFix = null
                } else {
                    MaintenanceStore.addGpsKm(context, Maintenance.gpsStepKm(lastFix, fix))
                    lastFix = fix.lat to fix.lng
                }
            }
        }
        // El aviso de conexión: flanco de subida (y el arranque con la moto ya conectada).
        scope.launch {
            KoveState.bleConnected.collect { on ->
                if (on && !wasConnected) notifyOnConnect()
                wasConnected = on
            }
        }
    }

    /** El aviso al conectar: sólo dice algo si hay algo que decir (debidos → log + voz; pronto →
     *  sólo log; nada → silencio). Las palabras son las del rider (norma dura 5). */
    private fun notifyOnConnect() {
        val d = MaintenanceStore.data.value
        val odo = Maintenance.odoKm(
            KoveState.bleConnected.value, KoveState.bike.value.odometer, d.baseKm, d.gpsKm,
        )
        val due = d.items.filter { Maintenance.state(it, odo) == ItemState.DUE }
        val soon = d.items.filter { Maintenance.state(it, odo) == ItemState.DUE_SOON }
        if (due.isEmpty() && soon.isEmpty()) return
        val partDue =
            if (due.isNotEmpty()) "toca " + due.joinToString(", ") { it.name.lowercase() } else ""
        val partSoon =
            if (soon.isNotEmpty()) "pronto " + soon.joinToString(", ") { it.name.lowercase() } else ""
        val msg = listOf(partDue, partSoon).filter { it.isNotEmpty() }.joinToString("; ")
        KoveLog.add("mantenimiento", "al conectar la moto: $msg")
        due.forEach { RideAlerter.speak("Revisar ${it.name.lowercase()}", "mantenimiento:${it.name}") }
    }
}