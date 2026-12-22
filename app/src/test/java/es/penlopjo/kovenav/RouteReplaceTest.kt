package es.penlopjo.kovenav

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RouteOps
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Todo T0.3: la puerta [RouteOps.replaceRoute] sustituye la carta **entera** (GPX compartido,
 * biblioteca guardada, ruta circular) y **no toca un viaje en marcha**.
 *
 * El contexto es un falso de preferencias en memoria: la puerta escribe la carta, registra las
 * coordenadas de los stops `coord:` y guarda el JSON — los tres efectos se ven sin móvil. El log
 * es el anillo de [KoveLog] (el `dump()` lo caminan ya otros tests), así que la línea del rider
 * se comprueba palabra por palabra (hard rule 5: una puerta sin línea de log no se puede
 * comprobar en campo).
 */
class RouteReplaceTest {

    /** Preferencias en memoria: sólo lo que [RouteStore.save] toca. */
    private class FakePrefs : SharedPreferences {
        val values = mutableMapOf<String, String?>()

        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String, defValue: String?): String? = values[key] ?: defValue
        override fun getStringSet(key: String, defValue: MutableSet<String>?): MutableSet<String>? = null
        override fun getInt(key: String, defValue: Int): Int = defValue
        override fun getLong(key: String, defValue: Long): Long = defValue
        override fun getFloat(key: String, defValue: Float): Float = defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = defValue
        override fun contains(key: String): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = FakeEditor()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private inner class FakeEditor : SharedPreferences.Editor {
            override fun putString(key: String, value: String?): SharedPreferences.Editor = apply { values[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor = this
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = this
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = this
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = this
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = this
            override fun remove(key: String): SharedPreferences.Editor = apply { values.remove(key) }
            override fun clear(): SharedPreferences.Editor = apply { values.clear() }
            override fun commit(): Boolean = true
            override fun apply() {}
        }
    }

    private val prefs = FakePrefs()
    private val ctx = object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    }

    private fun stop(id: String, name: String) = Prediction(placeId = id, primary = name, secondary = "")

    @Test fun guidance_running_does_not_replace_the_card() {
        KoveRuntime.nav = null
        KoveState.navRunning.value = true
        val before = listOf(stop("coord:41.50000,-5.50000", "Potes"))
        KoveRuntime.route.value = before
        val ok = RouteOps.replaceRoute(ctx, listOf(stop("coord:42.00000,-3.00000", "Valladolid")), "GPX compartido")
        assertFalse("un fichero no reescribe un viaje en marcha", ok)
        assertEquals(before, KoveRuntime.route.value)
        assertTrue(KoveLog.dump().contains("hay una guía en marcha: la carta no se sustituye"))
        KoveState.navRunning.value = false
    }

    @Test fun replaceRoute_writes_the_card_remembers_the_coords_and_saves() {
        KoveRuntime.nav = null
        KoveState.navRunning.value = false
        KoveRuntime.route.value = listOf(stop("p1", "Gasolinera"))
        val next = listOf(
            stop("coord:41.50000,-5.50000", "Potes"),
            stop("coord:42.00000,-3.00000", "Valladolid"),
        )
        assertTrue(RouteOps.replaceRoute(ctx, next, "GPX compartido"))
        assertEquals(next, KoveRuntime.route.value)
        // Las coordenadas de los stops `coord:` quedan registradas (la carta y el GPX las leen).
        assertEquals(41.5 to -5.5, RouteStore.coords.value["coord:41.50000,-5.50000"])
        assertEquals(42.0 to -3.0, RouteStore.coords.value["coord:42.00000,-3.00000"])
        // El JSON guardado lleva las dos paradas.
        val saved = prefs.values["waypoints"].orEmpty()
        assertTrue(saved.contains("Potes"))
        assertTrue(saved.contains("Valladolid"))
        assertTrue(KoveLog.dump().contains("GPX compartido: la carta pasa a 2 parada(s)"))
    }

    @Test fun an_empty_list_empties_the_card_through_the_same_door() {
        KoveRuntime.nav = null
        KoveState.navRunning.value = false
        KoveRuntime.route.value = listOf(stop("coord:41.50000,-5.50000", "Potes"))
        assertTrue(RouteOps.replaceRoute(ctx, emptyList(), "ruta circular vacía"))
        assertEquals(emptyList<Prediction>(), KoveRuntime.route.value)
        assertTrue(KoveLog.dump().contains("ruta circular vacía: la carta pasa a 0 parada(s)"))
    }
}