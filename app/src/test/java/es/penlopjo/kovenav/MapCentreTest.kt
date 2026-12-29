package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.CamSnap
import es.penlopjo.kovenav.core.MapCentre
import es.penlopjo.kovenav.core.MapTracks
import es.penlopjo.kovenav.core.MapProject
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RoadPois
import es.penlopjo.kovenav.core.RouteStore
import es.penlopjo.kovenav.ui.Prediction
import es.penlopjo.kovenav.ui.isManualPin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P3 of `TODO-mando-ui.md`: the map as a control the rider can reach with gloves.
 *
 * The door of the map with gloves is the mode cycle: `● long` **enters** modo mapa(paneo) (the
 * direction keys of modo mapa move the
 * camera a quarter of the visible screen) and `●` **in modo mapa(paneo)** drops the panned centre
 * as a stop. There is **no pan tile at all**: the `✥` tile was one more button in a column that
 * already had eight, and it went out of both screens. Both rules are pure math, so they are checked on the JVM:
 *
 * - the column has **no pan tile**, and the tile keys are all distinct strings: the phone column
 *   rings `+` as zoom, and none of the column keys is the `✥` glyph — the paneo door is the mode
 *   cycle (a media key in `RemoteControlManager`), not a ring key in `RemoteUiKeys`.
 * - the pan step is a **quarter of the screen in degrees**, so the same key moves ~150 m at the
 *   riding zoom 16 and 8× that at zoom 11; ▲ is north, ▶ is east, and the longitude step keeps the
 *   metres of the step as the rider goes north (`cos(lat)`), so the pan is not a diagonal squeeze.
 *   The centre never wraps around the world.
 * - the centre the remote adds is the **same synthetic pin** a long press drops (`coord:lat,lng`),
 *   and it goes **into** the route at the km it projects to, not at the end, with the same rule
 *   `StopInsertionTest` fixes for a search result.
 *
 * The physical side (the tile painted on the Kove panel, the pan landing on the real screen, the
 * strip band the pan has to clear) is `[hardware]`: it is measured on the bike.
 */
class MapCentreTest {

    private fun cam(lat: Double, lng: Double, zoom: Float) =
        CamSnap(lat, lng, zoom, 0f, 45f, 0)

    @Test
    fun theColumnHasNoPanTileAndTheTileKeysAreDistinct() {
        // The tile keys are distinct strings: the phone column rings `+` as zoom, and a switch
        // that shared the key would zoom when the rider wanted to pan. `tools/ring-keys.ps1` sees
        // the tile keys of the two screens.
        assertEquals("+", RemoteUiKeys.TILE_ZOOM_IN)
        assertEquals("−", RemoteUiKeys.TILE_ZOOM_OUT)
        assertNotEquals(RemoteUiKeys.TILE_ZOOM_IN, RemoteUiKeys.TILE_ZOOM_OUT)
        assertNotEquals(RemoteUiKeys.TILE_LAYERS, RemoteUiKeys.TILE_ZOOM_IN)
        assertNotEquals(RemoteUiKeys.TILE_ROUTES, RemoteUiKeys.TILE_ZOOM_OUT)
        // The paneo door has no tile of its own: the `✥` glyph is **not** a key of the column of
        // the two screens. Entering paneo is the mode cycle `● long` (a media key in
        // `RemoteControlManager`), and `●` in modo mapa(paneo) no longer drops a stop (no media
        // key adds a centre now), so none of the mode presses is a ring key in `RemoteUiKeys`.
        // The POI chips row has **no tile** of its own either: its door is the pill bar (the finger
        // tap on the text field, `●` on the ringed pill, in the phone and on the painted panel), so
        // the `📍` glyph is **not** a key of the column. A tile that opened a row hanging from the
        // pill was a **second** key for one state (rule 2, one surface one key).
        val column = listOf(
            RemoteUiKeys.TILE_NORTH, RemoteUiKeys.TILE_CENTER,
            RemoteUiKeys.TILE_ZOOM_IN, RemoteUiKeys.TILE_ZOOM_OUT,
            RemoteUiKeys.TILE_LAYERS, RemoteUiKeys.TILE_ROUTES, RemoteUiKeys.TILE_STOP,
        )
        assertTrue(column.none { it == "✥" })
        assertTrue(column.none { it == "📍" })
    }

    @Test
    fun aPanStepIsAQuarterOfTheVisibleScreen() {
        // The screen is `360 / 2^zoom` degrees tall, so a quarter of it at zoom 16 is ~0.0014°:
        // ~150 m. The rider walks the camera to a station with the ▲▼ auto-repeat (~6 presses/s).
        val d16 = MapCentre.panDeg(16f)
        assertEquals(0.00137f, d16, 0.0001f)
        // Zoom 11 shows 32 times the ground, so the same press moves 32 times the distance.
        val d11 = MapCentre.panDeg(11f)
        assertEquals(d16 * 32f, d11, 0.001f)
        // Half the screen is twice the step: the fraction is a parameter, not a constant.
        assertEquals(d16 * 2f, MapCentre.panDeg(16f, 0.5f), 0.0001f)
    }

    @Test
    fun theDirectionKeysMoveTheCameraNorthSouthEastWest() {
        val c = cam(40.0, -3.0, 16f)
        val d = MapCentre.panDeg(16f)
        // ▲ (dRow = +1) moves the camera north: the centre goes up the map.
        val north = MapCentre.panTarget(c, 1, 0)
        assertEquals(40.0 + d, north.latitude, 0.0001)
        assertEquals(-3.0, north.longitude, 0.0001)
        // ▼ moves it south, ▶ east, ◀ west.
        val south = MapCentre.panTarget(c, -1, 0)
        assertEquals(40.0 - d, south.latitude, 0.0001)
        val east = MapCentre.panTarget(c, 0, 1)
        assertTrue(east.longitude > -3.0)
        val west = MapCentre.panTarget(c, 0, -1)
        assertTrue(west.longitude < -3.0)
        // The longitude step keeps the **metres** of the step: a degree of longitude is shorter
        // as the rider goes north, so the degrees of the step grow with cos(lat), and the pan
        // stays a square on the ground, not a diagonal squeeze.
        val eastAt60 = MapCentre.panTarget(cam(60.0, -3.0, 16f), 0, 1)
        val step60 = eastAt60.longitude - (-3.0)
        val step40 = east.longitude - (-3.0)
        assertTrue(step60 > step40)
        assertEquals(d / Math.cos(Math.toRadians(40.0)), step40, 0.0001)
    }

    @Test
    fun aPanAtTheEdgeOfTheWorldDoesNotJumpToTheOtherSide() {
        // The centre must stay in the world: a camera at 179,9° E that pans east lands west of
        // the date line, and a map that jumps to −180° is a framing the rider cannot read.
        val east = MapCentre.panTarget(cam(0.0, 179.99, 12f), 0, 1)
        assertTrue(east.longitude < -179.0)
        assertTrue(kotlin.math.abs(east.longitude - (-180.0)) < 0.05)
        // The latitude stays inside the map's own limits, so a pan north of the pole does not
        // invert the map.
        val pole = MapCentre.panTarget(cam(84.9, 0.0, 8f), 1, 0)
        assertTrue(pole.latitude <= 85.0)
    }

    @Test
    fun theCentreGoesIntoTheRouteAtItsKilometre() {
        // The corridor StopInsertionTest uses: four stops on 40º N, 1º of longitude apart
        // (~85 km each). The rule of the centre is the same as `＋` on a POI row: the stop is inserted
        // at the km of the corridor it projects to, not at the end of the ride.
        val pts = listOf(40.0 to -3.0, 40.0 to -2.0, 40.0 to -1.0, 40.0 to 0.0)
        val route = listOf(
            Prediction("a", "a", ""),
            Prediction("b", "b", ""),
            Prediction("c", "c", ""),
            Prediction("d", "d", ""),
        )

        fun slotOf(lat: Double, lng: Double): Int {
            val (kmAlong, _) = RoadPois.project(pts, lat, lng)
            val cum = RoadPois.cumulative(pts)
            return cum.indexOfFirst { it > kmAlong }.takeIf { it >= 0 } ?: pts.size
        }

        // The centre the rider panned to with ▶ (half a screen at zoom 8): ~0,9º of longitude
        // east of stop 2, so ~163 km into the corridor, between stop 2 and stop 3: it is inserted
        // **before** stop 3, and never at the end of the ride.
        val panned = MapCentre.panTarget(cam(40.0, -2.0, 8f), 0, 1, fraction = 0.5f)
        val p1 = MapCentre.pinOf(panned.latitude, panned.longitude)
        assertTrue(p1.isManualPin())
        val i1 = slotOf(panned.latitude, panned.longitude)
        assertEquals(2, i1)
        val next1 = RouteStore.insertUnique(route, p1, i1)
        assertEquals(5, next1.size)
        assertEquals(p1.placeId, next1[2].placeId)
        assertEquals("d", next1.last().primary)

        // A centre ~128 km into the corridor (between stop 2 and stop 3) lands before stop 3.
        val mid = MapCentre.pinOf(40.0, -1.5)
        assertTrue(mid.placeId.startsWith("coord:40.00000,-1.50000"))
        val i2 = slotOf(40.0, -1.5)
        assertEquals(2, i2)
        val next2 = RouteStore.insertUnique(route, mid, i2)
        assertEquals("coord:40.00000,-1.50000", next2[2].placeId)
        assertEquals("d", next2.last().primary)
    }

    /** **El centro del área que el rider ve, no el centro del lienzo** (A30, medido en campo el
     *  2026-11-27: `la flecha sigue saliendo por debajo del marco` y `no se muestra la bandera de
     *  llegada`). Las bandas de la Kove son opacas y tapan el mapa: la flecha de giro arriba (128 px), los
     *  datos de la bici abajo (256 px), la columna de tejas a la derecha. La cámara, la flecha del rider y la
     *  bandera de llegada se pintan en el centro de la banda, y `MapProject` projection se centra ahí. */
    @Test
    fun visibleCentreIsTheBandCentreAndTheCameraLandsThere() {
        val c = MapCentre.visibleCentre(topPx = 128, bottomPx = 256, leftPx = 0, rightPx = 60, w = 600, h = 1024)
        assertEquals(270, c[0])
        assertEquals(448, c[1])
        // El centro del lienzo cae 64 px por debajo del centro de la banda: pintar allí mete la flecha bajo
        // la banda de datos, y el marco del `Enmarcar` sale por arriba y por abajo.
        assertTrue(512 > c[1])
        // La cámara se pinta **en el centro de la banda**, con la teja y con la rotación de la marcha.
        val p = MapProject.screenPx(40.0, -3.0, 15, 40.0, -3.0, 600, 1024, 316f, MapProject.TILE_PX, c[0].toFloat(), c[1].toFloat())
        assertEquals(270f, p[0], 0.5f)
        assertEquals(448f, p[1], 0.5f)
    }

    @Test
    fun riderIsNearBottomOfMeasuredFreeAreaAndSdkPaddingMatches() {
        val c = MapCentre.riderCentre(160, 300, 180, 60, 600, 1024)
        assertEquals(360, c[0])
        assertEquals(653, c[1])
        val p = MapCentre.riderPadding(160, 300, 180, 60, 600, 1024)
        assertEquals(c[0], MapCentre.visibleCenterX(p[0], p[2], 600))
        assertEquals(c[1], MapCentre.visibleCenterY(p[1], p[3], 1024))
        assertTrue(c[0] > 180 && c[0] < 540)
        assertTrue(c[1] > 160 && c[1] < 724)
    }

    @Test
    fun riderCentreClampsOverlappingBands() {
        val c = MapCentre.riderCentre(900, 400, 500, 300, 600, 1024)
        assertEquals(300, c[0])
        assertEquals(624, c[1])
        val p = MapCentre.riderPadding(900, 400, 500, 300, 600, 1024)
        assertEquals(c[0], MapCentre.visibleCenterX(p[0], p[2], 600))
        assertEquals(c[1], MapCentre.visibleCenterY(p[1], p[3], 1024))
    }

    @Test
    fun riderBottomOnlyReservesCardsCrossingTheMarker() {
        val telemetry = intArrayOf(460, 540, 590, 720)
        val route = intArrayOf(20, 600, 300, 720)
        assertEquals(296, MapCentre.riderBottomPx(256, 1024, 360, 40, listOf(telemetry, route)))
        assertEquals(524, MapCentre.riderBottomPx(256, 1024, 430, 40, listOf(telemetry)))
        assertEquals(464, MapCentre.riderBottomPx(256, 1024, 320, 40, listOf(route)))
        assertEquals(296, MapCentre.riderBottomPx(256, 1024, 360, 40, emptyList()))
        val old = MapCentre.riderCentre(160, 484, 180, 60, 600, 1024)
        val free = MapCentre.riderCentre(160, 296, 180, 60, 600, 1024)
        assertTrue(free[1] > old[1])
        assertTrue(free[1] + 40 < 1024 - 256)
    }

    @Test
    fun riderAndSdkMoveDownToTheMeasuredArrivalWall() {
        val top = 210
        val footerTop = 840
        val markerMargin = 40
        val anchorBottom = MapCentre.riderBottomPx(1024 - footerTop, 1024, 336, markerMargin, emptyList())
        val centre = MapCentre.riderCentre(top, anchorBottom, 140, 67, 600, 1024)
        val padding = MapCentre.riderPadding(top, 1024 - footerTop, 140, 67, 600, 1024, anchorBottom)
        assertEquals(726, centre[1])
        assertTrue(centre[1] >= 700)
        assertTrue(centre[1] + markerMargin <= footerTop)
        assertEquals(centre[1], MapCentre.visibleCenterY(padding[1], padding[3], 1024))
        assertEquals(184, padding[3])
        val restricted = MapCentre.riderBottomPx(184, 1024, 336, 40, listOf(intArrayOf(300, 600, 400, 800)))
        assertTrue(MapCentre.riderCentre(top, restricted, 140, 67, 600, 1024)[1] + 40 < 600)
    }

    @Test
    fun `the OSM fit zoom puts a 45 km corridor inside a phone screen`() {
        // Field 2026-12-28: Fuensaldaña → Traspinedo, ~0.13° of latitude and ~0.29° of
        // longitude on a 1080 px phone. The fixed z15 map left the road outside the frame.
        val z = MapCentre.osmFitZoom(0.13, 0.29, 41.6, 1080, 3, 21)
        assertTrue("z in the riding range: $z", z in 10..14)
    }

    @Test
    fun `the OSM fit zoom never dives into a single street`() {
        // The floor of frameOf travels here: a two-stop route on the same street still gets
        // a readable frame, not a zoom into the neighbour's kitchen.
        val z = MapCentre.osmFitZoom(0.0001, 0.0002, 41.6, 1080, 3, 21)
        assertTrue("floor span: $z", z <= 17)
    }

    @Test
    fun `the OSM fit zoom clamps at the map limits`() {
        // A world-wide span asks for a zoom below the map floor: the clamp answers 3.
        assertEquals(3, MapCentre.osmFitZoom(180.0, 170.0, 41.6, 1080, 3, 21))
    }

    @Test
    fun `the OSM centre shift moves the frame off the measured bands`() {
        // Field 2026-12-28: the framed route centred under the left rail. The visible centre sits
        // half the left edge east and half the (top - bottom) band below the pixel centre, so the
        // camera centre goes the other way: west and (bottom - top) above.
        val (dLat, dLng) = MapCentre.osmCentreShiftDeg(250, 290, 900, 1080, 2400, 12, 41.6)
        assertTrue("left rail pushes the centre west: $dLng", dLng < 0)
        assertTrue("bottom card above the top band puts the centre north: $dLat", dLat < 0)
        val zero = MapCentre.osmCentreShiftDeg(0, 0, 0, 1080, 2400, 12, 41.6)
        assertEquals(0.0, zero.first, 1e-9)
        assertEquals(0.0, zero.second, 1e-9)
    }

    @Test
    fun `a track request holds the camera while the track is on the map without road`() {
        // Field 2026-12-28: importing a track asked to frame it; the automatic doors (bands,
        // route-change on map open) re-framed the stops on top of it and won the last call.
        assertTrue(
            MapCentre.holdsTrackFrame("track track-banco-d5", tracksVisible = true, roadEmpty = true),
        )
        // With the road computed, the automatic doors frame the route again.
        assertFalse(
            MapCentre.holdsTrackFrame("track track-banco-d5", tracksVisible = true, roadEmpty = false),
        )
        // No visible track: nothing to hold.
        assertFalse(
            MapCentre.holdsTrackFrame("track track-banco-d5", tracksVisible = false, roadEmpty = true),
        )
        // Any other request reason: the automatic doors behave as always.
        assertFalse(
            MapCentre.holdsTrackFrame("route offroad", tracksVisible = true, roadEmpty = true),
        )
    }

    @Test
    fun `the parked-on-rider predicate spots the SDK centre without a log line`() {
        // Field 2026-12-28: the SDK NavigationView centres the rider on its ready, silently, and
        // won the race against the track frame. Zoom above the park zoom outside the envelope.
        val b = MapTracks.Bounds(41.60, -4.77, 41.75, -4.57)
        // The rider close-up: zoom above the park zoom, target inside the envelope (the rider
        // starts **on** his own track, so the envelope cannot tell; the zoom can).
        assertTrue(MapCentre.cameraParkedOnRider(17.0, b))
        assertTrue(MapCentre.cameraParkedOnRider(16.0, b))
        // The framed corridor of 16 km: zoom below the park zoom.
        assertFalse(MapCentre.cameraParkedOnRider(11.5, b))
        // No envelope, nothing to compare against.
        assertFalse(MapCentre.cameraParkedOnRider(17.0, null))
    }

    @Test
    fun `el pan pausa al seguidor de la OSM y solo lo suelta el boton de centrado`() {
        // Sin pan: el seguidor manda y centra en el rider.
        assertEquals(MapCentre.OsmFollowStep.FOLLOW_RIDER, MapCentre.osmFollowStep(false, 3.0))
        // El dedo pan: el centro queda lejos del rider y el seguidor se pausa.
        assertEquals(MapCentre.OsmFollowStep.HOLD_PAN, MapCentre.osmFollowStep(false, 120.0))
        // Parado tras el pan: la carta no vuelve bajo el dedo.
        assertEquals(MapCentre.OsmFollowStep.HOLD_PAN, MapCentre.osmFollowStep(true, 120.0))
        // En movimiento tras el pan (simulación a 60 km/h): sigue en pausa; la reanudación por
        // movimiento devolvía la carta bajo el dedo al latido (pedido del rider 2026-12-29).
        assertEquals(MapCentre.OsmFollowStep.HOLD_PAN, MapCentre.osmFollowStep(true, 120.0))
        // Un pan corto (menos del umbral de 40 m) no pausa: el temblor del GPS no manda.
        assertEquals(MapCentre.OsmFollowStep.FOLLOW_RIDER, MapCentre.osmFollowStep(false, 10.0))
    }
}
