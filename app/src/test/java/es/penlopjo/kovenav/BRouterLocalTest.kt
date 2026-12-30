package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.BRouterLocal
import es.penlopjo.kovenav.core.OsmSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Paso de la línea sintética: ~33 m en longitud, ~44 m en latitud. */
private const val S = 0.0004

/** Las reglas del motor local (Todo T4.4 L3b): conversión E6 con offset, corte de maniobras y
 *  plan sintetizado. El motor en sí no se prueba en JVM (necesita rd5), pero todo lo que se
 *  decide sobre su respuesta sí. */
class BRouterLocalTest {

    @Test
    fun `la lista de paradas se escribe como lon comma lat separadas por punto y coma`() {
        val s = BRouterLocal.waypointString(listOf(41.7066036 to -4.7637721, 41.5759433 to -4.4746989))
        assertEquals("-4.7637721,41.7066036;-4.4746989,41.5759433", s)
    }

    @Test
    fun `el E6 con offset de BRouter se convierte a grados`() {
        // wp0 medido en el Redmi: ilat 131706604, ilon 175236228 = 41.706604, -4.763772
        val (la, lo) = BRouterLocal.e6ToDeg(131706604, 175236228)
        assertEquals(41.706604, la, 1e-6)
        assertEquals(-4.763772, lo, 1e-6)
    }

    /** Línea de 6 tramos al este y 5 al norte: la esquina es el índice 5, sin punto duplicado. */
    private fun lineaConEsquina(): List<Pair<Double, Double>> =
        (0..5).map { 41.6 to -4.7 + it * S } + (0..4).map { 41.6 + (it + 1) * S to -4.7 + 5 * S }

    @Test
    fun `la esquina de una linea sintetica es la unica maniobra`() {
        val idx = BRouterLocal.maneuverIndices(lineaConEsquina())
        assertEquals(listOf(5), idx)
    }

    @Test
    fun `una linea recta no tiene maniobras`() {
        val pts = (0..20).map { 41.6 + it * 0.0004 to -4.7 }
        assertEquals(emptyList<Int>(), BRouterLocal.maneuverIndices(pts))
    }

    /** 4 tramos al este, 4 al norte, 4 al este: las esquinas son los índices 3 y 7. */
    private fun lineaConDosEsquinas(): List<Pair<Double, Double>> =
        (0..3).map { 41.6 to -4.7 + it * S } +
            (0..3).map { 41.6 + (it + 1) * S to -4.7 + 3 * S } +
            (0..3).map { 41.6 + 4 * S to -4.7 + 3 * S + (it + 1) * S }

    @Test
    fun `dos vueltas separadas mas del hueco minimo son dos maniobras`() {
        assertEquals(listOf(3, 7), BRouterLocal.maneuverIndices(lineaConDosEsquinas()))
    }

    @Test
    fun `la primera vuelta mas cerca que el hueco se traga y la segunda queda`() {
        // El hueco se mide desde el ancla: con 170 m se come la primera esquina (el disparo
        // llega a 166 m, antes de la geometría) y deja la segunda, que abre a 204 m.
        assertEquals(listOf(7), BRouterLocal.maneuverIndices(lineaConDosEsquinas(), minGapM = 170.0))
    }

    @Test
    fun `el giro de la esquina synthetic es a la izquierda`() {
        val pts = lineaConEsquina()
        assertEquals("left", BRouterLocal.modifierAt(pts, 5))
    }

    @Test
    fun `el plan sintetizado tiene depart girar y llega con los totales de la linea`() {
        val line = lineaConDosEsquinas()
        val plan = BRouterLocal.planOf(line)
        assertNotNull(plan)
        assertEquals(3, plan!!.steps.size)
        assertEquals("depart", plan.steps[0].type)
        assertEquals("turn", plan.steps[1].type)
        assertEquals("arrive", plan.steps[2].type)
        assertEquals(line.size, plan.cum.size)
        assertTrue(plan.totalMeters > 0)
        assertTrue(plan.totalSeconds > 0)
        assertEquals(line, plan.pts)
    }

    @Test
    fun `el texto de la carta del plan sintetizado dice gira a la izquierda`() {
        val plan = BRouterLocal.planOf(lineaConDosEsquinas())!!
        assertEquals("Gira a la izquierda", OsmSteps.cardLine(plan.steps[1]))
    }

    @Test
    fun `la zona esta lista con rd5 perfil y lookups`() {
        val dir = createTempDir("brouter-zone")
        try {
            assertFalseReady(dir)
            File(dir, "W5_N40.rd5").writeText("x")
            assertFalseReady(dir)
            File(dir, "moto.brf").writeText("x")
            assertFalseReady(dir)
            File(dir, "lookups.dat").writeText("x")
            assertTrue(BRouterLocal.ready(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `sin directorio no hay zona`() {
        assertNull(BRouterLocal.profileIn(null))
        assertFalseReady(null)
    }

    private fun assertFalseReady(dir: File?) {
        org.junit.Assert.assertFalse(BRouterLocal.ready(dir))
    }
}