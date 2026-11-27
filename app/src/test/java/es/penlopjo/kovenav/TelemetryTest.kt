package es.penlopjo.kovenav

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
        val values = Telemetry.valuesOf(87, null, 2.3)
        assertEquals(setOf("Bat", "Aut", "Comb"), values.keys)
        assertEquals("87 %", values["Bat"])
        assertEquals("- km", values["Aut"])
        assertEquals("2,3 l", values["Comb"])
        // Cada fila que la carta pinta tiene su valor, y la fila entera sale sin pedir la bandera interna.
        Telemetry.rows(setOf("battery", "range", "fuel")).forEach {
            assertEquals(it + " " + values.getValue(it), Telemetry.rowLine(it, values.getValue(it)))
        }
        assertEquals("Aut - km", Telemetry.rowLine("Aut", values.getValue("Aut")))
    }

    @Test
    fun `the doors print the words the rider reads`() {
        assertEquals(
            "telemetría · Bat ON, Aut ON, Comb ON",
            Telemetry.stateLine(setOf("battery", "range", "fuel")),
        )
        assertEquals(
            "telemetría · Bat ON, Aut OFF, Comb ON",
            Telemetry.stateLine(setOf("battery", "fuel")),
        )
        assertEquals("pintado: telemetría · 3 fila(s)", Telemetry.paintLine(setOf("battery", "range", "fuel")))
        assertEquals("pintado: telemetría · 1 fila(s)", Telemetry.paintLine(setOf("battery")))
        assertTrue(Telemetry.paintLine(emptySet()).contains("0 fila(s)"))
    }
}
