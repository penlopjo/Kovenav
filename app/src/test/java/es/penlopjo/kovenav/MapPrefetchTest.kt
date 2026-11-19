package es.penlopjo.kovenav

import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.MapPrefetch
import es.penlopjo.kovenav.core.MapProject
import es.penlopjo.kovenav.core.MapProject.TILE_PX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.floor

/**
 * The prefetch ring is queued **behind** the visible screen, so a plan that swallows the visible
 * tiles (or a long corridor that starves a new screen) is a screen that never fills. The plan is
 * pure geometry: the same tiles the Kove screen will ask for next beat.
 */
class MapPrefetchTest {

    private val lat = 41.3835
    private val lng = 2.1714
    private val w = 600
    private val h = 1024

    private fun parts(k: String) = k.split("_")

    @Test fun ring_leaves_the_visible_screen_out() {
        val z = 13
        val inner = MapProject.tileBox(lat, lng, z, w, h, 0f)
        val plan = MapPrefetch.plan(lat, lng, z, "r", 0f, w, h)
        assertTrue("el anillo trae teselas", plan.isNotEmpty())
        assertTrue("el anillo no repite la pantalla visible", plan.none {
            val p = parts(it)
            p[0].toInt() == z &&
                p[1].toInt() in inner[0]..inner[2] &&
                p[2].toInt() in inner[1]..inner[3]
        })
        val byZ = plan.groupBy { parts(it)[0] }.mapValues { it.value.size }
        val zRing = plan.filter { parts(it)[0].toInt() == z }
        val box1 = MapProject.tileBox(lat, lng, z - 1, w, h, 0f)
        assertTrue("el anillo de la capa actual está (${zRing.size})", zRing.size >= 20)
        // La caja crece media pantalla por lado (w*3 en píxels), así que el anillo de z es corto y
        // la capa z-1 rellena: el plan mezcla capas, nunca pasa del presupuesto, y la pantalla
        // visible queda fuera.
        assertTrue("el anillo es corto y la z-1 rellena: n=${plan.size} por capa=$byZ",
            plan.size <= 40 && (byZ["12"] ?: 0) > 0 && (byZ["13"] ?: 0) < 40)
    }

    @Test fun zoom_out_gets_its_z_minus_one_layer() {
        val z = 10
        val plan = MapPrefetch.plan(lat, lng, z, "r", 0f, w, h)
        val lower = plan.filter { parts(it)[0].toInt() == z - 1 }
        assertTrue("la capa z-1 está en el plan (${lower.size})", lower.isNotEmpty())
        assertTrue("el anillo de la capa z-1 es de su propio índice",
            lower.all { parts(it)[2].toInt() < (1 shl (z - 1)) })
    }

    @Test fun cached_tiles_are_not_queued_twice() {
        val plan = MapPrefetch.plan(lat, lng, 13, "r", 0f, w, h)
        val again = MapPrefetch.plan(lat, lng, 13, "r", 0f, w, h, cached = plan.toSet())
        assertEquals(0, again.size)
    }

    @Test fun corridor_of_the_route_is_on_the_plan() {
        val z = 13
        // La ruta corre al norte de la cámara, una tesela por punto: sus teselas entran en el plan.
        val env = (0..40).map { LatLng(lat + it * 0.02, lng) }
        val plan = MapPrefetch.plan(lat, lng, z, "r", 0f, w, h, env = env, budget = 60)
        val tilesOfEnv = env.map {
            val px = MapProject.globalPxOf(it.latitude, it.longitude, z)
            "${z}_${floor(px[0] / TILE_PX).toInt()}_${floor(px[1] / TILE_PX).toInt()}_r"
        }.toSet()
        val byZ = plan.groupBy { parts(it)[0] }.mapValues { it.value.size }
        val px0 = MapProject.globalPxOf(lat, lng, z)
        val col = plan.filter { parts(it)[1].toInt() == 4145 }
        assertTrue("la carretera del router está prefetched (${plan.count { it in tilesOfEnv }} px0=${px0.toList()} TILE=${MapProject.TILE_PX} col=${col.take(4)} env=${tilesOfEnv.take(4)})",
            plan.count { it in tilesOfEnv } >= 4)
    }

    @Test fun budget_caps_the_plan_and_low_zoom_answers_nothing() {
        assertTrue("el presupuesto manda",
            MapPrefetch.plan(lat, lng, 13, "r", 0f, w, h, budget = 5).size <= 5)
        assertEquals(0, MapPrefetch.plan(lat, lng, 2, "r", 0f, w, h).size)
        assertEquals(0, MapPrefetch.plan(lat, lng, 13, "r", 0f, w, h, budget = 0).size)
    }
}
