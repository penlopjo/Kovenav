package es.penlopjo.kovenav

import com.google.android.gms.maps.model.LatLng
import es.penlopjo.kovenav.core.RouteRoad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteRoadTest {

    @Test
    fun `splitAtRider divides road at projected rider position`() {
        val road = listOf(
            LatLng(40.0, -3.0),
            LatLng(40.1, -3.0),
            LatLng(40.2, -3.0),
        )
        val (traveled, ahead) = RouteRoad.splitAtRider(road, 40.05, -3.0)
        assertEquals(2, traveled.size)
        assertEquals(40.0, traveled.first().latitude, 1e-6)
        assertEquals(40.05, traveled.last().latitude, 1e-4)
        assertEquals(3, ahead.size)
        assertEquals(40.05, ahead.first().latitude, 1e-4)
        assertEquals(40.2, ahead.last().latitude, 1e-6)
    }

    @Test
    fun `splitAtRider handles short road safely`() {
        val single = listOf(LatLng(40.0, -3.0))
        val (traveled, ahead) = RouteRoad.splitAtRider(single, 40.0, -3.0)
        assertTrue(traveled.isEmpty())
        assertEquals(single, ahead)
    }
}
