package es.penlopjo.kovenav.core

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Todo T2.1: **los parciales A/B en marcha**. [TripMeter] es la aritmética pura (testeable); aquí
 * está el pegamento Android que la alimenta y la persiste:
 *
 * - **La fuente es `bike.trip`** (la cabecera de la moto, en décimas de km): cada lectura de
 *   [KoveState.bike] entra en el medidor y publica los parciales en [kmA]/[kmB] — los mismos
 *   Flows que pintan la carta del teléfono y la TFT (norma dura 3: una mesa, dos superficies). El
 *   respaldo por GPS (`TripMeter.update` con `gpsStepKm`) entra cuando la cabecera no trae dato; la
 *   800X lo manda, así que la cabecera es la fuente de trabajo y el GPS es el respaldo.
 * - **Persiste**: [load] restaura los parciales guardados al arrancar (descartando la base, para no
 *   sumar un delta espurio por el hueco de la app cerrada), y [save] los guarda con tope de tiempo
 *   (no en cada lectura) y en cada reinicio.
 * - **Las puertas de reinicio** ([resetA]/[resetB]/[resetAll]) escriben **una línea** por reinicio
 *   (norma dura 5: una puerta sin línea no se puede comprobar en campo).
 *
 * Pegamento Android (lee [KoveState] y persiste en prefs): **no se testea en JVM**; la lógica pura
 * vive en [TripMeter] y sí se testea (precedente: `RangeWatcher`/`WeatherWatcher`).
 */
object TripWatcher {

    private const val KEY_KMA = "trip_partial_a"
    private const val KEY_KMB = "trip_partial_b"

    /** Tope del guardado en prefs: no en cada lectura de cabecera (va ~1 Hz), sino cada 30 s y en
     *  cada reinicio. Entre guardos, una muerte del proceso pierde como mucho media vuelta. */
    private const val SAVE_INTERVAL_MS = 30_000L

    private val meter = TripMeter()

    /** Los dos parciales en km: los pintan la carta del teléfono y la TFT (una mesa, norma dura 3). */
    val kmA = MutableStateFlow(0.0)
    val kmB = MutableStateFlow(0.0)

    private var scope: CoroutineScope? = null
    private var appContext: Context? = null
    private var lastSaveMs = 0L

    /** Restaura los parciales guardados (al arrancar, antes de [start]). Descarta la base del
     *  medidor: la próxima lectura de cabecera fija la base y no suma un delta espurio. */
    fun load(context: Context) {
        appContext = context.applicationContext
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        meter.restore(
            prefs.getFloat(KEY_KMA, 0f).toDouble(),
            prefs.getFloat(KEY_KMB, 0f).toDouble(),
        )
        kmA.value = meter.kmA
        kmB.value = meter.kmB
    }

    /** Empieza a alimentarse de la cabecera ([KoveState.bike]): cada lectura entra en el medidor y
     *  publica los parciales. Idempotente (llamarlo dos veces no duplica el colector). */
    fun start() {
        if (scope != null) return
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        scope!!.launch {
            KoveState.bike.collect { bike ->
                meter.update(bike.trip)
                kmA.value = meter.kmA
                kmB.value = meter.kmB
                maybeSave()
            }
        }
    }

    private fun maybeSave() {
        val now = System.currentTimeMillis()
        if (now - lastSaveMs < SAVE_INTERVAL_MS) return
        lastSaveMs = now
        save()
    }

    private fun save() {
        val ctx = appContext ?: return
        PreferenceManager.getDefaultSharedPreferences(ctx).edit {
            putFloat(KEY_KMA, meter.kmA.toFloat())
            putFloat(KEY_KMB, meter.kmB.toFloat())
        }
    }

    /** Reinicia el parcial A (B sigue corriendo). Una línea por reinicio (norma dura 5). */
    fun resetA() {
        meter.resetA()
        kmA.value = meter.kmA
        save()
        KoveLog.add("parciales", "parcial A a ${"%.1f".format(meter.kmA)} km")
    }

    /** Reinicia el parcial B (A sigue corriendo). */
    fun resetB() {
        meter.resetB()
        kmB.value = meter.kmB
        save()
        KoveLog.add("parciales", "parcial B a ${"%.1f".format(meter.kmB)} km")
    }

    /** Reinicia los dos parciales a la vez (la puerta de Ajustes los reinicia juntos). */
    fun resetAll() {
        meter.resetAll()
        kmA.value = meter.kmA
        kmB.value = meter.kmB
        save()
        KoveLog.add("parciales", "parciales A y B a 0,0 km")
    }
}