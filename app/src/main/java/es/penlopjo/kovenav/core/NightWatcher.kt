package es.penlopjo.kovenav.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

/**
 * Todo T1.5: el **valor efectivo** del modo noche. [KoveState.nightPreference] es el modo que
 * eligió el rider (`DÍA`/`NOCHE`/`AUTO`); este watcher lo deriva en [KoveState.nightMode], el valor
 * que pintan el mapa y la TFT (norma dura 3: una mesa, dos superficies, y **un solo escritor** del
 * valor efectivo — las puertas escriben el modo, nunca el valor).
 *
 * - `DÍA` → de día; `NOCHE` → de noche (deterministas, sin posición).
 * - `AUTO` → de noche cuando el sol está bajo el horizonte ([SunTimes.isDay]); **sin posición no
 *   cambia** (la regla del rider: sin GPS no se adivina el horario).
 *
 * Recalcula cuando cambian el modo o la posición, y **cada 60 s** en `AUTO` (el sol se mueve). En
 * `DÍA`/`NOCHE` el latido de 60 s es inocuo: escribe el mismo valor y el `StateFlow` lo deduplica.
 * Sólo escribe una línea de log cuando el valor efectivo **cambia** de verdad (norma dura 5).
 */
object NightWatcher {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var started = false

    /** El latido del sol en `AUTO`: cada 60 s se re-consulta si anochece/amanece. */
    private const val SUN_TICK_MS = 60_000L

    /** Se llama al arrancar la app. Idempotente: llamarlo dos veces no arranca dos watchers. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            // `merge` de los Flows que entran en el cálculo: el modo, la posición y un latido de
            // 60 s (para el sol en AUTO). El cálculo lee los valores corrientes (StateFlow).
            merge(
                KoveState.nightPreference,
                KoveState.position,
                flow<Unit> {
                    while (true) {
                        delay(SUN_TICK_MS)
                        emit(Unit)
                    }
                },
            ).collect { publish() }
        }
    }

    /** Deriva el valor efectivo del modo y lo publica; sólo loga cuando cambia de verdad. */
    private fun publish() {
        val pref = KoveState.nightPreference.value
        val night = when (pref) {
            NightPreference.DIA -> false
            NightPreference.NOCHE -> true
            NightPreference.AUTO -> {
                val pos = KoveState.position.value
                // Sin posición no se cambia: la regla del rider (sin GPS no se adivina el horario).
                if (pos == null) return
                effectiveNight(
                    NightPreference.AUTO,
                    SunTimes.isDay(pos.latitude, pos.longitude, System.currentTimeMillis()),
                )
            }
        }
        if (night != KoveState.nightMode.value) {
            KoveState.nightMode.value = night
            KoveLog.add(
                "noche",
                if (pref == NightPreference.AUTO) {
                    "modo auto: paleta ${if (night) "nocturna" else "diurna"} (el sol ${if (night) "está bajo el horizonte" else "está arriba"})"
                } else {
                    "paleta ${if (night) "nocturna" else "diurna"} (modo ${pref.name.lowercase()})"
                },
            )
        }
    }
}
