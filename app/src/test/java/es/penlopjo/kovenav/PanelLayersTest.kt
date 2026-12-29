package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.PanelLayers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The panel of the Kove is painted in sections, and the frame pays only the sections that changed
 * (`tmp/bench/2026-11-27-bank5/`: `panel 46 ms` — una firma para todo el árbol reconstruía cada
 * carta en cada latido de GPS). Estas pruebas fijan la regla de la firma por sección, que es la
 * regla del pintado y del log, y viven en la JVM porque la norma la comparten el teléfono y la panel
 * pintada.
 */
class PanelLayersTest {

    private val base = PanelLayers.Sig(
        uiMirrored = true,
        night = false,
        nav = false,
        searchOpen = true,
        chipQuery = "",
        searchQuery = "",
        searchResults = 0,
        routeCardOpen = false,
        routesOpen = false,
        routeStops = 0,
        routeType = "Fastest",
        layersOpen = false,
        traffic = false,
        mapType = 1,
        voice = true,
        poisOpen = false,
        roadPois = 0,
        roadCats = 0,
        radarWatch = false,
        radarAhead = null,
        radars = 0,
        census = "0 radares",
        variants = 0,
        variantsBusy = false,
        pages = "",
        kmNow = 0.0,
        totalKm = 0.0,
        owner = 1,
        telemetryFlags = "Bat Aut Comb",
        battery = "87 %",
        range = "sin dato",
        fuel = "sin dato",
        rangeBanner = "",
    )

    @Test
    fun `the first frame paints every section`() {
        assertEquals(PanelLayers.ORDER.toSet(), PanelLayers.dirtySections(null, base))
    }

    @Test
    fun `nothing changed pays no section`() {
        assertEquals(emptySet<String>(), PanelLayers.dirtySections(base, base))
        assertEquals("ninguna", PanelLayers.logOf(emptySet()))
    }

    /** The GPS beat moves the bar, and its rebuilt label views need a layout before drawing. */
    @Test
    fun `a gps beat dirties only the bar and measures its labels`() {
        val moved = base.copy(kmNow = 1.2)
        assertEquals(setOf(PanelLayers.BAR), PanelLayers.dirtySections(base, moved))
        assertTrue(PanelLayers.needsLayout(PanelLayers.dirtySections(base, moved)))
        assertEquals(
            emptySet<String>(),
            PanelLayers.dirtySections(moved, moved.copy(kmNow = 1.2)),
        )
    }

    @Test
    fun `poi and radar changes refresh the rail`() {
        assertTrue(PanelLayers.BAR in PanelLayers.dirtySections(base, base.copy(roadPois = 1)))
        assertTrue(PanelLayers.BAR in PanelLayers.dirtySections(base, base.copy(roadCats = 1)))
        assertTrue(PanelLayers.BAR in PanelLayers.dirtySections(base, base.copy(radars = 1)))
        assertTrue(PanelLayers.BAR in PanelLayers.dirtySections(base, base.copy(routeStops = 1)))
        assertTrue(PanelLayers.BAR in PanelLayers.dirtySections(base, base.copy(lineData = 7)))
    }

    /** The reading of the bar is 0.1 km: a GPS jitter of 10 m must not repaint the bar, and the bar
     *  moves at 1 km de la guiada. */
    @Test
    fun `the bar rounds the km so a jitter of ten meters is not a repaint`() {
        assertEquals(0.0, PanelLayers.kmReading(51.6, 5.5, 51.6001, 5.5), 1e-9)
        assertEquals(0.2, PanelLayers.kmReading(51.6, 5.5, 51.602, 5.5), 1e-9)
    }

    /** The layers card is the band rule: it pushes the tile column and the pill, so opening it is a
     *  geometry change and the layout pass is paid. */
    @Test
    fun `opening the layers card is a geometry change`() {
        val open = base.copy(layersOpen = true)
        val dirty = PanelLayers.dirtySections(base, open)
        assertEquals(setOf(PanelLayers.LAYERS), dirty)
        assertTrue(PanelLayers.needsLayout(dirty))
    }

    /** The two global switches are the only changes that take the whole tree: mirroring flips which
     *  containers are drawn and which keys are in the ring, and the palette of every card is night. */
    @Test
    fun `the mirror switch and night take the whole tree`() {
        val off = base.copy(uiMirrored = false)
        assertEquals(PanelLayers.ORDER.toSet(), PanelLayers.dirtySections(base, off))
        val night = base.copy(night = true)
        assertEquals(PanelLayers.ORDER.toSet(), PanelLayers.dirtySections(base, night))
    }

    /** Guiding closes the planning column and keeps the route card, so the sections that change are
     *  the planning sections, the tile column (guiding loses `■`) and the bar. */
    @Test
    fun `guiding repaints the planning sections, not the radar`() {
        val guiding = base.copy(nav = true)
        val dirty = PanelLayers.dirtySections(base, guiding)
        assertTrue(dirty.contains(PanelLayers.CARD))
        assertTrue(dirty.contains(PanelLayers.TILES))
        assertTrue(dirty.contains(PanelLayers.BAR))
        assertFalse(dirty.contains(PanelLayers.RADAR))
    }

    /** The search gate is the shared state rule: closing the pill with a loaded route takes the pill,
     *  the chips and the results out of the screen and out of the ring. */
    @Test
    fun `the search gate closes the pill, the chips and the results together`() {
        val loaded = base.copy(searchOpen = false)
        assertEquals(
            setOf(PanelLayers.PILL, PanelLayers.CHIPS, PanelLayers.RESULTS),
            PanelLayers.dirtySections(base, loaded),
        )
    }

    /** The log names what got paid, in the fixed order, so the field reads the door, not a number. */
    @Test
    fun `the frame line names the sections in the fixed order`() {
        val dirty = setOf(PanelLayers.PILL, PanelLayers.CARD, PanelLayers.TILES)
        assertEquals("pill·carta·tejas", PanelLayers.logOf(dirty))
        assertEquals("panel 6 ms (pill·carta·tejas)", PanelLayers.frameLog(6, dirty))
    }

    /** A section the panel does not know is not a section: the order is the whole set. */
    @Test
    fun `the order is the whole set of sections`() {
        assertEquals(14, PanelLayers.ORDER.size)
        assertEquals(PanelLayers.ORDER.toSet().size, PanelLayers.ORDER.size)
        assertTrue(PanelLayers.GEOMETRY.all { it in PanelLayers.ORDER })
    }

    /** **La carta de telemetría paga su propia sección** (A35): una lectura nueva de la batería, una bandera de
     *  Ajustes, o una fila que pasa a `sin dato` repintan la carta y su altura (la banda de abajo), y **sólo**
     *  esa sección. */
    @Test
    fun `the telemetry card pays its own section`() {
        val batteryUp = base.copy(battery = "86 %")
        assertEquals(setOf(PanelLayers.TELEMETRY), PanelLayers.dirtySections(base, batteryUp))
        val flagOff = base.copy(telemetryFlags = "Bat Comb")
        assertEquals(setOf(PanelLayers.TELEMETRY), PanelLayers.dirtySections(base, flagOff))
        val rangeArrives = base.copy(range = "142 km")
        assertEquals(setOf(PanelLayers.TELEMETRY), PanelLayers.dirtySections(base, rangeArrives))
        // La carta es geometría: su altura medida es la banda de abajo, así que la panel paga measure + layout.
        assertTrue(PanelLayers.TELEMETRY in PanelLayers.GEOMETRY)
        // Un temblor que no cambia la lectura pintada no repinta.
        assertEquals(emptySet<String>(), PanelLayers.dirtySections(base, base.copy(battery = "87 %")))
    }

    /** **El banner de autonomía paga su propia sección** (Todo T1.3): la firma es el texto que la carta
     *  pinta (`rangeBanner`), así que un aviso que se enciende, se apaga o cambia sus km repinta sólo
     *  el banner; el latido de la GPS y la lectura de autonomía de la carta de telemetría no lo tocan. */
    @Test
    fun `the range banner pays its own section`() {
        val warn = base.copy(rangeBanner = "Repostaje: faltan 180 km")
        assertEquals(setOf(PanelLayers.RANGE), PanelLayers.dirtySections(base, warn))
        // El banner se apaga: el texto vacío también es un cambio pintado.
        assertEquals(setOf(PanelLayers.RANGE), PanelLayers.dirtySections(warn, base))
        // Un aviso que cambia sus km (otro texto) repinta el banner.
        assertEquals(
            setOf(PanelLayers.RANGE),
            PanelLayers.dirtySections(warn, base.copy(rangeBanner = "Repostaje: faltan 170 km")),
        )
        // El banner es geometría: su altura medida cambia el stack de arriba a la izquierda.
        assertTrue(PanelLayers.RANGE in PanelLayers.GEOMETRY)
        // Un latido de GPS no toca el banner, y una lectura de autonomía de la carta de telemetría
        // tampoco: son secciones distintas (la firma es la lectura que cada carta pinta).
        assertEquals(setOf(PanelLayers.BAR), PanelLayers.dirtySections(base, base.copy(kmNow = 1.2)))
        assertEquals(
            setOf(PanelLayers.TELEMETRY),
            PanelLayers.dirtySections(base, base.copy(range = "142 km")),
        )
    }

    /** **El aviso del tiempo en ruta paga su propia sección** (Todo T1.4): la firma es el texto que
     *  pintan la carta y la TFT (`weatherWarning`), así que un aviso que se enciende, se apaga o cambia
     *  sus km repinta sólo `tiempo`; el latido de la GPS no lo toca. */
    @Test
    fun `the weather warning pays its own section`() {
        val warn = base.copy(weatherWarning = "lluvia en km 40 · 14:30")
        assertEquals(setOf(PanelLayers.WEATHER), PanelLayers.dirtySections(base, warn))
        // El aviso se apaga: el texto vacío también es un cambio pintado.
        assertEquals(setOf(PanelLayers.WEATHER), PanelLayers.dirtySections(warn, base))
        // Un aviso que cambia sus km (otro texto) repinta `tiempo`.
        assertEquals(
            setOf(PanelLayers.WEATHER),
            PanelLayers.dirtySections(warn, base.copy(weatherWarning = "viento en km 70 · 16:10")),
        )
        // El aviso es geometría: su altura medida cambia el stack de arriba a la izquierda.
        assertTrue(PanelLayers.WEATHER in PanelLayers.GEOMETRY)
        // Un latido de GPS no toca el aviso del tiempo (secciones distintas).
        assertEquals(setOf(PanelLayers.BAR), PanelLayers.dirtySections(base, base.copy(kmNow = 1.2)))
    }

    /** **El aviso AEMET en ruta paga su propia sección** (Todo Fase D, D2): la firma es el texto que
     *  pintan la carta y la TFT (`aemetWarning`), así que un aviso que se enciende, se apaga o cambia
     *  repinta sólo `avisos`; el latido de la GPS no lo toca. */
    @Test
    fun `the aemet warning pays its own section`() {
        val warn = base.copy(aemetWarning = "Aviso de costeros de nivel amarillo. Costa - Ampurdán · hasta 18:00")
        assertEquals(setOf(PanelLayers.AEMET), PanelLayers.dirtySections(base, warn))
        // El aviso se apaga: el texto vacío también es un cambio pintado.
        assertEquals(setOf(PanelLayers.AEMET), PanelLayers.dirtySections(warn, base))
        // Un aviso que cambia (otro fenómeno) repinta `avisos`.
        assertEquals(
            setOf(PanelLayers.AEMET),
            PanelLayers.dirtySections(warn, base.copy(aemetWarning = "Aviso naranja por viento en Girona")),
        )
        // El aviso es geometría: su altura medida cambia el stack de arriba a la izquierda.
        assertTrue(PanelLayers.AEMET in PanelLayers.GEOMETRY)
        // Un latido de GPS no toca el aviso AEMET (secciones distintas).
        assertEquals(setOf(PanelLayers.BAR), PanelLayers.dirtySections(base, base.copy(kmNow = 1.2)))
    }

    /** **El rumbo a la siguiente parada paga su propia sección** (Todo T2.1): la firma es el texto que
     *  pintan la carta y la TFT (`waypoint`, vacío si no hay parada), así que un rumbo que llega, se
     *  apaga o cambia sus km repinta sólo `rumbo`; el latido de la GPS no lo toca. */
    @Test
    fun `the waypoint readout pays its own section`() {
        val wp = base.copy(waypoint = "CAP 235° · 4,2 km")
        assertEquals(setOf(PanelLayers.WAYPOINT), PanelLayers.dirtySections(base, wp))
        // El rumbo se apaga (llega la parada): el texto vacío también es un cambio pintado.
        assertEquals(setOf(PanelLayers.WAYPOINT), PanelLayers.dirtySections(wp, base))
        // Un rumbo que cambia sus km (otro texto) repinta `rumbo`.
        assertEquals(
            setOf(PanelLayers.WAYPOINT),
            PanelLayers.dirtySections(wp, base.copy(waypoint = "CAP 240° · 3,8 km")),
        )
        // El rumbo es geometría: su altura medida cambia el stack de arriba a la izquierda.
        assertTrue(PanelLayers.WAYPOINT in PanelLayers.GEOMETRY)
        // Un latido de GPS no toca el rumbo (secciones distintas).
        assertEquals(setOf(PanelLayers.BAR), PanelLayers.dirtySections(base, base.copy(kmNow = 1.2)))
    }

    /** **Los parciales A/B pagan la carta de telemetría** (Todo T2.1): la firma es la etiqueta que la
     *  carta pinta (`partialA`/`partialB`, vacía si su fila está apagada), así que acumulan y repintan
     *  sólo la carta; el latido de la GPS no los toca. */
    @Test
    fun `the partial rows pay the telemetry card`() {
        val accruing = base.copy(partialA = "12,3 km")
        assertEquals(setOf(PanelLayers.TELEMETRY), PanelLayers.dirtySections(base, accruing))
        // Acumulan: otra lectura (otro km) repinta la carta.
        assertEquals(
            setOf(PanelLayers.TELEMETRY),
            PanelLayers.dirtySections(accruing, base.copy(partialA = "12,4 km")),
        )
        // El parcial B también paga su propia lectura.
        assertEquals(
            setOf(PanelLayers.TELEMETRY),
            PanelLayers.dirtySections(base, base.copy(partialB = "3,1 km")),
        )
        // Fila apagada: la firma es vacía, así que una lectura cruda que no se pinta no ensucia nada.
        assertEquals(emptySet<String>(), PanelLayers.dirtySections(base, base.copy(partialA = "")))
        // Un latido de GPS no toca los parciales (secciones distintas).
        assertEquals(setOf(PanelLayers.BAR), PanelLayers.dirtySections(base, base.copy(kmNow = 1.2)))
    }

    /** **El odómetro y la presión pagan la carta de telemetría** (Todo T2.4): la firma del odómetro
     *  es la etiqueta que la carta pinta (vacía si su fila está apagada) y la de la presión es la
     *  fila entera (`Presión 33`, vacía si la cabecera no reporta > 0); así que una lectura nueva
     *  repinta sólo la carta, y un dato que la carta no pinta no ensucia nada. */
    @Test
    fun `the odometer and tire rows pay the telemetry card`() {
        val odoUp = base.copy(odo = "457,0 km")
        assertEquals(setOf(PanelLayers.TELEMETRY), PanelLayers.dirtySections(base, odoUp))
        // El odómetro avanza (otra lectura pintada) repinta la carta.
        assertEquals(
            setOf(PanelLayers.TELEMETRY),
            PanelLayers.dirtySections(odoUp, base.copy(odo = "458,0 km")),
        )
        // Fila apagada: la firma es vacía, así que una lectura cruda que no se pinta no ensucia nada.
        assertEquals(emptySet<String>(), PanelLayers.dirtySections(base, base.copy(odo = "")))
        // La presión: la fila sólo existe con valor > 0 (medido en campo: `tire_pressure` llega a
        // 0). Cuando llega repinta la carta, y cuando se apaga (vuelve a 0) también: el texto
        // vacío es un cambio pintado, igual que `rangeBanner`/`waypoint`.
        val tireUp = base.copy(tire = "Presión 33")
        assertEquals(setOf(PanelLayers.TELEMETRY), PanelLayers.dirtySections(base, tireUp))
        assertEquals(setOf(PanelLayers.TELEMETRY), PanelLayers.dirtySections(tireUp, base))
        // Un latido de GPS no toca la carta de telemetría (secciones distintas).
        assertEquals(setOf(PanelLayers.BAR), PanelLayers.dirtySections(base, base.copy(kmNow = 1.2)))
    }

    /** **La segunda mitad del coste** (`tmp/bench/2026-11-27-bank6/`: `panel 17 ms ninguna`): la pasada de
     *  secciones no tenía nada que reconstruir y la capa se repintaba entera porque una vista se
     *  invalidó a sí misma (la barra, el ripple del anillo, el foco de un chip). La unión de los rects
     *  sucios es el clip del pintado, y una lista vacía no paga pintado.
     */
    @Test
    fun `the union of dirty rects is the clip, and nothing dirty pays no draw`() {
        // IntArray se compara por contenido (una lista), no por identidad de la array.
        assertEquals(null, PanelLayers.union(emptyList()))
        assertEquals(listOf(10, 20, 40, 30), PanelLayers.union(listOf(intArrayOf(10, 20, 40, 30)))?.toList())
        val bar = intArrayOf(0, 700, 300, 720)
        val ring = intArrayOf(280, 500, 320, 540)
        val u = PanelLayers.union(listOf(bar, ring))
        assertEquals(listOf(0, 500, 320, 720), u?.toList())
        assertEquals("clip 320x220", PanelLayers.clipLog(u))
        assertEquals("sin capa", PanelLayers.clipLog(null))
        // Un rect vacio (un child que se ha ido) no ensucia la capa.
        assertEquals(
            listOf(0, 700, 300, 720),
            PanelLayers.union(listOf(bar, intArrayOf(5, 5, 5, 5)))?.toList(),
        )
    }
}
