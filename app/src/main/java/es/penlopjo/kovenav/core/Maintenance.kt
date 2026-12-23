package es.penlopjo.kovenav.core

import org.json.JSONArray
import org.json.JSONObject

/**
 * Mantenimiento (Todo T2.7): la regla **pura** de los elementos (cadena, aceite, neumáticos…),
 * su progreso, el «hecho hoy», la reconciliación del odómetro cuando vuelve el BLE y el paso GPS
 * de respaldo. El pegamento Android (el store en fichero, el watcher que suma los km GPS y el
 * aviso al conectar la moto) vive en `MaintenanceStore`/`MaintenanceWatcher` y **no se testea en
 * JVM** (precedente: `TripWatcher`/`RangeWatcher`); esto sí, como [RouteLibrary] y [Telemetry].
 *
 * Dos reglas del roadmap que viven aquí y no en un layout (norma dura 3):
 *
 * 1. **No inventar los intervalos del fabricante**: los elementos por defecto ([DEFAULTS]) nacen
 *    con `intervalKm = 0` («sin ajustar»); el rider pone los reales y el progreso sólo se pinta
 *    con el intervalo ajustado ([progress] devuelve `null` sin él).
 * 2. **Reconciliar sin contar doble**: `BikeInfo` se pierde al morir el proceso, así que la base
 *    del odómetro se persiste. Sin BLE, el watcher suma km GPS encima de la base; al volver el
 *    BLE (o con cada lectura vigente), [reconcile] pone la base al odómetro de la moto y el
 *    acumulador GPS a 0 — los km del hueco ya están dentro del odómetro de la moto, y sumarlos
 *    otra vez sería contar doble.
 *
 * Los umbrales (80 % de «pronto», los filtros del paso GPS) se ajustan en campo ([campo]).
 */

/** Un elemento de mantenimiento: nombre, intervalo en km y último hecho (km de odómetro y día). */
data class Item(
    val name: String,
    val intervalKm: Double,
    val lastDoneKm: Double,
    val lastDoneDay: String,
)

/** Estado de un elemento según el odómetro actual. */
enum class ItemState { UNKNOWN, OK, DUE_SOON, DUE }

/** Lo que se persiste en el fichero: los elementos y los dos contadores del odómetro. */
data class StoreData(
    val items: List<Item>,
    val baseKm: Double,
    val gpsKm: Double,
)

object Maintenance {

    /** Fracción del intervalo a partir de la cual el elemento avisa de «pronto» ([campo]). */
    const val DUE_SOON_FRACTION = 0.8

    /** Filtros del paso GPS de respaldo (sin BLE); se ajustan en campo ([campo]). Un paso de más
     *  de [MAX_STEP_KM] km entre dos fixes es un salto de GPS, no un km recorrido. */
    const val MAX_STEP_KM = 0.5
    const val MAX_SPEED_MPS = 55f
    const val MAX_ACCURACY_M = 50f

    /** Elementos por defecto: **sin intervalos inventados** (0 = «sin ajustar»). Los nombres, en
     *  español: los lee el rider en la pantalla. */
    val DEFAULTS: List<Item> = listOf(
        Item("Cadena", 0.0, 0.0, ""),
        Item("Aceite", 0.0, 0.0, ""),
        Item("Neumáticos", 0.0, 0.0, ""),
    )

    /** km recorridos desde el último hecho; nunca negativos (el odómetro puede ir hacia atrás si
     *  la moto cambia de cuadro, y un negativo espurio no debe pintarse como progreso). */
    fun sinceLastDone(item: Item, odoKm: Double): Double =
        (odoKm - item.lastDoneKm).coerceAtLeast(0.0)

    /** Progreso 0..1 del intervalo; `null` si el intervalo no está ajustado (0): sin intervalo
     *  real del fabricante no hay progreso que pintar. */
    fun progress(item: Item, odoKm: Double): Double? {
        if (item.intervalKm <= 0.0) return null
        return (sinceLastDone(item, odoKm) / item.intervalKm).coerceAtMost(1.0)
    }

    /** Estado del elemento: sin intervalo = `UNKNOWN`; ≥ 100 % = `DUE`; ≥ 80 % = `DUE_SOON`;
     *  el resto `OK`. */
    fun state(item: Item, odoKm: Double): ItemState {
        val p = progress(item, odoKm) ?: return ItemState.UNKNOWN
        return when {
            p >= 1.0 -> ItemState.DUE
            p >= DUE_SOON_FRACTION -> ItemState.DUE_SOON
            else -> ItemState.OK
        }
    }

    /** «Hecho hoy»: el elemento pasa a-hecho con el odómetro de ahora y el día de hoy
     *  (`yyyy-MM-dd`, lo pasa el watcher con `LocalDate`). */
    fun markDone(items: List<Item>, name: String, odoKm: Double, day: String): List<Item> =
        items.map { if (it.name == name) it.copy(lastDoneKm = odoKm, lastDoneDay = day) else it }

    /** Editar el intervalo (km) de un elemento; un valor negativo deja el intervalo «sin
     *  ajustar» (0), nunca un intervalo espurio. */
    fun setInterval(items: List<Item>, name: String, km: Double): List<Item> =
        items.map { if (it.name == name) it.copy(intervalKm = km.coerceAtLeast(0.0)) else it }

    /** Añadir un elemento propio (nombre nuevo); si ya existe, la lista no cambia. */
    fun addItem(items: List<Item>, name: String): List<Item> =
        if (items.any { it.name == name }) items else items + Item(name, 0.0, 0.0, "")

    /** Reconciliar al volver el BLE: la base pasa al odómetro de la moto y el acumulador GPS a 0.
     *  Los km que el GPS sumó durante el hueco ya están dentro del odómetro de la moto —
     *  **no se cuentan doble** (Todo T2.7). */
    fun reconcile(baseKm: Double, gpsKm: Double, bleKm: Double): Pair<Double, Double> =
        bleKm to 0.0

    /** El odómetro efectivo para el progreso: con BLE y lectura vigente, la lectura en vivo; si
     *  no, la base persistida más los km GPS del hueco. */
    fun odoKm(bleConnected: Boolean, bleOdoRaw: Int, baseKm: Double, gpsKm: Double): Double =
        if (bleConnected && bleOdoRaw > 0) Telemetry.bikeKm(bleOdoRaw) else baseKm + gpsKm

    /** El paso GPS de respaldo entre el fix anterior y [fix]: 0.0 si no hay fix previo, el fix es
     *  un salto, va a una velocidad espuria o su precisión es mala. */
    fun gpsStepKm(prev: Pair<Double, Double>?, fix: RideFix): Double {
        val p = prev ?: return 0.0
        if (fix.speedMps > MAX_SPEED_MPS) return 0.0
        if (fix.accuracyM > MAX_ACCURACY_M) return 0.0
        val d = RoadPois.km(p, fix.lat to fix.lng)
        return if (d > MAX_STEP_KM) 0.0 else d
    }

    /** Serializa el store a JSON (org.json, la misma librería que el resto del store; sólo se
     *  testea el ida y vuelta, como [RouteLibrary]). */
    fun encode(data: StoreData): String {
        val arr = JSONArray()
        data.items.forEach {
            arr.put(
                JSONObject()
                    .put("name", it.name)
                    .put("intervalKm", it.intervalKm)
                    .put("lastDoneKm", it.lastDoneKm)
                    .put("lastDoneDay", it.lastDoneDay),
            )
        }
        return JSONObject()
            .put("items", arr)
            .put("baseKm", data.baseKm)
            .put("gpsKm", data.gpsKm)
            .toString()
    }

    /** Desserializa el store; un fichero ausente o corrupto deja los elementos por defecto y los
     *  contadores a 0 (la línea de log del store lo dice, como el de la biblioteca). */
    fun decode(text: String?): StoreData {
        val root = text?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: return StoreData(DEFAULTS, 0.0, 0.0)
        val items = mutableListOf<Item>()
        val arr = root.optJSONArray("items") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            items += Item(
                o.optString("name"),
                o.optDouble("intervalKm", 0.0),
                o.optDouble("lastDoneKm", 0.0),
                o.optString("lastDoneDay"),
            )
        }
        return StoreData(
            items.ifEmpty { DEFAULTS },
            root.optDouble("baseKm", 0.0),
            root.optDouble("gpsKm", 0.0),
        )
    }
}