package es.penlopjo.kovenav.core

/**
 * **Telemetría** (la petición del rider del 2026-11-27): una carta nueva **pegada al borde de abajo a la
 * izquierda**, en el mapa del teléfono y en la **panel pintado** de la Kove, con filas parametrizables
 * desde un grupo nuevo de Ajustes (**Telemetría**): `Bat` (batería del teléfono), `Aut` (autonomía de la moto),
 * `Comb` (litros de combustible), `Parcial A`/`Parcial B` (Todo T2.1) y `Odo` (Todo T2.4). El panel es
 * **superficie de solo lectura**: no registra clave de anillo
 * (norma dura 2: una superficie, una puerta, una llave; una superficie de lectura no produce llave, como la
 * **línea de progreso**), y la **banda de abajo** lo mide (`MapBottomBand.SLOT_TELEMETRY`), porque la carta
 * cuelga del borde de abajo y la carta de ruta queda **apilada encima**.
 *
 * **La regla vive aquí, no en el layout** (norma dura 3): el teléfono y la **panel pintado** leen los mismos
 * Flows, y si la regla de qué filas se pintan viviera en un layout, la pantalla de la bici pondría dos cartas
 * en el mismo slot.
 *
 * **Fuentes de los datos** (medido en el código el 2026-11-27):
 * - `Bat`: Android la da sin permiso (`BatteryManager` + `ACTION_BATTERY_CHANGED`, sticky). `BatteryReader`
 *   la lee y la publica en `KoveState.batteryPct`.
 * - `Aut`, `Comb` y `Odo`: **la cabecera de la moto**, parseada por `BleClient.parseTelemetry`
 *   (`msg_id` 10: `item` 3 trae `endurance` y `remaining_oil`, `item` 2 trae `total` y `subtotal`).
 *   **Medido en campo** (412 muestras, `docs/tft-feed.md` § *telemetría*): `remaining_oil` llega a 0,
 *   así que `Comb` pinta lo que llega. Mientras la cabecera no mande un campo, la fila se pinta
 *   con `sin dato` (el centinela -1 de `BikeInfo`), no con un número presupuestado.
 */
object Telemetry {

    const val BATTERY = "battery"
    const val RANGE = "range"
    const val FUEL = "fuel"
    /** **Parciales A/B** (Todo T2.1): kilómetros recorridos desde el último reinicio de cada parcial,
     *  como los cuentakilómetros de viaje de la moto. **Apagadas por defecto** (no están en las
     *  banderas por defecto de `KoveState.telemetryFlags`): el rider las enciende en Ajustes si las
     *  quiere. Sus valores salen de `TripMeter` (core). */
    const val PARTIAL_A = "partialA"
    const val PARTIAL_B = "partialB"
    /** **Odómetro** (Todo T2.4): el crudo `total` de la cabecera (`msg_id` 10, `item` 2) en la
     *  palabra que el rider lee — la puerta de unidad es [odoLabel] (Todo T0.6). **Apagada por
     *  defecto** (no está en las banderas por defecto de `KoveState.telemetryFlags`): el rider la
     *  enciende en Ajustes si la quiere, igual que los parciales. */
    const val ODO = "odo"

    /** **El orden que el rider pidió** (2026-11-27): `Bat`, `Aut`, `Comb`, **sin glifos**. La palabra que lee
     *  la carta es la del rider, no el nombre interno de la fila. */
    val ROWS = listOf(
        BATTERY to "Bat",
        RANGE to "Aut",
        FUEL to "Comb",
        // Parciales A/B (Todo T2.1): apagadas por defecto (no están en las banderas por defecto),
        // pero conmutables desde Ajustes.
        PARTIAL_A to "Parcial A",
        PARTIAL_B to "Parcial B",
        // Odómetro (Todo T2.4): apagada por defecto, conmutable desde Ajustes.
        ODO to "Odo",
    )

    /** Las filas que se pintan, en el orden de [ROWS], según los interruptores de Ajustes. */
    fun rows(flags: Set<String>): List<String> = ROWS.filter { flags.contains(it.first) }.map { it.second }

    /** **La fila sin dato** (la regla del rider del 2026-11-27): el valor que falta es `-`, y la **unidad se
     *  queda**, así que la fila no cambia de sitio cuando el dato llega y la carta no se oculta. */
    const val NO_DATA = "-"

    /** La fila entera que pinta la superficie: `Bat 87 %`, `Aut - km`, `Comb - l`. */
    fun rowLine(label: String, value: String): String = "$label $value"

    /** **La mesa de la carta es `KoveState.bike`** (la lectura de la cabecera, `docs/tft-feed.md` § *la carta de
     *  telemetría pintada*): `endurance` son km de autonomía, `remaining_oil` son litros. **El -1 es el centinela
     *  de `BikeInfo`** (la cabecera no ha mandado el campo), y se traduce a `null` aquí, en la única puerta que
     *  convierte la lectura de la moto en la palabra que el rider lee. Antes había **dos fuentes para una fila**:
     *  el parser de BLE escribía `KoveState.bike`, y la carta leía `KoveState.bikeRangeKm` / `bikeFuelL`, dos Flows
     *  que nadie escribía nunca — por eso `Aut` y `Comb` salían `-` con la moto encendida. */
    fun rangeOf(bike: BikeInfo): Double? = if (bike.endurance < 0) null else bike.endurance.toDouble()

    fun fuelOf(bike: BikeInfo): Double? = if (bike.remainingOil < 0) null else bike.remainingOil.toDouble()

    /** **La unidad del odómetro y del viaje de la cabecera** (Todo T0.6): los crudos `total` y
     *  `subtotal` (msg_id 10, item 2) parecen ir en **décimas de km** — inferido, sin
     *  especificación: en los logs de `tmp/` el `total` avanza de 10 en 10 (4300 → 4310; el
     *  cuadro lo cuantiza a 1 km) y el `subtotal` muestra décimas (4395 = 439,5 km). **El
     *  rider lo confirma** comparando el odómetro del cuadro con la línea de Ajustes (Todo
     *  T0.6, campo); si la unidad resultara ser km, el factor es 1.0 y **este es el único
     *  sitio donde cambia**.
     *  El -1 de `BikeInfo` es el centinela de «la cabecera no ha mandado el campo»: [odoLabel]
     *  lo guarda antes de llamar, igual que [rangeLabel] y [fuelLabel]. */
    const val BIKE_KM_FACTOR = 0.1

    /** El crudo de la cabecera (`total`/`subtotal`) en km: la única puerta de su unidad. */
    fun bikeKm(raw: Int): Double = raw * BIKE_KM_FACTOR

    /** El odómetro o el viaje en la palabra que el rider lee: `457,0 km`; sin lectura `-`
     *  (la regla de [rangeLabel]: el valor que falta es `-`). */
    fun odoLabel(raw: Int): String = if (raw < 0) "-" else "${"%.1f".format(bikeKm(raw))} km"

    /** **Las lecturas indexadas por la palabra que el rider lee** (`Bat`, `Aut`, `Comb`), no por el nombre
     *  interno de la fila. **El crash del 2026-11-27** fue una carta del teléfono que pedía `values["Bat"]` a un
     *  mapa indexado por `battery`, y `getValue` de Kotlin reventó con `NoSuchElementException` (la letra es de
     *  la carta, la bandera es de Ajustes: **una mesa, y la mesa es la del rider**). La mesa vive en `core`
     *  (norma dura 3), y las dos superficies la leen. */
    fun valuesOf(
        battery: Int?,
        bike: BikeInfo,
        partialA: Double? = null,
        partialB: Double? = null,
    ): Map<String, String> =
        ROWS.associate { (flag, label) ->
            label to when (flag) {
                BATTERY -> pctLabel(battery)
                RANGE -> rangeLabel(rangeOf(bike))
                FUEL -> fuelLabel(fuelOf(bike))
                // **Ramas explícitas** (Todo T2.1): los parciales NO caen en el `else` (que es
                // combustible). Sin lectura, `- km` (la regla de NO_DATA). Los valores salen de
                // `TripMeter`, que la superficie pasa aquí (una mesa, dos superficies: norma dura 3).
                PARTIAL_A -> partialLabel(partialA)
                PARTIAL_B -> partialLabel(partialB)
                // Odómetro (Todo T2.4): el crudo `total` de la cabecera en km ([odoLabel], Todo
                // T0.6). Sin lectura, el centinela -1 pinta `-`.
                ODO -> odoLabel(bike.odometer)
                else -> fuelLabel(fuelOf(bike)) // defensivo: toda bandera conocida tiene rama
            }
        }

    /** La batería del teléfono: un entero 0..100, `87 %`; sin lectura `- %`. */
    fun pctLabel(pct: Int?): String = if (pct == null) "$NO_DATA %" else "$pct %"

    /** La autonomía de la moto: km con 1 decimal por debajo de 10, entero por encima (`142 km`, `8,5 km`);
     *  sin lectura `- km` (la fuente es A35, la caza de la telemetría de la cabecera). */
    fun rangeLabel(km: Double?): String = if (km == null) "$NO_DATA km"
        else if (km < 10.0) "${"%.1f".format(km)} km" else "${km.toInt()} km"

    /** Los litros: 1 decimal (`2,3 l`); sin lectura `- l` (la fuente es A35). */
    fun fuelLabel(litres: Double?): String = if (litres == null) "$NO_DATA l" else "${"%.1f".format(litres)} l"

    /** Los parciales A/B (Todo T2.1): km con 1 decimal (`12,3 km`); sin lectura `- km` (la regla de
     *  [rangeLabel]). Arrancan en `0,0 km` y la puerta de Ajustes los reinicia (`TripMeter.resetAll`). */
    fun partialLabel(km: Double?): String = if (km == null) "$NO_DATA km" else "${"%.1f".format(km)} km"

    /** **La presión de neumático** (Todo T2.4): la fila **solo existe si la cabecera reporta
     *  `> 0`**. Medido en campo (412 muestras, `docs/tft-feed.md` § *telemetría*): `tire_pressure`
     *  llega a 0 — la moto no reporta presión real hoy — así que la fila no ensucia la carta con un
     *  `-` ni con un valor inventado. **Sin unidad y sin alertas**: hasta saber qué significa el
     *  número (psi, bar o décimas de bar), pintar un aviso sería mentir. No es una fila de
     *  banderas: no se conmuta en Ajustes, la condiciona el dato. */
    const val TIRE_LABEL = "Presión"

    /** La fila de presión pintada (`Presión 33`), o `null` si la cabecera no reporta presión. */
    fun tireLine(bike: BikeInfo): String? =
        if (bike.tirePressure > 0) "$TIRE_LABEL ${bike.tirePressure}" else null

    /** La línea de Ajustes, en las palabras que el rider lee (norma dura 5: una puerta sin línea no se puede
     *  comprobar en campo). */
    fun stateLine(flags: Set<String>): String =
        "telemetría · " + ROWS.joinToString(", ") {
            "${it.second} ${if (flags.contains(it.first)) "ON" else "OFF"}"
        }

    /** La línea del pintado: cuántas filas paga la panel en este frame. `extra` es la fila de
     *  presión (Todo T2.4): no es una fila de banderas, pero cuando pinta paga una fila más. */
    fun paintLine(flags: Set<String>, extra: Int = 0): String =
        "pintado: telemetría · ${rows(flags).size + extra} fila(s)"
}
