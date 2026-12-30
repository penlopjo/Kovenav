package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.MOVING_MPS
import es.penlopjo.kovenav.core.RideFix
import es.penlopjo.kovenav.core.carriedBearing
import es.penlopjo.kovenav.core.fallbackBearing
import es.penlopjo.kovenav.core.mapHeadingBearing
import es.penlopjo.kovenav.core.onRouteCourse
import es.penlopjo.kovenav.nav.RideUsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Todo T0.4: las reglas puras de la fuente común de posición.
 *
 * - [RideUsers]: el GPS corre mientras haya usuarios (**sin usuarios, no hay GPS**); el
 *   mismo owner dos veces es un solo usuario y soltar un owner que no está no cambia nada.
 * - [carriedBearing]: el rumbo vale solo con velocidad > [MOVING_MPS] m/s; **parado
 *   conserva el último** (un fix parado reporta la dirección del último movimiento, que es
 *   ruido para una flecha).
 *
 * `RideLocationSource.acquire`/`release` sí necesitan Android (Context + FusedLocation) y
 * se ven en campo por sus líneas de log (`posición: alta/baja de …`).
 */
class RideLocationSourceTest {

    @Test fun the_gps_runs_while_there_are_users() {
        val u = RideUsers()
        assertTrue("el primer usuario arranca el GPS", u.acquire("espejo"))
        assertEquals(1, u.count)
        assertFalse("el mismo owner dos veces es un solo usuario", u.acquire("espejo"))
        assertEquals(1, u.count)
        assertFalse("un segundo usuario no vuelve a arrancarlo", u.acquire("noche"))
        assertEquals(2, u.count)
    }

    @Test fun releasing_the_last_user_stops_the_gps() {
        val u = RideUsers()
        u.acquire("espejo")
        u.acquire("noche")
        assertFalse("soltar uno de dos no para el GPS", u.release("noche"))
        assertEquals(1, u.count)
        assertTrue("soltar el último para el GPS", u.release("espejo"))
        assertEquals(0, u.count)
        assertFalse("soltar un owner que no está no cambia nada", u.release("espejo"))
        assertEquals(0, u.count)
    }

    @Test fun a_new_user_after_the_gps_stopped_starts_it_again() {
        val u = RideUsers()
        u.acquire("espejo")
        u.release("espejo")
        assertTrue(u.acquire("sos"))
        assertEquals(1, u.count)
    }

    @Test fun release_every_drops_all_users_at_once() {
        // La puerta de cierre desde recientes suelta a todos: sin ella el proceso en caché
        // queda con sus peticiones de GPS y los watchers siguen anunciando (rider 2026-12-30).
        val u = RideUsers()
        u.acquire("curve")
        u.acquire("track")
        assertEquals(2, u.releaseEvery())
        assertEquals(0, u.count)
        assertEquals(0, u.releaseEvery())
    }

    @Test fun moving_fixes_carry_their_own_bearing() {
        // Por encima de 1,5 m/s el rumbo del fix vale.
        assertEquals(235f, carriedBearing(MOVING_MPS + 0.1f, 235f, -1f), 0f)
        assertEquals(90f, carriedBearing(20f, 90f, 235f), 0f)
    }

    @Test fun a_stopped_rider_keeps_the_last_bearing() {
        // Parado (velocidad <= 1,5 m/s): conserva el último rumbo válido.
        assertEquals(235f, carriedBearing(0f, 12f, 235f), 0f)
        assertEquals(235f, carriedBearing(MOVING_MPS, 12f, 235f), 0f)
        // Velocidad desconocida (-1): tampoco se fía del rumbo del fix.
        assertEquals(235f, carriedBearing(-1f, 12f, 235f), 0f)
    }

    @Test fun map_heading_is_heading_up_with_the_gps_bearing_guiding_or_not() {
        // Con guía (decisión del rider 2026-12-23): la cámara gira con el rumbo del fix.
        assertEquals(90f, mapHeadingBearing(true, RideFix(41.0, -4.0, 5f, 90f, 3f, 1L), 0f), 0f)
        // Sin destino pero con seguimiento (decisión del rider 2026-12-26, cancela la 5a): el
        // rumbo del GPS también gira la carta.
        assertEquals(90f, mapHeadingBearing(false, RideFix(41.0, -4.0, 5f, 90f, 3f, 1L), 90f), 0f)
        // Parado con guía: conserva el último rumbo válido (la regla de la flecha).
        assertEquals(235f, mapHeadingBearing(true, RideFix(41.0, -4.0, 0f, -1f, 3f, 1L), 235f), 0f)
        // Parado sin destino: también lo conserva, y el rumbo de la ruta no entra.
        assertEquals(235f, mapHeadingBearing(false, RideFix(41.0, -4.0, 0f, -1f, 3f, 1L), 235f, 90f), 0f)
        // Sin fix: conserva el último rumbo válido que lleva el estado (norte si aún no ha
        // girado), nunca −1: perder el GPS no volta la carta de golpe.
        assertEquals(235f, mapHeadingBearing(true, null, 235f), 0f)
        assertEquals(0f, mapHeadingBearing(true, null, 0f), 0f)
        assertEquals(235f, mapHeadingBearing(false, null, 235f), 0f)
    }

    @Test fun a_moving_fix_without_bearing_keeps_the_last_one() {
        // Se mueve pero el fix no trae rumbo (-1): conserva el último.
        assertEquals(235f, carriedBearing(10f, -1f, 235f), 0f)
        // Y sin último rumbo válido, queda -1 (aún no hay rumbo que conservar).
        assertEquals(-1f, carriedBearing(0f, -1f, -1f), 0f)
        assertEquals(-1f, carriedBearing(10f, -1f, -1f), 0f)
    }

    @Test fun a_walking_fix_with_bearing_turns_the_card() {
        // Medido 2026-12-23 en el banco: fix a 1,1 m/s con rumbo crudo 90 que MOVING_MPS (1,5)
        // descartaba; el heading-up con guía ya gira a paso de andar.
        assertEquals(90f, mapHeadingBearing(true, RideFix(41.0, -4.0, 1.1f, 90f, 3f, 1L), -1f), 0f)
        // Parado (no pasa de WALKING_MPS): no gira, conserva el último rumbo válido.
        assertEquals(235f, mapHeadingBearing(true, RideFix(41.0, -4.0, 0.5f, 90f, 3f, 1L), 235f), 0f)
        // Sin rumbo crudo y parado: conserva el último.
        assertEquals(235f, mapHeadingBearing(true, RideFix(41.0, -4.0, 0.0f, -1f, 3f, 1L), 235f), 0f)
    }

    @Test fun the_bearing_falls_back_to_the_segment_when_the_fix_has_none() {
        // Sin fix anterior no hay segmento que medir: -1 y manda la regla del proveedor.
        assertEquals(-1f, fallbackBearing(null, 41.0 to -4.0), 0f)
        // Parado con ruido del GPS (menos de 3 m): -1, para que el ruido no gire la carta.
        assertEquals(-1f, fallbackBearing(41.0 to -4.0, 41.00001 to -4.0), 0f)
        // Unos 100 m al norte: rumbo 0.
        assertEquals(0f, fallbackBearing(41.0 to -4.0, 41.0009 to -4.0), 1f)
        // Unos 76 m al este: rumbo 90.
        assertEquals(90f, fallbackBearing(41.0 to -4.0, 41.0 to -3.9991), 1f)
    }

    @Test fun the_route_course_turns_the_card_when_the_gps_has_no_bearing() {
        // Medido 2026-12-23 en el banco: escritorio con GPS parado (0,1 m/s, rumbo −1) y la
        // carta al norte siempre; con el rumbo de la ruta la carta gira sin fix de GPS.
        val route = listOf(41.0 to -4.0, 41.0 to -3.9, 41.1 to -3.9)
        // Sin punto ni con una sola punto no hay rumbo de ruta.
        assertEquals(null, onRouteCourse(route, null))
        assertEquals(null, onRouteCourse(listOf(41.0 to -4.0), 41.0 to -4.0))
        // Sobre el primer tramo (al este): 90.
        assertEquals(90f, onRouteCourse(route, 41.0 to -3.95)!!, 1f)
        // Sobre el segundo tramo (al norte): 0.
        assertEquals(0f, onRouteCourse(route, 41.05 to -3.9)!!, 1f)
        // Lejos de la ruta (banco: ruta de Madrid, punto de Valladolid): null, la proyección
        // clavada en un extremo no es el rumbo de la carretera del rider.
        assertEquals(null, onRouteCourse(route, 42.0 to -4.0))
        // El GPS manda cuando trae rumbo válido: 200 aunque la ruta mire a 90.
        assertEquals(200f, mapHeadingBearing(true, RideFix(41.0, -4.0, 10f, 200f, 3f, 1L), 0f, 90f), 0f)
        // Parado sin rumbo de GPS: gira la ruta (90).
        assertEquals(90f, mapHeadingBearing(true, RideFix(41.0, -4.0, 0f, -1f, 3f, 1L), 0f, 90f), 0f)
        // Sin ruta y sin rumbo: norte arriba, no −1.
        assertEquals(0f, mapHeadingBearing(true, RideFix(41.0, -4.0, 0f, -1f, 3f, 1L), 0f, null), 0f)
        // Fuera de guía el rumbo de la ruta no entra: conserva el último rumbo válido (235).
        assertEquals(235f, mapHeadingBearing(false, RideFix(41.0, -4.0, 0f, -1f, 3f, 1L), 235f, 90f), 0f)
    }
}