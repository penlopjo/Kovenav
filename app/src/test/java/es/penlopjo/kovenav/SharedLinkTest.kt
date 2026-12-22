package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.SharedLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Todo T1.1: la regla pura de lo que un enlace o un texto compartido resuelve
 * ([SharedLink]). URLs reales de ejemplo: los que comparte Google Maps (`@lat,lng`,
 * `!3d..!4d..`, `q=`, `destination=`), los enlaces cortos y los `geo:`.
 */
class SharedLinkTest {

    @Test fun geo_with_coordinates_and_label() {
        val t = SharedLink.parse("geo:40.4168,-3.7038")
        assertEquals(SharedLink.Target.Coord(40.4168, -3.7038, null), t)
        val l = SharedLink.parse("geo:40.4168,-3.7038?query=Puerto de Navacerrada")
        assertEquals(SharedLink.Target.Coord(40.4168, -3.7038, "Puerto de Navacerrada"), l)
    }

    @Test fun geo_zero_zero_with_a_query_is_a_search_not_a_point() {
        assertEquals(SharedLink.Target.Text("Casa Rural Segovia"), SharedLink.parse("geo:0,0?q=Casa+Rural+Segovia"))
        assertEquals(SharedLink.Target.Text("Casa Rural"), SharedLink.parse("geo:?q=Casa+Rural"))
    }

    @Test fun maps_url_with_the_at_center_and_the_place_label() {
        val t = SharedLink.parse("https://www.google.com/maps/place/Casa+Rural/@40.4168,-3.7038,17z")
        assertEquals(SharedLink.Target.Coord(40.4168, -3.7038, "Casa Rural"), t)
        // Sin etiqueta de place: coordenadas sin label.
        val c = SharedLink.parse("https://maps.google.com/maps/@40.4168,-3.7038,15z")
        assertEquals(SharedLink.Target.Coord(40.4168, -3.7038, null), c)
    }

    @Test fun maps_url_with_the_three_d_four_d_form() {
        // La forma antigua de los URLs de Maps: !3dlat!4dlng.
        val t = SharedLink.parse("https://maps.google.com/x!3d40.4168!4d-3.7038")
        assertEquals(SharedLink.Target.Coord(40.4168, -3.7038, null), t)
        // El @ manda (forma más específica del centro visible): si vienen los dos, gana el @.
        val both = SharedLink.parse("https://maps.google.com/@41.0,-3.0!3d40.4168!4d-3.7038")
        assertEquals(SharedLink.Target.Coord(41.0, -3.0, null), both)
    }

    @Test fun q_and_query_and_destination_with_coordinates() {
        assertEquals(
            SharedLink.Target.Coord(40.4168, -3.7038, null),
            SharedLink.parse("https://maps.google.com/maps?q=40.4168,-3.7038"),
        )
        assertEquals(
            SharedLink.Target.Coord(40.4168, -3.7038, null),
            SharedLink.parse("https://www.google.com/maps/dir/?api=1&destination=40.4168,-3.7038"),
        )
    }

    @Test fun q_and_destination_with_text_are_a_search() {
        assertEquals(
            SharedLink.Target.Text("Casa Rural Segovia"),
            SharedLink.parse("https://maps.google.com/maps?q=Casa+Rural+Segovia"),
        )
        assertEquals(
            SharedLink.Target.Text("Puerto de Navacerrada"),
            SharedLink.parse("https://www.google.com/maps/dir/?api=1&destination=Puerto%20de%20Navacerrada"),
        )
    }

    @Test fun short_links_are_flagged_for_the_activity_to_follow() {
        assertEquals(SharedLink.Target.Short("https://maps.app.goo.gl/abc123"), SharedLink.parse("https://maps.app.goo.gl/abc123"))
        assertEquals(SharedLink.Target.Short("https://goo.gl/maps/xyz"), SharedLink.parse("https://goo.gl/maps/xyz"))
        assertTrue(SharedLink.isShortLink("https://maps.app.goo.gl/abc"))
        assertTrue(!SharedLink.isShortLink("https://www.google.com/maps"))
    }

    @Test fun coordinates_out_of_range_are_not_a_point() {
        // lat > 90 y lng < -180: el punto no existe en la Tierra.
        assertNull(SharedLink.parse("geo:95,0"))
        assertNull(SharedLink.parse("geo:40.4168,-185"))
        assertNull(SharedLink.parse("https://maps.google.com/maps/@91,0,15z"))
        // Dentro de rango, sí.
        assertEquals(SharedLink.Target.Coord(-90.0, 180.0, null), SharedLink.parse("geo:-90,180"))
    }

    @Test fun a_url_that_is_not_maps_is_not_guessed() {
        assertNull(SharedLink.parse("https://example.com/ruta.gpx"))
        assertNull(SharedLink.parse(""))
        assertNull(SharedLink.parse(null))
    }

    @Test fun loose_text_is_a_point_or_a_search() {
        assertEquals(SharedLink.Target.Coord(40.4168, -3.7038, null), SharedLink.fromText("40.4168, -3.7038"))
        assertEquals(SharedLink.Target.Text("Calle Mayor 5, Segovia"), SharedLink.fromText("Calle Mayor 5, Segovia"))
        // Texto vacío: búsqueda vacía (la actividad lo trata como «nada que hacer»).
        assertEquals(SharedLink.Target.Text(""), SharedLink.fromText(null))
        // Coordenadas fuera de rango en texto suelto: búsqueda, no punto.
        assertEquals(SharedLink.Target.Text("95, 0"), SharedLink.fromText("95, 0"))
        // Un enlace pegado a mano manda la regla del enlace (el rider pega el goo.gl o el Maps).
        assertEquals(SharedLink.Target.Short("https://maps.app.goo.gl/abc"), SharedLink.fromText("https://maps.app.goo.gl/abc"))
        assertEquals(
            SharedLink.Target.Coord(40.4168, -3.7038, null),
            SharedLink.fromText("https://maps.google.com/maps?q=40.4168,-3.7038"),
        )
        // Un URL que no es de Maps: búsqueda con el texto (no un error).
        assertEquals(SharedLink.Target.Text("https://example.com/x"), SharedLink.fromText("https://example.com/x"))
    }
}