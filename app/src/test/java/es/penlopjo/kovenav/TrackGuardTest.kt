package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.TrackGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Todo Fase D (D1): la regla pura del guarda de la ruta sin guía.
 *
 * La carretera del banco es un meridiano: de (41.00, -5.00) a (41.10, -5.00) por (41.05, -5.00),
 * rumbo 0 (norte). El rider a 0.015° de longitud al este está a ~1.26 km (a 41°N, 0.015° de
 * longitud son 0.015 · 111.32 · cos 41° km): suficientemente lejos para cruzar el kilómetro de
 * [TrackGuard.OFF_ROUTE_KM] y suficientemente cerca para que el test no dependa de una proyección
 * exacta.
 *
 * - **Fuera de ruta**: a más de 1 km de la línea (el mismo número que [es.penlopjo.kovenav.core.OsmGuide]);
 *   a 84 m, dentro. Sin dos puntos no hay línea: todo falso.
 * - **Dirección contraria**: sólo con velocidad ≥ 1.5 m/s y rumbo válido; 180° contra un rumbo 0
 *   es ir en contra; 90° (una curva cerrada) no; parado o sin rumbo (`-1`) no hay dirección.
 * - [TrackGuard.angleBetween]: la diferencia más corta cruza el norte sin costura (350↔10 son 20).
 *
 * El watcher (episodios, histéresis, voz, log) no se testea aquí: es cableado, como los de
 * autonomía y curvas; su puerta se ve en campo por sus líneas de log.
 */
class TrackGuardTest {

    private val road = listOf(41.00 to -5.00, 41.05 to -5.00, 41.10 to -5.00)

    @Test fun sin_dos_puntos_no_hay_linea_que_guardar() {
        val empty = TrackGuard.stateOf(emptyList(), 41.05, -5.00, 8f, 0f)
        assertFalse(empty.offRoute)
        assertFalse(empty.wrongWay)
        assertEquals(0.0, empty.offKm, 1e-9)
        val one = TrackGuard.stateOf(listOf(41.00 to -5.00), 41.05, -5.00, 8f, 180f)
        assertFalse("un punto no es una línea", one.offRoute)
        assertFalse(one.wrongWay)
    }

    @Test fun a_menos_de_un_km_de_la_linea_esta_dentro() {
        // 0.001° de longitud al este ≈ 84 m: dentro de la línea.
        val s = TrackGuard.stateOf(road, 41.05, -4.999, 8f, 0f)
        assertFalse("a 84 m el rider está en la ruta", s.offRoute)
        assertFalse(s.wrongWay)
    }

    @Test fun a_mas_de_un_km_de_la_linea_es_fuera_de_ruta() {
        // 0.015° de longitud al este ≈ 1.26 km: fuera.
        val s = TrackGuard.stateOf(road, 41.05, -4.985, 8f, 0f)
        assertTrue("a 1.26 km el rider no está en la ruta", s.offRoute)
        assertTrue("lo lejos que está se lo lleva el watcher para el log", s.offKm > 1.0)
    }

    @Test fun parado_no_tiene_direccion_que_juzgar() {
        // En la línea, rumbo 180 (contra la carretera) pero parado: sólo vale lo lejos que está.
        val s = TrackGuard.stateOf(road, 41.05, -5.00, 0.0f, 180f)
        assertFalse(s.offRoute)
        assertFalse("parado no se juzga la dirección", s.wrongWay)
    }

    @Test fun sin_rumbo_valido_no_hay_direccion() {
        // `bearingDeg = -1` es el rumbo que deja `carriedBearing` sin dato: no se inventa uno.
        val s = TrackGuard.stateOf(road, 41.05, -5.00, 8f, -1f)
        assertFalse(s.offRoute)
        assertFalse("sin rumbo no hay dirección contraria", s.wrongWay)
    }

    @Test fun ir_en_contra_de_la_linea_es_direccion_contraria() {
        val s = TrackGuard.stateOf(road, 41.05, -5.00, 8f, 180f)
        assertTrue("rumbo 180 sobre una carretera de rumbo 0", s.wrongWay)
        assertFalse("en la línea, no fuera de ruta", s.offRoute)
    }

    @Test fun una_curva_cerrada_no_es_direccion_contraria() {
        // 90° de diferencia (un cruce o una curva en L): no es ir en contra.
        val east = TrackGuard.stateOf(road, 41.05, -5.00, 8f, 90f)
        assertFalse(east.wrongWay)
        val west = TrackGuard.stateOf(road, 41.05, -5.00, 8f, 270f)
        assertFalse("270° sobre rumbo 0 son 90° de diferencia", west.wrongWay)
    }

    @Test fun el_limite_exacto_de_120_grados_no_avisa() {
        // 119° dentro, 121° fuera: el aviso empieza pasada la curva, no en el cruce.
        val inside = TrackGuard.stateOf(road, 41.05, -5.00, 8f, 119f)
        assertFalse(inside.wrongWay)
        val outside = TrackGuard.stateOf(road, 41.05, -5.00, 8f, 121f)
        assertTrue(outside.wrongWay)
    }

    @Test fun fuera_de_ruta_y_en_contra_a_la_vez() {
        // 1.26 km al este y rumbo 180: los dos avisos a la vez, cada uno con su episodio.
        val s = TrackGuard.stateOf(road, 41.05, -4.985, 8f, 180f)
        assertTrue(s.offRoute)
        assertTrue(s.wrongWay)
    }

    @Test fun la_diferencia_angular_cruza_el_norte_sin_costura() {
        assertEquals(20.0, TrackGuard.angleBetween(350.0, 10.0), 1e-9)
        assertEquals(20.0, TrackGuard.angleBetween(10.0, 350.0), 1e-9)
        assertEquals(0.0, TrackGuard.angleBetween(90.0, 90.0), 1e-9)
        assertEquals(180.0, TrackGuard.angleBetween(0.0, 180.0), 1e-9)
        assertEquals(90.0, TrackGuard.angleBetween(90.0, 0.0), 1e-9)
    }
}