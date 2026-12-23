package es.penlopjo.kovenav.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Persistencia del mantenimiento (Todo T2.7): un único fichero
 * (`kovenav-maintenance.json`) con los elementos y los dos contadores del odómetro (la base
 * persistida y los km GPS sumados durante los huecos sin BLE). El mismo patrón que
 * [RouteLibraryStore]: la regla pura vive en [Maintenance] (`encode`/`decode`, testeada en
 * `MaintenanceTest`) y esto es el pegamento Android (fichero + [StateFlow]), **no testeado en
 * JVM**.
 *
 * Los contadores los escribe [MaintenanceWatcher] (rebaje con la lectura del BLE, pasos GPS sin
 * BLE): la escritura al fichero va **acotada** ([SAVE_INTERVAL_MS], el patrón de `TripWatcher`),
 * porque la cabecera llega a ~1 Hz; las acciones del rider ([markDone], [setInterval],
 * [addItem]) escriben al instante y dejan **una línea de log cada una** (norma dura 5).
 */
object MaintenanceStore {

    private const val FILE = "kovenav-maintenance.json"
    private const val SAVE_INTERVAL_MS = 60_000L

    private val _data = MutableStateFlow(StoreData(Maintenance.DEFAULTS, 0.0, 0.0))

    /** Lo que lee la pantalla: elementos y contadores. El odómetro efectivo se calcula con
     *  [Maintenance.odoKm] a partir de esto más el estado en vivo (BLE conectado y lectura). */
    val data: StateFlow<StoreData> = _data

    private var lastSaveMs = 0L

    /** Carga el fichero al arrancar la app (como [RouteLibraryStore.init]). Un fichero que no se
     *  puede leer o está corrupto deja los elementos por defecto **y lo dice el log**: el rider
     *  sabe que su historial no está, no que la app lo olvidó en silencio. */
    fun init(context: Context) {
        val file = File(context.filesDir, FILE)
        if (!file.exists()) return
        val text = runCatching { file.readText() }.getOrNull()
        if (text == null) {
            KoveLog.add(
                "mantenimiento",
                "no se pudo leer $FILE: el mantenimiento arranca con los elementos por defecto (el fichero no se toca)",
            )
            return
        }
        val loaded = Maintenance.decode(text)
        _data.value = loaded
        KoveLog.add("mantenimiento", "mantenimiento leído: ${loaded.items.size} elemento(s)")
    }

    // ------------------------------------------------------------------ contadores (watcher)

    /** Rebaje con el odómetro de la moto (cada lectura vigente): la base pasa a la lectura y el
     *  acumulador GPS a 0 ([Maintenance.reconcile], **sin contar doble**). Escritura acotada. */
    fun rebase(context: Context, bleKm: Double) {
        val d = _data.value
        val (base, gps) = Maintenance.reconcile(d.baseKm, d.gpsKm, bleKm)
        if (base == d.baseKm && gps == d.gpsKm) return
        _data.value = d.copy(baseKm = base, gpsKm = gps)
        save(context, force = false)
    }

    /** Suma un paso GPS durante un hueco sin BLE (el watcher filtra saltos, fantasmas y precisión
     *  mala con [Maintenance.gpsStepKm] antes de llegar aquí). Escritura acotada. */
    fun addGpsKm(context: Context, km: Double) {
        if (km <= 0.0) return
        val d = _data.value
        _data.value = d.copy(gpsKm = d.gpsKm + km)
        save(context, force = false)
    }

    // ------------------------------------------------------------------ acciones del rider

    /** «Hecho hoy»: el elemento pasa a-hecho con el odómetro de ahora y el día de hoy; escribe al
     *  instante y deja una línea (norma dura 5). */
    fun markDone(context: Context, name: String, odoKm: Double, day: String) {
        val d = _data.value
        _data.value = d.copy(items = Maintenance.markDone(d.items, name, odoKm, day))
        save(context, force = true)
        KoveLog.add("mantenimiento", "$name: hecho hoy a ${kmLabel(odoKm)}")
    }

    /** Edita el intervalo (km) del elemento; 0 lo deja «sin ajustar». */
    fun setInterval(context: Context, name: String, km: Double) {
        val d = _data.value
        _data.value = d.copy(items = Maintenance.setInterval(d.items, name, km))
        save(context, force = true)
        KoveLog.add("mantenimiento", "$name: intervalo ${kmLabel(km)}")
    }

    /** Añade un elemento propio (nombre nuevo; los duplicados no cambian nada). */
    fun addItem(context: Context, name: String) {
        val clean = name.trim()
        val d = _data.value
        if (clean.isEmpty() || d.items.any { it.name == clean }) return
        _data.value = d.copy(items = Maintenance.addItem(d.items, clean))
        save(context, force = true)
        KoveLog.add(
            "mantenimiento",
            "elemento «$clean» añadido (sin intervalo: ajústalo con el dato del fabricante)",
        )
    }

    private fun kmLabel(km: Double): String = "%.0f km".format(km)

    /** Escribe el fichero; los contadores van acotados ([SAVE_INTERVAL_MS]) y las acciones del
     *  rider, al instante. Un fallo de disco deja una línea y no rompe la marcha. */
    private fun save(context: Context, force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSaveMs < SAVE_INTERVAL_MS) return
        lastSaveMs = now
        runCatching { File(context.filesDir, FILE).writeText(Maintenance.encode(_data.value)) }
            .onFailure {
                KoveLog.add("mantenimiento", "no se pudo escribir $FILE: ${it.javaClass.simpleName}")
            }
    }
}