package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.GpxKml
import es.penlopjo.kovenav.core.RouteRepair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Todo Fase D, D4 — la reparación de rutas GPX en código **puro** (norma de `GpxKml`: el XML se
 * prueba en Android, la reparación se prueba aquí). Los puntos se construyen sobre un meridiano:
 * un grado de latitud son [DEG_M] metros con el radio de [es.penlopjo.kovenav.core.Geo], así que
 * los pasos se dan en metros y la distancia del test es la que el rider leería en la carta.
 */
class RouteRepairTest {

    private companion object {
        val DEG_M = Math.PI * 6_371_000.0 / 180.0

        /** Puntos sobre el meridiano 0, a [stepM] metros uno de otro, desde la latitud [lat0]. */
        fun line(n: Int, lat0: Double = 40.0, stepM: Double = 100.0): List<GpxKml.Point> =
            (0 until n).map { GpxKml.Point(lat0 + it * stepM / DEG_M, 0.0, "") }
    }

    @Test
    fun unaLineaLimpiaNoSeToca() {
        val pts = line(5, stepM = 111.0)
        val r = RouteRepair.repair(pts)
        assertEquals(1, r.segments)
        assertEquals(0, r.dropped)
        assertEquals(0, r.dups)
        assertFalse(r.reordered)
        assertFalse(r.structural)
        assertEquals(pts, r.points)
    }

    @Test
    fun rteMasTrkSeQuedaElTrk() {
        // 10 puntos de ruta (~1 km) + un hueco de 5 km + 50 puntos de track (~11 km): el
        // fichero típico de un editor que deja la ruta vieja encima del track grabado.
        val rte = line(10, lat0 = 40.0, stepM = 111.0)
        val trk = line(50, lat0 = 40.1, stepM = 222.0)
        val r = RouteRepair.repair(rte + trk)
        assertEquals(2, r.segments)
        assertEquals(50, r.points.size)
        assertEquals(10, r.dropped)
        assertTrue(r.structural)
        assertEquals(trk, r.points)
    }

    @Test
    fun duplicadosDentroDelSegmentoNoCambianLaForma() {
        // Pares a ~1 m (ruido del GPS): se tiran, pero la forma no cambia y el cableado no
        // se activa (`routeOf` ya deduplica las coordenadas exactas).
        val d = 1.0 / DEG_M
        val pts = listOf(
            GpxKml.Point(40.0, 0.0, ""), GpxKml.Point(40.0 + d, 0.0, ""),
            GpxKml.Point(40.002, 0.0, ""), GpxKml.Point(40.002 + d, 0.0, ""),
            GpxKml.Point(40.004, 0.0, ""), GpxKml.Point(40.004 + d, 0.0, ""),
            GpxKml.Point(40.006, 0.0, ""),
        )
        val r = RouteRepair.repair(pts)
        assertEquals(3, r.dups)
        assertEquals(4, r.points.size)
        assertFalse(r.structural)
        assertEquals(listOf(40.0, 40.002, 40.004, 40.006), r.points.map { it.lat })
    }

    @Test
    fun zigzagSeEndereza() {
        // Puntos colineales a 0, 1.5, 0.3, 1.2 y 0.6 km en ese orden: el camino (4.2 km) es
        // siete veces la recta (0.6 km) — fuera de orden, y todos los pasos quedan por debajo
        // de JUMP_M para que la lista no se corte en segmentos. La cadena codiciosa los
        // recompone en 1.5 km.
        val km = 1000.0 / DEG_M
        val pos = listOf(0.0, 1.5, 0.3, 1.2, 0.6)
        val pts = pos.mapIndexed { i, v -> GpxKml.Point(40.0 + v * km, 0.0, "p$i") }
        val r = RouteRepair.repair(pts)
        assertTrue(r.reordered)
        assertTrue(r.structural)
        assertEquals(5, r.points.size)
        // La línea recompuesta es la cadena por el vecino más cercano desde el primer punto.
        assertEquals(listOf("p0", "p2", "p4", "p3", "p1"), r.points.map { it.name })
    }

    @Test
    fun bucleCerradoNoEsZigzag() {
        // Un lazo de 20 puntos que vuelve al principio: camino largo y recta ~0 no son zigzag
        // (reordenar un bucle lo rompe).
        val r0 = 0.01
        val pts = (0..20).map { i ->
            val t = 2 * Math.PI * (i % 20) / 20.0
            GpxKml.Point(40.0 + r0 * Math.cos(t), r0 * Math.sin(t), "")
        }
        val r = RouteRepair.repair(pts)
        assertEquals(1, r.segments)
        assertFalse(r.reordered)
        assertFalse(r.structural)
        assertEquals(pts, r.points)
    }

    @Test
    fun elHuecoCortaSegmentos() {
        val a = line(3, lat0 = 40.0, stepM = 100.0)
        val b = line(3, lat0 = 40.05, stepM = 100.0) // 5.5 km más arriba: hueco > JUMP_M
        assertEquals(2, RouteRepair.segments(a + b).size)
        // 1.5 km: un paso largo de ruta planificada, no un hueco.
        val c = line(2, lat0 = 40.0, stepM = 100.0)
        val d = line(2, lat0 = 40.0 + 1500.0 / DEG_M, stepM = 100.0)
        assertEquals(1, RouteRepair.segments(c + d).size)
    }

    @Test
    fun elDuplicadoSeTiraYElCercanoNo() {
        val d49 = 4.9 / DEG_M
        val d100 = 100.0 / DEG_M
        // Los dos grupos quedan a 1.1 km (por debajo de JUMP_M): un único segmento con un
        // duplicado de 4.9 m y un punto a 100 m que no lo es.
        val r = RouteRepair.repair(
            listOf(
                GpxKml.Point(40.0, 0.0, ""), GpxKml.Point(40.0 + d49, 0.0, ""),
                GpxKml.Point(40.01, 0.0, ""), GpxKml.Point(40.01 + d100, 0.0, ""),
            ),
        )
        assertEquals(1, r.dups)
        // El punto a 100 m no es duplicado: se queda con los otros dos.
        assertEquals(listOf(40.0, 40.01, 40.01 + d100), r.points.map { it.lat })
    }

    @Test
    fun laListaVaciaVuelveIgual() {
        val r = RouteRepair.repair(emptyList())
        assertEquals(0, r.segments)
        assertFalse(r.structural)
        assertEquals(emptyList<GpxKml.Point>(), r.points)
        assertEquals("ruta reparada: 0 punto(s)", r.line())
    }

    @Test
    fun unPuntoNoSeRepara() {
        val pts = listOf(GpxKml.Point(40.0, 0.0, "A"))
        val r = RouteRepair.repair(pts)
        assertEquals(1, r.segments)
        assertEquals(pts, r.points)
        assertFalse(r.structural)
    }

    @Test
    fun porEncimaDelTopeNoSeReordena() {
        // 2500 puntos alternando a 111 m: zigzag de libro, pero por encima de MAX_REORDER la
        // cadena codiciosa no corre (un fichero así no es una ruta que enderezar).
        val d = 111.0 / DEG_M
        val pts = (0 until 2500).map { GpxKml.Point(40.0 + (it % 2) * d, 0.0, "") }
        val r = RouteRepair.repair(pts)
        assertFalse(r.reordered)
        assertEquals(2500, r.points.size)
    }

    @Test
    fun laLineaDelLogNombraLoQueCambio() {
        val rte = line(10, lat0 = 40.0, stepM = 111.0)
        val trk = line(50, lat0 = 40.1, stepM = 222.0)
        val r = RouteRepair.repair(rte + trk)
        val line = r.line()
        assertTrue(line, line.contains("ruta reparada"))
        assertTrue(line, line.contains("segmento"))
        assertTrue(line, line.contains("descartados 10"))
        assertTrue(line, line.contains("50 punto(s)"))
        val km = "%.1f".format(RouteRepair.pathLengthM(trk) / 1000.0)
        assertTrue(line, line.contains(km))
    }

    @Test
    fun unaRutaPlanificadaRteNoSeCortaPorKilometros() {
        // El campo 2026-12-28: una `<rte>` de 7 paradas separadas a kilómetros (la carta del
        // rider) llegó a RouteRepair con la regla vieja y quedó en 1 parada. Con el elemento
        // RTE la distancia entre paradas es el diseño, no un hueco.
        val km = 1000.0 / DEG_M
        val lats = listOf(0.0, 4.2, 5.5, 3.0, 8.0, 12.0, 0.0)
        val pts = lats.mapIndexed { i, v -> GpxKml.Point(40.0 + v * km, -4.7, "p$i") }
        val kinds = List(pts.size) { GpxKml.Kind.RTE }
        val r = RouteRepair.repair(pts, kinds)
        assertEquals(1, r.segments)
        assertEquals(0, r.dropped)
        assertFalse(r.structural)
        assertEquals(pts, r.points)
    }

    @Test
    fun laFronteraDeElementoCortaAunqueLosPasosSeanCercanos() {
        // rte y trk pegados (222 m entre el último rtept y el primer trkpt): la frontera manda.
        val d = 100.0 / DEG_M
        val rte = line(3, lat0 = 40.0, stepM = 100.0)
        val trk = line(3, lat0 = 40.0 + 222.0 / DEG_M, stepM = 100.0)
        val kinds = List(3) { GpxKml.Kind.RTE } + List(3) { GpxKml.Kind.TRK }
        assertEquals(2, RouteRepair.segments(rte + trk, kinds).size)
    }

    @Test
    fun elHuecoCortaDentroDelTrkYDentroDelRteNo() {
        val a = listOf(GpxKml.Point(40.0, 0.0, ""), GpxKml.Point(40.0 + 10_000.0 / DEG_M, 0.0, ""))
        assertEquals(
            2, RouteRepair.segments(a, List(2) { GpxKml.Kind.TRK }).size,
        )
        assertEquals(
            1, RouteRepair.segments(a, List(2) { GpxKml.Kind.RTE }).size,
        )
    }

    @Test
    fun elRteDesordenadoConDuplicadosSeEndereza() {
        // Zigzag con coordenada repetida en el medio (la firma del fichero desordenado; un
        // duplicado al final cerraría el lazo y `isZigzag` lo descartaría): se recompone.
        val km = 1000.0 / DEG_M
        val pos = listOf(0.0, 1.5, 0.3, 0.0, 1.2, 0.6)
        val pts = pos.mapIndexed { i, v -> GpxKml.Point(40.0 + v * km, 0.0, "p$i") }
        val r = RouteRepair.repair(pts, List(pts.size) { GpxKml.Kind.RTE })
        assertTrue(r.reordered)
        assertTrue(r.structural)
    }

    @Test
    fun elRtePlanificadoEnOrdenNoSeReordenaAunqueZigzaggee() {
        // Zigzag sin duplicado y elemento RTE: el orden es el diseño del rider (una ruta con
        // vuelta larga no se recompone por el vecino más cercano).
        val km = 1000.0 / DEG_M
        val pos = listOf(0.0, 1.5, 0.3, 1.2, 0.6)
        val pts = pos.mapIndexed { i, v -> GpxKml.Point(40.0 + v * km, 0.0, "p$i") }
        val r = RouteRepair.repair(pts, List(pts.size) { GpxKml.Kind.RTE })
        assertFalse(r.reordered)
        assertEquals(pts, r.points)
    }
}