package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.BikeInfo
import es.penlopjo.kovenav.core.Telemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **La carta de telemetría** (A35, la petición del rider del 2026-11-27): `Bat`, `Aut`, `Comb`, pegada al
 * **borde de abajo a la izquierda** del mapa y de la **panel pintado**, con la carta de ruta apilada encima, y
 * tres interruptores en el grupo nuevo de Ajustes (**Telemetría**). La regla vive en `core/Telemetry.kt`
 * (norma dura 3: las dos superficies pintan la misma regla), y esta prueba la fija.
 */
class TelemetryTest {

    @Test
    fun `the rows are Bat Aut Comb in the order the rider chose`() {
        assertEquals(listOf("Bat", "Aut", "Comb"), Telemetry.rows(setOf("battery", "range", "fuel")))
        assertEquals(listOf("Bat", "Comb"), Telemetry.rows(setOf("battery", "fuel")))
        assertEquals(listOf("Aut"), Telemetry.rows(setOf("range")))
        assertEquals(emptyList<String>(), Telemetry.rows(emptySet()))
    }

    @Test
    fun `the rows print the reading with no glyph`() {
        assertEquals("Bat 87 %", Telemetry.rowLine("Bat", Telemetry.pctLabel(87)))
        assertEquals("Aut 142 km", Telemetry.rowLine("Aut", Telemetry.rangeLabel(142.0)))
        assertEquals("Aut 8,5 km", Telemetry.rowLine("Aut", Telemetry.rangeLabel(8.5)))
        assertEquals("Comb 2,3 l", Telemetry.rowLine("Comb", Telemetry.fuelLabel(2.3)))
    }

    /** **La fila sin dato se pinta, no se oculta, y la unidad se queda** (la regla del rider del 2026-11-27):
     *  el valor que falta es `-`, así que la fila no cambia de sitio cuando el dato llega. */
    @Test
    fun `a row with no data prints the unit with a dash`() {
        assertEquals("Bat - %", Telemetry.rowLine("Bat", Telemetry.pctLabel(null)))
        assertEquals("Aut - km", Telemetry.rowLine("Aut", Telemetry.rangeLabel(null)))
        assertEquals("Comb - l", Telemetry.rowLine("Comb", Telemetry.fuelLabel(null)))
    }

    /** **El crash del 2026-11-27, fijado en la JVM**: la carta del teléfono pedía `values["Bat"]` a un mapa
     *  indexado por la bandera interna `battery`, y `getValue` reventó con `NoSuchElementException` en el
     *  `TelemetryCard`. Las lecturas van indexadas por **la palabra que el rider lee**, y cada fila que la carta
     *  pinta tiene su valor en la mesa. */
    @Test
    fun `the values are keyed by the word the rider reads`() {
        val values = Telemetry.valuesOf(87, BikeInfo(remainingOil = 2, endurance = 142))
        // La mesa es **todas** las filas (Todo T2.1: también los parciales, que la carta pinta sólo
        // si su bandera está encendida); quien filtra es `rows(flags)`.
        assertEquals(setOf("Bat", "Aut", "Comb", "Parcial A", "Parcial B", "Odo"), values.keys)
        assertEquals("87 %", values["Bat"])
        assertEquals("142 km", values["Aut"])
        assertEquals("2,0 l", values["Comb"])
        // Sin lectura de parcial, `- km` (la regla de NO_DATA).
        assertEquals("- km", values["Parcial A"])
        assertEquals("- km", values["Parcial B"])
        // Sin lectura de odómetro, el centinela -1 pinta `-` (la regla de odoLabel, Todo T2.4).
        assertEquals("-", values["Odo"])
        // Cada fila que la carta pinta tiene su valor, y la fila entera sale sin pedir la bandera interna.
        Telemetry.rows(setOf("battery", "range", "fuel")).forEach {
            assertEquals(it + " " + values.getValue(it), Telemetry.rowLine(it, values.getValue(it)))
        }
        assertEquals("Aut 142 km", Telemetry.rowLine("Aut", values.getValue("Aut")))
    }

    /** **La fuente de `Aut` y `Comb` es la cabecera, y la mesa es una** (la lectura del rider del 2026-11-27:
     *  `Aut` y `Comb` no salían). El parser de BLE escribe `KoveState.bike` (`msg_id` 10 `item` 3, `endurance` km
     *  y `remaining_oil` litros), y el **centinela de `BikeInfo` es -1** (el campo no ha llegado). La carta lee la
     *  mesa, y el -1 se traduce a `-` con la unidad. */
    @Test
    fun `the bike reading fills Aut and Comb, and the sentinel prints the dash`() {
        assertEquals(142.0, Telemetry.rangeOf(BikeInfo(endurance = 142)))
        assertEquals(2.0, Telemetry.fuelOf(BikeInfo(remainingOil = 2)))
        assertEquals(null, Telemetry.rangeOf(BikeInfo()))
        assertEquals(null, Telemetry.fuelOf(BikeInfo()))
        val values = Telemetry.valuesOf(null, BikeInfo())
        assertEquals("Aut - km", Telemetry.rowLine("Aut", values.getValue("Aut")))
        assertEquals("Comb - l", Telemetry.rowLine("Comb", values.getValue("Comb")))
        val bike = Telemetry.valuesOf(67, BikeInfo(remainingOil = 6, endurance = 160))
        assertEquals("Bat 67 %", Telemetry.rowLine("Bat", bike.getValue("Bat")))
        assertEquals("Aut 160 km", Telemetry.rowLine("Aut", bike.getValue("Aut")))
        assertEquals("Comb 6,0 l", Telemetry.rowLine("Comb", bike.getValue("Comb")))
    }

    @Test
    fun `the doors print the words the rider reads`() {
        // stateLine pinta **todas** las filas (Todo T2.1: los parciales también, apagados por defecto).
        assertEquals(
            "telemetría · Bat ON, Aut ON, Comb ON, Parcial A OFF, Parcial B OFF, Odo OFF",
            Telemetry.stateLine(setOf("battery", "range", "fuel")),
        )
        assertEquals(
            "telemetría · Bat ON, Aut OFF, Comb ON, Parcial A OFF, Parcial B OFF, Odo OFF",
            Telemetry.stateLine(setOf("battery", "fuel")),
        )
        assertEquals("pintado: telemetría · 3 fila(s)", Telemetry.paintLine(setOf("battery", "range", "fuel")))
        assertEquals("pintado: telemetría · 1 fila(s)", Telemetry.paintLine(setOf("battery")))
        assertTrue(Telemetry.paintLine(emptySet()).contains("0 fila(s)"))
        // La fila de presión paga una fila más cuando pinta (Todo T2.4).
        assertEquals(
            "pintado: telemetría · 4 fila(s)",
            Telemetry.paintLine(setOf("battery", "range", "fuel"), extra = 1),
        )
    }

    /** Todo T0.6: la unidad del odómetro y del viaje vive en **una sola función**
     *  ([Telemetry.bikeKm], factor inferido 0,1 — décimas de km). Los logs de `tmp/` midieron
     *  el cuadro: `total` avanza de 10 en 10 (cuantizado a 1 km) y `subtotal` muestra décimas
     *  (4395 = 439,5 km). Si el rider confirma que la unidad es otra, el factor cambia en un
     *  único sitio y esta prueba lo camina. */
    @Test
    fun `the odometer unit has a single door`() {
        // Los crudos de campo: total 4570 -> 457,0 km; subtotal 4395 -> 439,5 km.
        assertEquals(457.0, Telemetry.bikeKm(4570), 1e-9)
        assertEquals(439.5, Telemetry.bikeKm(4395), 1e-9)
        assertEquals(0.0, Telemetry.bikeKm(0), 1e-9)
        // La palabra que el rider lee, con la unidad y el centinela -1 como `-`. El decimal
        // sigue el locale del teléfono (la regla de `rangeLabel`/`fuelLabel`: en España `457,0`).
        assertEquals("457,0 km", Telemetry.odoLabel(4570))
        assertEquals("439,5 km", Telemetry.odoLabel(4395))
        assertEquals("-", Telemetry.odoLabel(-1))
    }

    /** **Los parciales A/B** (Todo T2.1): filas de la carta **apagadas por defecto** (no están en las
     *  banderas por defecto), con lectura en km y la regla de NO_DATA. Quien las enciende es Ajustes. */
    @Test
    fun `the partial rows are off by default and print km`() {
        // Apagadas por defecto: las banderas por defecto no las incluye, así que no se pintan.
        val defaultFlags = setOf("battery", "range", "fuel")
        assertEquals(listOf("Bat", "Aut", "Comb"), Telemetry.rows(defaultFlags))
        // Con la bandera encendida, la fila sale (y su valor, de TripMeter, se lo pasa la superficie).
        assertEquals(listOf("Parcial A"), Telemetry.rows(setOf("partialA")))
        assertEquals(listOf("Parcial A", "Parcial B"), Telemetry.rows(setOf("partialA", "partialB")))
        // La lectura: km con 1 decimal (locale español: coma) y `- km` sin dato.
        assertEquals("12,3 km", Telemetry.partialLabel(12.3))
        assertEquals("0,0 km", Telemetry.partialLabel(0.0))
        assertEquals("- km", Telemetry.partialLabel(null))
        // valuesOf con lectura de parcial: la fila tiene su valor (la mesa es de todas las filas).
        val values = Telemetry.valuesOf(87, BikeInfo(endurance = 142), partialA = 12.3, partialB = 0.0)
        assertEquals("12,3 km", values["Parcial A"])
        assertEquals("0,0 km", values["Parcial B"])
        // Y la fila entera, sin pedir la bandera interna.
        assertEquals("Parcial A 12,3 km", Telemetry.rowLine("Parcial A", values.getValue("Parcial A")))
    }

    /** **El odómetro** (Todo T2.4): fila `Odo` **apagada por defecto** (no está en las banderas por
     *  defecto de `KoveState.telemetryFlags`), conmutable desde Ajustes como los parciales. La
     *  lectura es la misma puerta de unidad que T0.6 fijó ([Telemetry.odoLabel]): el crudo `total`
     *  de la cabecera en la palabra que el rider lee. */
    @Test
    fun `the odometer row is off by default and prints the bike reading`() {
        // Apagada por defecto: las banderas por defecto no la incluyen.
        assertEquals(listOf("Bat", "Aut", "Comb"), Telemetry.rows(setOf("battery", "range", "fuel")))
        // Con la bandera encendida, la fila sale detrás de los parciales (el orden de ROWS).
        assertEquals(listOf("Odo"), Telemetry.rows(setOf("odo")))
        assertEquals(
            listOf("Bat", "Aut", "Comb", "Parcial A", "Parcial B", "Odo"),
            Telemetry.rows(setOf("battery", "range", "fuel", "partialA", "partialB", "odo")),
        )
        // La lectura: crudo 4570 -> `457,0 km` (la misma puerta que fijó T0.6).
        val values = Telemetry.valuesOf(87, BikeInfo(odometer = 4570))
        assertEquals("457,0 km", values["Odo"])
        assertEquals("Odo 457,0 km", Telemetry.rowLine("Odo", values.getValue("Odo")))
        // Sin lectura de odómetro, el centinela -1 pinta `-` (regla de odoLabel).
        assertEquals("-", Telemetry.valuesOf(null, BikeInfo()).getValue("Odo"))
    }

    /** **La presión de neumático** (Todo T2.4): la fila **solo existe si la cabecera reporta
     *  `> 0`**. Medido en campo (412 muestras): `tire_pressure` llega a 0, así que la carta no se
     *  ensucia con un `-` ni con un valor inventado. Sin unidad y sin alertas hasta conocerla. */
    @Test
    fun `the tire row only exists when the header reports pressure above zero`() {
        // El centinela -1 (la cabecera no ha mandado el campo) y el 0 medido en campo: sin fila.
        assertEquals(null, Telemetry.tireLine(BikeInfo()))
        assertEquals(null, Telemetry.tireLine(BikeInfo(tirePressure = 0)))
        // Cuando la cabecera reporte presión real, la fila sale con el número crudo.
        assertEquals("Presión 33", Telemetry.tireLine(BikeInfo(tirePressure = 33)))
        // No es una fila de banderas: no conmuta en Ajustes, la condiciona el dato.
        assertTrue(Telemetry.ROWS.none { it.first == "tire" })
    }
}
