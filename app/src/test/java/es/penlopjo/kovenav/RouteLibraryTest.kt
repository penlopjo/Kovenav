package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.Favorite
import es.penlopjo.kovenav.core.LibraryData
import es.penlopjo.kovenav.core.LibraryEntry
import es.penlopjo.kovenav.core.LibraryStop
import es.penlopjo.kovenav.core.RouteLibrary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Test

/**
 * Todo T1.2: la biblioteca de rutas y favoritos, en código puro: la ida y vuelta del JSON, las
 * reglas de nombre duplicado (guardar sustituye, renombrar a un nombre usado no hace nada) y el
 * fichero corrupto (biblioteca vacía, sin crash). La persistencia y las puertas de la carta se
 * ven en campo por sus líneas de log.
 */
class RouteLibraryTest {

    private fun stop(id: String, name: String, lat: Double? = null, lng: Double? = null) =
        LibraryStop(id, name, "calle $name", lat, lng)

    private fun entry(id: String, name: String, savedAt: Long = 1000L, stops: List<LibraryStop>) =
        LibraryEntry(id, name, savedAt, stops)

    @Test fun the_library_survives_the_round_trip() {
        val data = LibraryData(
            entries = listOf(
                entry("id-1", "Casa", stops = listOf(stop("ChIJcasa", "Casa", 40.4168, -3.7038))),
                entry("id-2", "Trabajo", savedAt = 2000L, stops = listOf(stop("ChIJtrabajo", "Trabajo"))),
            ),
            favorites = listOf(Favorite("Gasolinera", "ChIJgas", 41.0, -5.0)),
        )
        val back = RouteLibrary.decode(RouteLibrary.encode(data))
        assertEquals(data, back)
        // Las coordenadas de una parada viajan; las que no había, null (no 0.0).
        assertEquals(40.4168, back.entries[0].stops[0].lat!!, 1e-9)
        assertNull(back.entries[1].stops[0].lat)
        assertEquals("ChIJgas", back.favorites[0].placeId)
    }

    @Test fun saving_a_name_that_exists_replaces_the_entry_and_keeps_its_id() {
        val start = LibraryData(
            entries = listOf(entry("id-1", "Casa", 1000L, listOf(stop("ChIJvieja", "Vieja")))),
        )
        val next = RouteLibrary.upsertEntry(
            start, "casa ", listOf(stop("ChIJnueva", "Nueva", 40.0, -3.0)), now = 5000L, id = "id-2",
        )
        assertEquals(1, next.entries.size)
        assertEquals("id-1", next.entries[0].id) // la id se queda: lo que apuntaba sigue apuntando
        // El nombre se queda el original ("Casa"): reGuardar actualiza paradas y fecha, y el
        // nombre se cambia con Renombrar, no con una segunda guardadura.
        assertEquals("Casa", next.entries[0].name)
        assertEquals(5000L, next.entries[0].savedAt)
        assertEquals(listOf("ChIJnueva"), next.entries[0].stops.map { it.placeId })
    }

    @Test fun a_new_name_is_appended_and_an_empty_one_is_refused() {
        val start = LibraryData(
            entries = listOf(entry("id-1", "Casa", stops = listOf(stop("ChIJcasa", "Casa")))),
        )
        val next = RouteLibrary.upsertEntry(start, "Trabajo", listOf(stop("ChIJtrabajo", "Trabajo")), 2000L, "id-2")
        assertEquals(listOf("id-1", "id-2"), next.entries.map { it.id })
        // Sin nombre o sin paradas no se guarda nada (la puerta del rider no escribe basura).
        assertEquals(next, RouteLibrary.upsertEntry(next, "  ", listOf(stop("x", "X")), 3000L, "id-3"))
        assertEquals(next, RouteLibrary.upsertEntry(next, "Vacía", emptyList(), 3000L, "id-3"))
    }

    @Test fun renaming_to_a_name_in_use_does_nothing() {
        val start = LibraryData(
            entries = listOf(
                entry("id-1", "Casa", stops = listOf(stop("a", "A"))),
                entry("id-2", "Trabajo", stops = listOf(stop("b", "B"))),
            ),
        )
        // Renombrar a un nombre ya usado: la biblioteca vuelve igual.
        assertEquals(start, RouteLibrary.renameEntry(start, "id-1", "TRABAJO"))
        // Renombrar a un nombre nuevo (y sin mayúsculas de por medio) funciona.
        val renamed = RouteLibrary.renameEntry(start, "id-1", "Casa rural")
        assertEquals("Casa rural", renamed.entries[0].name)
        assertEquals("Trabajo", renamed.entries[1].name)
        // Un nombre vacío no renombra.
        assertEquals(start, RouteLibrary.renameEntry(start, "id-1", "   "))
    }

    @Test fun removing_an_entry_twice_removes_nothing_else() {
        val start = LibraryData(
            entries = listOf(entry("id-1", "Casa", stops = listOf(stop("a", "A")))),
        )
        val once = RouteLibrary.removeEntry(start, "id-1")
        assertTrue(once.entries.isEmpty())
        assertEquals(once, RouteLibrary.removeEntry(once, "id-1"))
        assertEquals(once, RouteLibrary.removeEntry(once, "no-existe"))
    }

    @Test fun a_corrupt_file_is_an_empty_library_and_never_throws() {
        assertEquals(LibraryData(), RouteLibrary.decode(""))
        assertEquals(LibraryData(), RouteLibrary.decode("   "))
        assertEquals(LibraryData(), RouteLibrary.decode("basura que no es JSON"))
        assertEquals(LibraryData(), RouteLibrary.decode("{\")"))
        // JSON válido pero con forma incorrecta: entradas y favoritos vacíos.
        assertEquals(LibraryData(), RouteLibrary.decode("{\"entries\": 5}"))
        // Lo que falte dentro de una entrada se lee como vacío, sin crash.
        val partial = RouteLibrary.decode(
            """{"entries":[{"id":"i","name":"N","stops":[{"placeId":"p"},{"primary":"sin clave"}]}],"favorites":[{"name":"f"}]}"""
        )
        assertEquals(1, partial.entries.size)
        assertEquals(1, partial.entries[0].stops.size)
        assertEquals("p", partial.entries[0].stops[0].placeId)
        assertTrue(partial.favorites.isEmpty()) // el favorito sin clave no entra
    }

    @Test fun favorites_key_by_name_and_the_star_knows_its_place() {
        val start = LibraryData(
            favorites = listOf(Favorite("Gasolinera", "ChIJgas", 41.0, -5.0)),
        )
        // El mismo nombre sustituye (el rider cambió la clave del sitio).
        val next = RouteLibrary.upsertFavorite(start, Favorite("gasolinera", "ChIJotra"))
        assertEquals(1, next.favorites.size)
        assertEquals("gasolinera", next.favorites[0].name)
        assertEquals("ChIJotra", next.favorites[0].placeId)
        // El ★ sabe si el resultado ya es favorito (compara por clave, no por nombre).
        assertTrue(RouteLibrary.isFavorite(next, "ChIJotra"))
        assertFalse(RouteLibrary.isFavorite(next, "ChIJcasaa"))
        // Borrar por nombre (con mayúsculas de medio lado) lo quita.
        assertTrue(RouteLibrary.removeFavorite(next, "GASOLINERA ").favorites.isEmpty())
    }

    @Test fun a_saved_stop_keeps_its_place_key_and_comes_back_as_a_prediction() {
        val p = Prediction("ChIJgas", "Repuesto 24h", "A-4, km 12")
        val stop = RouteLibrary.stopOf(p, 41.5, -5.5)
        assertEquals("ChIJgas", stop.placeId)
        assertEquals(41.5, stop.lat!!, 1e-9)
        val back = RouteLibrary.predictionOf(stop)
        assertEquals(p.placeId, back.placeId)
        assertEquals(p.primary, back.primary)
        assertEquals(p.secondary, back.secondary)
    }
}