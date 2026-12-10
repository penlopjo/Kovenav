package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.KoveRuntime
import es.penlopjo.kovenav.core.KoveState
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.core.RouteFamily
import es.penlopjo.kovenav.kove.BleBonds
import es.penlopjo.kovenav.wifi.WifiNetwork
import es.penlopjo.kovenav.core.RouteType
import es.penlopjo.kovenav.core.RouteVariant
import es.penlopjo.kovenav.kove.RemoteControlManager
import es.penlopjo.kovenav.core.escapePanels
import es.penlopjo.kovenav.ui.Prediction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The focus ring of the QXS-001, checked on the JVM (see [RemoteUiFocus]).
 *
 * These are the rules the rider feels with gloves on the handlebar, and they are the ones
 * that broke in the field (measured on the phone, `modo UI: la app aún no registra controles
 * en pantalla` while the map screen was full of chips, and `●` pressed tiles of the main
 * menu that were behind the map):
 *
 * - ▲▼◀▶ move to the **nearest** control in the pressed direction, with the axis the move
 *   travels counting double, so a chip row above wins over a chip far to the side, and ◀▶
 *   walk the row the rider is on;
 * - at the edge of a row the ring **stays** (no wrap, no jump to a far control), which is
 *   what the last chip of a row feels like;
 * - the ring presses what is on screen: covering a screen takes its controls out of the
 *   list, so `●` cannot fire a control nobody sees;
 * - `●` runs the lambda that was **last** registered for the key, not the first one: the
 *   layout pass and the recomposition of a toggle chip re-register the same control, and a
 *   stale lambda writes the toggle with the value from before the press (Tráfico ON, ringed,
 *   press → the panel answers no change).
 *
 * And the two-screen rules, the ones the phone cannot be tested on (the panel window is a
 * view tree on a virtual display, so its bounds are not a Compose measurement):
 *
 * - the ring is a **key**, not a position, so the same key is drawn on the phone chip and on
 *   the panel chip: one ring, two screens;
 * - ▲▼◀▶ walk the bounds of the **active owner only** (the phone is ≈1080 px wide, the panel
 *   600 px wide, and mixing the two lists jumps between screens);
 * - `●` fires the active owner's lambda;
 * - when the phone sleeps, the key the rider had is **kept** if the panel draws it, and lands
 *   on the first control of the panel when it does not.
 *
 * - `● doble` is the arrow atrás of **the screen in front**: the door runs on the owner that is
 *   active, and the root answers in the log (see the escape door tests).
 *
 * And the **visible rect** rule (P2 of `TODO-mando-ui.md`): being composed is not being drawn.
 * The phone's layers panel is `heightIn` + `verticalScroll`, which composes every child, and the
 * Kove panel draws inside `Clip` containers and inside the band the HUD leaves free (128 px for
 * the turn arrow, 256 px for the bike data). A control registered at bounds the rider cannot see
 * is a dead button: the ring lands on it, `●` presses it, and nothing answers on screen. The two
 * screens cut their controls by the window that clips them, and [RemoteUiFocus.register] refuses a
 * rect with no area, so the ring only walks what is drawn.
 */
class RemoteUiRingTest {

    @Before
    fun cleanRing() {
        RemoteUiFocus.clear()
        RemoteUiFocus.activeOwner.value = "map"
        // The doors are per owner, and a test that registers one must not leak into the next.
        RemoteUiFocus.unregisterEscape("main")
        RemoteUiFocus.unregisterEscape("map")
        RemoteUiFocus.unregisterEscape(RemoteUiFocus.OWNER_TFT)
    }

    private val presses = mutableListOf<String>()

    private fun chip(owner: String, key: String, left: Float, top: Float, right: Float, bottom: Float) {
        RemoteUiFocus.register(
            RemoteUiFocus.Target(owner, key, key, left, top, right, bottom) { presses.add("$owner::$key") },
        )
    }

    private fun focused(): String? = RemoteUiFocus.focused.value

    /** The chip row of paradas under the pill, as the phone lays it out. */
    private fun fixtureRow() {
        chip("map", "pill", 0f, 20f, 300f, 70f)
        chip("map", "Gasolinera", 0f, 100f, 40f, 140f)
        chip("map", "Taller", 50f, 100f, 90f, 140f)
        chip("map", "Comida", 100f, 100f, 140f, 140f)
    }

    @Test
    fun theRingStartsOnTheFirstControlThatIsDrawn() {
        fixtureRow()
        assertEquals("pill", focused())
    }

    @Test
    fun asleepScreenKeepsTheMenuRingAndItsFocus() {
        // The rider rings a menu tile, sleeps the phone and presses ●: the stop rule keeps the
        // ring, so the tile still answers and the ring keeps its focus. That focus is the ring's
        // memory — waking the screen must bring the ring back to the tile they left it on
        // (field 2026-12-09: the stop dropped the ring and ● answered "no hay controles").
        RemoteUiFocus.activeOwner.value = "main"
        chip("main", "buscar", 0f, 0f, 300f, 80f)
        chip("main", "mapa", 0f, 100f, 300f, 180f)
        RemoteUiFocus.moveDown()
        assertEquals("mapa", focused())
        assertFalse(RemoteUiFocus.dropRingOnStop(screenInteractive = false))
        assertEquals("mapa", focused())
        assertEquals(2, RemoteUiFocus.activeTargets().size)
    }

    @Test
    fun coveringScreenReleasesTheMenuRingOnTheStop() {
        // The route card (or another app) covers the menu with the screen on: the stop rule drops
        // the menu ring and the focus leaves with it, so ● cannot press a tile hidden behind it.
        RemoteUiFocus.activeOwner.value = "main"
        chip("main", "buscar", 0f, 0f, 300f, 80f)
        assertTrue(RemoteUiFocus.dropRingOnStop(screenInteractive = true))
        RemoteUiFocus.dropOwner("main")
        assertNull(focused())
    }

    @Test
    fun asleepScreenKeepsTheMapRingAndItsBackDoor() {
        // El rider anilla una teja del mapa, apaga la pantalla y pulsa ●: la regla del stop
        // conserva el anillo DEL MAPA y su atrás (● doble), así la teja sigue respondiendo y el
        // foco se guarda (campo 2026-12-09: el stop del mapa mataba el anillo y con la pantalla
        // apagada el mando no respondía en el mapa; el menú se arregló en a8f4614, el mapa sigue).
        RemoteUiFocus.activeOwner.value = "map"
        chip("map", "pill", 0f, 20f, 300f, 70f)
        var backDoor = 0
        RemoteUiFocus.registerEscape("map") { backDoor += 1; true }
        assertFalse(RemoteUiFocus.releaseScreenOnStop("map", screenInteractive = false))
        // El anillo sigue: la teja está y mantiene el foco.
        assertEquals(1, RemoteUiFocus.activeTargets().size)
        assertEquals("pill", focused())
        // ● doble tiene puerta todavía: el escape NO se unregistera.
        assertTrue(RemoteUiFocus.escape("● doble"))
        assertEquals(1, backDoor)
    }

    @Test
    fun coveringScreenReleasesTheMapRingAndItsBackDoor() {
        // La carta de ruta (u otra app) cubre el mapa con la pantalla encendida: la regla del stop
        // suelta el anillo Y el atrás del mapa, para que ● no pulse una teja que queda detrás y el
        // mapa no cierre un panel que el rider no está mirando.
        RemoteUiFocus.activeOwner.value = "map"
        chip("map", "pill", 0f, 20f, 300f, 70f)
        RemoteUiFocus.registerEscape("map") { true }
        assertTrue(RemoteUiFocus.releaseScreenOnStop("map", screenInteractive = true))
        assertNull(focused())
        // ● doble ya no tiene puerta en el mapa:
        assertFalse(RemoteUiFocus.escape("● doble"))
    }

    @Test
    fun tftTilesPageBeforeMovingToAnotherControlBelow() {
        val owner = RemoteUiFocus.OWNER_TFT
        RemoteUiFocus.activeOwner.value = owner
        chip(owner, "first", 500f, 130f, 550f, 180f)
        chip(owner, "last", 500f, 190f, 550f, 240f)
        chip(owner, "other", 100f, 300f, 150f, 350f)
        var page = 0
        val rows = listOf(listOf("first"), listOf("last"), listOf("stop"))
        RemoteUiFocus.registerViewport(RemoteUiFocus.Viewport(
            owner, RemoteUiKeys.SECTION_TFT_TILES, "tejas", 500f, 130f, 550f, 240f,
            onScroll = { row, _ -> if (row > 0 && page == 0) { page++; true } else false },
            keyAt = { key, row, _ -> RemoteUiFocus.keyUnderRing(rows, key, row) },
        ))
        RemoteUiFocus.moveDown()
        assertEquals("last", focused())
        RemoteUiFocus.moveDown()
        assertEquals(1, page)
        assertEquals("stop", focused())
    }

    @Test
    fun leftRightWalkTheRowTheRiderIsOn() {
        fixtureRow()
        RemoteUiFocus.moveDown() // lands on the chip row
        assertEquals("Gasolinera", focused())
        RemoteUiFocus.moveRight()
        assertEquals("Taller", focused())
        RemoteUiFocus.moveRight()
        assertEquals("Comida", focused())
        // The last chip of the row: there is nothing to the right, the ring stays, so the
        // rider reads the edge of the row instead of a jump to another control.
        RemoteUiFocus.moveRight()
        assertEquals("Comida", focused())
        RemoteUiFocus.moveLeft()
        assertEquals("Taller", focused())
    }

    @Test
    fun upJumpsToTheNearestControlAboveNotToAFarOneOnTheSide() {
        fixtureRow()
        chip("map", "Parking", 10f, 60f, 50f, 90f) // same column, one row up
        RemoteUiFocus.moveDown()
        RemoteUiFocus.moveRight() // Taller
        assertEquals("Taller", focused())
        RemoteUiFocus.moveUp()
        // The travel axis counts double: Parking (dy 45, dx 10) beats the pill (dy 75,
        // dx 130), so ▲ from a chip row goes to the row above.
        assertEquals("Parking", focused())
    }

    @Test
    fun centerRunsTheActionOfTheRingedControl() {
        fixtureRow()
        RemoteUiFocus.moveDown()
        RemoteUiFocus.moveRight()
        RemoteUiFocus.activate()
        // The row press, not a press of the screen: `●` fires the chip the ring is on.
        assertEquals(listOf("map::Taller"), presses)
    }

    @Test
    fun awideControlAboveDoesNotStealAHorizontalMove() {
        fixtureRow()
        RemoteUiFocus.moveDown()
        RemoteUiFocus.moveRight()
        RemoteUiFocus.moveRight()
        assertEquals("Comida", focused())
        // The pill (0..300 px) is **above**, not in front of the last chip (100..140 px):
        // ▶ stays at the end of the row, which is what the rider reads as the edge. Without
        // the span rule, the pill's center (150) is to the right of the chip's (120) and ▶
        // leaves the row.
        RemoteUiFocus.moveRight()
        assertEquals("Comida", focused())
    }

    @Test
    fun centerRunsTheLambdaThatWasLastRegisteredForTheKey() {
        var press = 0
        RemoteUiFocus.register(
            RemoteUiFocus.Target("map", "traffic", "Tráfico", 0f, 100f, 44f, 144f) { press += 1 },
        )
        // The recomposition re-registers the same control with the new lambda: the bounds did
        // not change, so the key is replaced **in place**, not appended (an appended copy would
        // make `●` press the stale lambda and the ring walk the same tile twice).
        RemoteUiFocus.register(
            RemoteUiFocus.Target("map", "traffic", "Tráfico", 0f, 100f, 44f, 144f) { press += 10 },
        )
        RemoteUiFocus.activate()
        assertEquals(10, press)
        // One entry, not two: there is nothing to the sides, so the ring does not move.
        RemoteUiFocus.moveRight()
        RemoteUiFocus.moveLeft()
        assertEquals("traffic", focused())
        RemoteUiFocus.unregister("map", "traffic")
        assertNull(focused())
    }

    @Test
    fun coveringAScreenTakesItsControlsOutOfTheRing() {
        // The rider is on the menu: the map is behind, so its chips are not in the ring, and
        // ▲▼◀▶ cannot walk them (the ring walks the active owner's list only).
        RemoteUiFocus.activeOwner.value = "main"
        chip("main", "Conexión", 0f, 300f, 300f, 360f)
        RemoteUiFocus.moveDown()
        assertEquals("Conexión", focused())
        // The rider goes to the map: the menu is covered, so its tiles leave the ring and the
        // ring lands on what is left, exactly the screen the rider is looking at.
        fixtureRow()
        RemoteUiFocus.dropOwner("main")
        RemoteUiFocus.activeOwner.value = "map"
        RemoteUiFocus.normalize()
        assertEquals("pill", focused())
        // The menu tiles are gone: ▲ from the pill stays on the pill, it cannot jump to a
        // hidden tile of the screen that is behind.
        RemoteUiFocus.moveUp()
        assertEquals("pill", focused())
    }

    @Test
    fun theRingIsEmptyWhenNothingIsRegistered() {
        assertNull(focused())
        RemoteUiFocus.moveUp()
        RemoteUiFocus.activate()
        assertNull(focused())
    }

    @Test
    fun enteringUiModeDrawsTheRingOnTheFirstControlAndNamesIt() {
        fixtureRow()
        // The ring is not drawn on anything (the mode line in the field named no control).
        RemoteUiFocus.focused.value = null
        RemoteUiFocus.ringTheFirst()
        assertEquals("pill", focused())
        assertTrue(KoveLog.dump().contains("modo UI: anillo en pill"))
    }

    @Test
    fun theRemoteStartsInUiModeBecauseTheRingIsTheDefault() {
        // With gloves, the ring is what the rider uses (pill, results, route card), and the
        // zoom lives inside the ring as the `+` / `−` tiles. `●` long goes to modo mapa.
        assertEquals(RemoteControlManager.Mode.UI, RemoteControlManager.mode.value)
    }

    /** The two map modes (mapa(zoom), mapa(paneo)) only exist **on the screens that show a
     *  map**: the phone's mapa and the panel with the phone asleep (the panel *is* the map
     *  seen from the bike). On the menu or with no screen in front the remote is always the
     *  ring and `● long` does not change the mode — the door refuses it (see
     *  `RemoteControlManager.switchMode`), these are the rules the gate asks). */
    @Test
    fun theMapModesExistOnlyOnTheScreensThatShowAMap() {
        // The screen-in-front rule of the gate, screen by screen.
        assertTrue(RemoteControlManager.mapScreenOf("map"))
        assertTrue(RemoteControlManager.mapScreenOf(RemoteUiFocus.OWNER_TFT))
        assertFalse(RemoteControlManager.mapScreenOf("main"))
        assertFalse(RemoteControlManager.mapScreenOf(""))
        // The cycle `● long` applies on those screens (the door refuses it on the others,
        // and a refused press leaves the mode **as it was**: the rider who pans, closes
        // the map and opens it again gets the same paneo, the ring only answers dead).
        assertEquals(RemoteControlManager.Mode.MAP_ZOOM, RemoteControlManager.nextMode(RemoteControlManager.Mode.UI))
        assertEquals(RemoteControlManager.Mode.MAP_PAN, RemoteControlManager.nextMode(RemoteControlManager.Mode.MAP_ZOOM))
        assertEquals(RemoteControlManager.Mode.UI, RemoteControlManager.nextMode(RemoteControlManager.Mode.MAP_PAN))
        // The ring is live where the ring lives: not on a map screen in modo mapa (▲▼◀▶
        // are the camera there), and **live on the menu with a map mode set** (the map
        // mode does not exist there, so the rider is in the ring and the border says
        // the truth).
        assertFalse(RemoteControlManager.ringLive(RemoteControlManager.Mode.MAP_PAN, "map"))
        assertFalse(RemoteControlManager.ringLive(RemoteControlManager.Mode.MAP_PAN, RemoteUiFocus.OWNER_TFT))
        assertTrue(RemoteControlManager.ringLive(RemoteControlManager.Mode.MAP_PAN, "main"))
        assertTrue(RemoteControlManager.ringLive(RemoteControlManager.Mode.MAP_PAN, ""))
        assertTrue(RemoteControlManager.ringLive(RemoteControlManager.Mode.UI, "map"))
        // Leave the default mode and the map screen in front, so the tests that follow
        // read the ring mode they expect (see [theRemoteStartsInUiModeBecauseTheRingIsTheDefault]).
        RemoteControlManager.startMode(RemoteControlManager.Mode.UI)
        RemoteUiFocus.activeOwner.value = "map"
    }

    @Test
    fun thePressNamesTheControlItFired() {
        fixtureRow()
        RemoteUiFocus.moveDown()
        RemoteUiFocus.moveRight()
        RemoteUiFocus.activate()
        // The rider reads this log in the field: it has to say which chip `●` pressed, and on
        // which screen, because the phone and the panel can be ringed at the same time.
        assertTrue(KoveLog.dump().contains("modo UI: ● acciona Taller (mapa del móvil)"))
    }

    // ------------------------------------------------------------- two screens

    /** The panel draws the same cards as the phone, in its own 600 px geometry. */
    private fun panelRow() {
        chip("tft", "pill", 0f, 20f, 260f, 60f)
        chip("tft", "Gasolinera", 0f, 80f, 40f, 110f)
        chip("tft", "Taller", 45f, 80f, 85f, 110f)
        chip("tft", "Comida", 90f, 80f, 130f, 110f)
    }

    @Test
    fun oneKeyDrawsTheRingOnThePhoneAndOnThePanel() {
        fixtureRow()
        panelRow()
        RemoteUiFocus.moveDown()
        RemoteUiFocus.moveRight()
        assertEquals("Taller", focused())
        // The ring is the key, so the phone chip and the panel chip of the same word are both
        // ringed: the rider reads the ring on the bike screen while looking at the phone.
        assertEquals("Taller", RemoteUiFocus.labelOf("Taller"))
        // The active owner is the phone, so the walk is measured on the phone bounds (the panel
        // chip of `Comida` is at 90 px, the phone's at 100 px): the two geometries never mix.
        RemoteUiFocus.activeOwner.value = "map"
        RemoteUiFocus.moveRight()
        assertEquals("Comida", focused())
    }

    @Test
    fun thePanelTakesTheRingWhenThePhoneSleepsAndKeepsTheKey() {
        fixtureRow()
        panelRow()
        RemoteUiFocus.moveDown()
        RemoteUiFocus.moveRight()
        assertEquals("Taller", focused())
        // The phone sleeps: the screen-off gate gives the ring to the panel **first** (the
        // receiver fires before the activity's `onStop` drops the phone's controls), and the
        // ring keeps the **same key** the rider had on the phone, because the panel draws it.
        RemoteUiFocus.activeOwner.value = RemoteUiFocus.OWNER_TFT
        RemoteUiFocus.normalize()
        assertEquals("Taller", focused())
        RemoteUiFocus.dropOwner("map")
        RemoteUiFocus.normalize()
        assertEquals("Taller", focused())
        RemoteUiFocus.activate()
        // `●` fires the panel's lambda, not the phone's, and the log line names the screen.
        assertEquals(listOf("tft::Taller"), presses)
        assertTrue(KoveLog.dump().contains("modo UI: ● acciona Taller (pantalla de la moto)"))
        // ▲▼◀▶ now walk the panel geometry: from the panel `Taller` (45..85) ▶ goes to the
        // panel `Comida` (90), not to a phone chip.
        RemoteUiFocus.moveRight()
        assertEquals("Comida", focused())
    }

    @Test
    fun aKeyTheNewScreenDoesNotDrawLandsOnItsFirstControl() {
        fixtureRow()
        chip("tft", "pill", 0f, 20f, 260f, 60f)
        chip("tft", "Tráfico", 0f, 80f, 40f, 110f)
        RemoteUiFocus.moveDown()
        RemoteUiFocus.moveRight()
        assertEquals("Taller", focused())
        RemoteUiFocus.activeOwner.value = RemoteUiFocus.OWNER_TFT
        RemoteUiFocus.normalize()
        RemoteUiFocus.dropOwner("map")
        RemoteUiFocus.normalize()
        // The panel has no `Taller` chip: the ring lands on the first control of the panel, so
        // the rider sees a ringed control at once, not a ring on nothing.
        assertEquals("pill", focused())
    }

    @Test
    fun theRingOfASleepingScreenCannotPressWhatIsNotDrawn() {
        fixtureRow()
        RemoteUiFocus.activeOwner.value = RemoteUiFocus.OWNER_TFT
        RemoteUiFocus.moveDown()
        // With the phone awake and the panel owner active, the panel has no controls: the log
        // line says the truth, and the ring does not fire a phone chip.
        assertTrue(KoveLog.dump().contains("modo UI: pantalla de la moto no registra controles en pantalla"))
        RemoteUiFocus.activate()
        assertTrue(presses.isEmpty())
        assertTrue(KoveLog.dump().contains("modo UI: no hay controles que accionar en pantalla"))
    }

    // -------------------------------------------------------------- the scroll door
    //
    // A control is in the ring only while it is composed, so a lazy section gives the ring the
    // rows inside its viewport and keeps the rows outside out. The press of a direction with no
    // control is the rider's request to bring them in, and the section that answers is the one
    // that contains the ringed control (measured: the 11 quick chips and the phone composing ~5,
    // with `Farmacia`, `Parking` and the `✕` que cierra unreachable, see `TODO-mando-ui.md` P1).

    private val scrolls = mutableListOf<String>()

    /** A section with [pages] pages: `onScroll` moves one page and says whether it moved, which
     *  is exactly the contract a `LazyListState` and a panel page window have to answer. [rows]
     *  is the section in list order (the same builders the two screens call), so the fixture
     *  answers with the row that arrives **under the ring**. [vertical] is the axis of the
     *  section: a horizontal row ignores ▲▼ and a vertical list ignores ◀▶, so the press of a
     *  direction the section does not run answers `no hay nada más en esa dirección`.
     */
    private fun section(
        owner: String,
        key: String,
        label: String,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        pages: Int,
        vertical: Boolean = true,
        rows: List<List<String>> = emptyList(),
    ) {
        var page = 0
        RemoteUiFocus.registerViewport(
            RemoteUiFocus.Viewport(
                owner = owner,
                key = key,
                label = label,
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                onScroll = { dRow, dCol ->
                    val d = if (vertical) dRow else dCol
                    if (d == 0) {
                        // The press is not on the axis of the section (▲ on a chips row): the
                        // section does not run in that direction, so it cannot bring rows in.
                        false
                    } else {
                        val next = page + d
                        if (next < 0 || next >= pages) {
                            false
                        } else {
                            page = next
                            scrolls.add("$key pág$page")
                            true
                        }
                    }
                },
                pageLabel = { "pág ${page + 1}/$pages" },
                keyAt = { fromKey, dRow, dCol ->
                    RemoteUiFocus.keyUnderRing(rows, fromKey, if (vertical) dRow else dCol)
                },
            )
        )
    }

    @Test
    fun theRingAtTheEdgeOfASectionScrollsItAndStaysOnItsKey() {
        section(
            "map", RemoteUiKeys.SECTION_CHIPS, "chips de paradas", 0f, 20f, 520f, 60f,
            pages = 3, vertical = false,
        )
        chip("map", "Gasolinera", 0f, 20f, 100f, 60f)
        chip("map", "Taller", 105f, 20f, 205f, 60f)
        chip("map", "Comida", 210f, 20f, 310f, 60f)
        RemoteUiFocus.moveRight()
        RemoteUiFocus.moveRight()
        assertEquals("Comida", focused())
        // ▶ on the last chip composed: no control to the right, so the row scrolls one page and
        // the ring stays where it is (the row that arrives under the ring is the row to read).
        RemoteUiFocus.moveRight()
        assertEquals("Comida", focused())
        assertEquals(listOf("chips pág1"), scrolls)
        assertTrue(KoveLog.dump().contains("modo UI: chips de paradas se desplaza a la derecha (pág 2/3)"))
    }

    @Test
    fun aSectionAtTheEndSaysTheTruthInsteadOfASilentPress() {
        // One page: every row fits, so ▼ at the edge has nothing to bring in, and the log line is
        // the honest one, not a silent press.
        section("map", RemoteUiKeys.SECTION_RESULTS, "resultados", 0f, 0f, 300f, 260f, pages = 1)
        chip("map", "res::P1", 0f, 200f, 300f, 260f)
        RemoteUiFocus.moveDown()
        assertTrue(scrolls.isEmpty())
        assertTrue(KoveLog.dump().contains("modo UI: no hay nada más en esa dirección"))
    }

    @Test
    fun theSectionThatScrollsIsTheOneTheRingIsIn() {
        // Two lists on the same screen, and the chips row is registered **first**: the section that
        // answers a press of a direction with no control is the one that **contains** the ringed
        // control, not the first registered.
        section(
            "map", RemoteUiKeys.SECTION_CHIPS, "chips de paradas", 320f, 100f, 520f, 140f,
            pages = 2, vertical = false,
        )
        section("map", RemoteUiKeys.SECTION_RESULTS, "resultados", 0f, 100f, 300f, 360f, pages = 2)
        chip("map", "Gasolinera", 320f, 100f, 420f, 140f) // inside the chips row
        chip("map", "res::P1", 0f, 300f, 300f, 360f) // inside the results, outside the chips row
        // ▶ from the chip: the chips row (horizontal, the axis it runs) scrolls, and the results
        // section is not touched because the ringed chip is not in it.
        RemoteUiFocus.moveRight()
        assertEquals(listOf("chips pág1"), scrolls)
        RemoteUiFocus.moveDown()
        assertEquals("res::P1", focused())
        // ▼ at the bottom row of the results: the row that arrives is brought in by the results
        // section, the one the ring is in.
        RemoteUiFocus.moveDown()
        assertEquals(listOf("chips pág1", "results pág1"), scrolls)
        RemoteUiFocus.moveDown()
        // The last page: no silent press.
        assertEquals(listOf("chips pág1", "results pág1"), scrolls)
        assertTrue(KoveLog.dump().contains("modo UI: no hay nada más en esa dirección"))
    }

    @Test
    fun aControlOutsideEverySectionCannotBeScrolled() {
        // The tile column is not a list: ▲ on the top tile has nothing to bring in, and the log
        // line stays the honest one.
        section("map", RemoteUiKeys.SECTION_RESULTS, "resultados", 0f, 100f, 300f, 360f, pages = 2)
        chip("map", RemoteUiKeys.TILE_ZOOM_IN, 320f, 0f, 360f, 44f)
        RemoteUiFocus.moveUp()
        assertTrue(scrolls.isEmpty())
        assertTrue(KoveLog.dump().contains("modo UI: no hay nada más en esa dirección"))
    }

    @Test
    fun theViewportOfASleepingScreenLeavesTheRingWithIt() {
        section(
            "map", RemoteUiKeys.SECTION_CHIPS, "chips de paradas", 0f, 0f, 520f, 60f,
            pages = 2, vertical = false,
        )
        chip("map", "Gasolinera", 0f, 0f, 100f, 60f)
        chip("map", "Taller", 105f, 0f, 205f, 60f)
        chip("map", "Comida", 210f, 0f, 310f, 60f)
        RemoteUiFocus.moveRight()
        RemoteUiFocus.moveRight()
        RemoteUiFocus.moveRight()
        assertEquals(listOf("chips pág1"), scrolls)
        // The ring stays on its key: the row that arrives under the ring is the row the rider
        // wants to read, and a row outside the chips has no key, so the ring does not move.
        assertEquals("Comida", focused())
        assertTrue(KoveLog.dump().contains("modo UI: chips de paradas se desplaza a la derecha (pág 2/2)"))
        // The phone sleeps: its viewports leave with its controls, so the ring cannot scroll a
        // list of a screen that is not in front.
        RemoteUiFocus.activeOwner.value = RemoteUiFocus.OWNER_TFT
        RemoteUiFocus.dropOwner("map")
        RemoteUiFocus.moveRight()
        // The chips page stays where it was: no new page moved, because the viewport of a screen
        // that is not in front is not a door.
        assertEquals(listOf("chips pág1"), scrolls)
        assertTrue(KoveLog.dump().contains("modo UI: pantalla de la moto no registra controles en pantalla"))
    }

    @Test
    fun theRingStaysOnItsKeyWhenTheLastPageIsAlreadyDrawn() {
        // One page: every row fits, so ▲▼ at the edge has nothing to bring in, and the log line
        // is the honest one, not a silent press.
        section("map", RemoteUiKeys.SECTION_RESULTS, "resultados", 0f, 0f, 300f, 260f, pages = 1)
        chip("map", RemoteUiKeys.resRow("P1"), 0f, 20f, 300f, 100f)
        RemoteUiFocus.moveDown()
        assertTrue(scrolls.isEmpty())
        assertEquals("res::P1", focused())
        assertTrue(KoveLog.dump().contains("modo UI: no hay nada más en esa dirección"))
    }

    @Test
    fun theRingLandsOnTheRowThatArrivesUnderIt() {
        val all = listOf(
            Prediction("P1", "Gasolinera", ""),
            Prediction("P2", "Taller", ""),
            Prediction("P3", "Comida", ""),
        )
        section(
            "map", RemoteUiKeys.SECTION_RESULTS, "resultados", 0f, 0f, 300f, 260f, pages = 2,
            rows = RemoteUiKeys.rowsOfResults(all, starRung = true),
        )
        // The window draws two rows; the third is outside, so it is not in the ring.
        chip("map", RemoteUiKeys.resRow("P1"), 0f, 20f, 300f, 100f)
        chip("map", RemoteUiKeys.resRow("P2"), 0f, 110f, 300f, 190f)
        RemoteUiFocus.moveDown()
        assertEquals("res::P2", focused())
        // ▼ on the last row of the window: there is no row composed below, so the window moves
        // and the ring lands on the row that arrives at its screen position.
        RemoteUiFocus.moveDown()
        assertEquals(listOf("results pág1"), scrolls)
        assertEquals("res::P3", focused())
        assertTrue(KoveLog.dump().contains("modo UI: resultados se desplaza abajo (pág 2/2)"))
    }

    @Test
    fun theRingKeepsTheGlyphOfTheRowThatArrives() {
        val route = listOf(
            Prediction("A", "A", ""),
            Prediction("B", "B", ""),
            Prediction("C", "C", ""),
            Prediction("D", "D", ""),
        )
        section(
            "map", RemoteUiKeys.SECTION_WAYPOINTS, "paradas", 0f, 0f, 300f, 200f, pages = 2,
            rows = RemoteUiKeys.rowsOfWaypoints(route),
        )
        // The window draws the two first rows: `▼ ✕` on the first (no `▲`), `▲ ▼ ✕` on the
        // second. The ring tracks a horizontal position, so the glyph that arrives is the one at
        // the same distance from the right edge: `✕` under `✕`, `▼` under `▼`.
        chip("map", RemoteUiKeys.wayDown("A"), 200f, 20f, 240f, 60f)
        chip("map", RemoteUiKeys.wayDel("A"), 245f, 20f, 285f, 60f)
        chip("map", RemoteUiKeys.wayUp("B"), 155f, 70f, 195f, 110f)
        chip("map", RemoteUiKeys.wayDown("B"), 200f, 70f, 240f, 110f)
        chip("map", RemoteUiKeys.wayDel("B"), 245f, 70f, 285f, 110f)
        RemoteUiFocus.moveDown()
        assertEquals("way-down::B", focused())
        RemoteUiFocus.moveRight()
        assertEquals("way-del::B", focused())
        RemoteUiFocus.moveDown()
        // `✕` of the last row of the window: the page moves, and the `✕` of the row that arrives
        // (row C, drawn as `▲ ▼ ✕`) lands under the ringed `✕`.
        assertEquals(listOf("waypoints pág1"), scrolls)
        assertEquals("way-del::C", focused())
    }

    @Test
    fun theRoutesRowsAreASectionAndTheRowThatArrivesLandsUnderTheRing() {
        // La carta de ruta (`Calcular` abre el bloque) pinta las **alternativas** de la familia, y la
        // ventana de la sección de la TFT pinta 2 filas: las filas de debajo la lista las compone y la
        // ventana no las dibuja, así que su clave no puede entrar en el anillo (el mismo agujero P2 que
        // cerró la tarjeta de capas, en la sección de las rutas). Las filas salen de
        // `RouteFamily.rowsOf`, el mismo modelo que leen el móvil y la carta pintada, y la clave es la
        // posición de la fila (`card/alt::<n>`), porque dos alternativas del mismo tipo tienen el mismo
        // nombre y una clave por tipo no las separa.
        val page = RemoteUiFocus.UiRect(0f, 0f, 180f, 80f)
        val variants = listOf(
            RouteVariant(RouteType.Fastest, 34200, 2460, "OK"),
            RouteVariant(RouteType.NoTollMotorways, 36100, 2380, "OK"),
            RouteVariant(RouteType.NoMotorways, 39800, 2890, "OK"),
            RouteVariant(RouteType.SecondaryRoads, 41200, 3100, "OK"),
        )
        val rows = RouteFamily.rowsOf(false, variants, null, -1)
        section(
            "map", RemoteUiKeys.sectionVariants(RemoteUiKeys.PREFIX_CARD), "filas de ruta",
            0f, 0f, 180f, 80f,
            pages = 2,
            rows = RemoteUiKeys.rowsOfAlts(RemoteUiKeys.PREFIX_CARD, rows),
        )
        chipIn("map", RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, 0), 0f, 0f, 170f, 38f, page)
        chipIn("map", RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, 1), 0f, 40f, 170f, 78f, page)
        // La tercera fila empieza más allá del borde de la ventana: la lista la compone, la ventana
        // no la dibuja, y su clave no entra en el anillo.
        chipIn("map", RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, 2), 0f, 82f, 170f, 120f, page)
        assertEquals(RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, 0), focused())
        RemoteUiFocus.moveDown()
        assertEquals(RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, 1), focused())
        // ▼ en la última fila que cabe en la ventana: no hay fila compuesta abajo, así que la sección
        // se desplaza y el anillo cae sobre la fila que llega a su posición.
        RemoteUiFocus.moveDown()
        assertEquals(listOf("card/variants pág1"), scrolls)
        assertEquals(RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, 2), focused())
        assertTrue(KoveLog.dump().contains("modo UI: filas de ruta se desplaza abajo (pág 2/2)"))
        // La ventana se ha desplazado: la fila que llega se compone dentro de la ventana, y `●` la
        // pulsa (la regla de `theRingCannotStayOnAKeyThatIsNoLongerDrawn`, en el bloque de rutas de la carta).
        chipIn("map", RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, 2), 0f, 0f, 170f, 38f, page)
        RemoteUiFocus.activate()
        assertEquals(listOf("map::card/alt::2"), presses)
    }

    // -------------------------------------------------------------- the visible rect
    //
    // P2 of `TODO-mando-ui.md`: two measured holes where a control was **composed** and never
    // **drawn** — the phone's layers panel (`heightIn(max = maxH)` + `verticalScroll`, which
    // composes every child, so the chips below the card measured bounds outside the visible card),
    // and the Kove panel (`Clip` containers, and the rows that overflow the card paint under the
    // Kove HUD strip: `topStrip` 128 px for the turn arrow, `bottomStrip` 256 px for the bike
    // data). Both screens register the rect the rider **sees**, and a key the window erases never
    // enters the ring.

    /** A control registered at the rect the rider sees, exactly as the phone's `remoteUiTarget`
     *  and the panel's `visibleInOverlay` compute it: the bounds cut by the window that clips them
     *  (the scroll container, the `Clip`, the strip band). A control the window erases is not
     *  registered, so the ring cannot land on it and `●` cannot press it. */
    private fun chipIn(
        owner: String,
        key: String,
        l: Float,
        t: Float,
        r: Float,
        b: Float,
        clip: RemoteUiFocus.UiRect,
    ) {
        val vis = RemoteUiFocus.visibleRect(RemoteUiFocus.UiRect(l, t, r, b), clip) ?: return
        RemoteUiFocus.register(
            RemoteUiFocus.Target(
                owner, key, key, vis.left, vis.top, vis.right, vis.bottom,
                { presses.add("$owner::$key") },
            ),
        )
    }

    @Test
    fun theRingSeesTheRectTheClipLeavesOnScreen() {
        val card = RemoteUiFocus.UiRect(0f, 100f, 300f, 300f)
        // A chip wholly inside the window keeps its rect.
        val inside = RemoteUiFocus.UiRect(10f, 120f, 60f, 160f)
        assertEquals(inside, RemoteUiFocus.visibleRect(inside, card))
        // A chip half out of the window is registered at the half the rider sees, so ▲▼◀▶ measure
        // the jump to the edge of the card, not to a point under it.
        val half = RemoteUiFocus.visibleRect(RemoteUiFocus.UiRect(10f, 280f, 60f, 340f), card)
        assertEquals(RemoteUiFocus.UiRect(10f, 280f, 60f, 300f), half)
        // A chip below the window has nothing drawn: no key, no ring, no press.
        assertNull(RemoteUiFocus.visibleRect(RemoteUiFocus.UiRect(10f, 340f, 60f, 380f), card))
        // A chip of zero area (the row measured before it is laid out) is nothing.
        assertNull(RemoteUiFocus.visibleRect(RemoteUiFocus.UiRect(10f, 10f, 10f, 10f), card))
    }

    @Test
    fun aChipClippedByTheLayersCardIsNotInTheRing() {
        // The layers panel measured by the field: the card is 200 px tall, and `verticalScroll`
        // composes the chips below it, which were registered and rung with bounds nobody sees.
        val card = RemoteUiFocus.UiRect(0f, 0f, 300f, 200f)
        chipIn("map", RemoteUiKeys.LAYERS_TRAFFIC, 0f, 20f, 44f, 64f, card)
        chipIn("map", RemoteUiKeys.LAYERS_VOICE, 50f, 20f, 94f, 64f, card)
        chipIn("map", RemoteUiKeys.LAYERS_NIGHT, 0f, 220f, 44f, 264f, card)
        // The ring starts on the drawn chip, ▶ walks the row that is drawn, and ▶ at its edge
        // stays: it cannot jump to the chip that is below the card.
        assertEquals(RemoteUiKeys.LAYERS_TRAFFIC, focused())
        RemoteUiFocus.moveRight()
        assertEquals(RemoteUiKeys.LAYERS_VOICE, focused())
        RemoteUiFocus.moveRight()
        assertEquals(RemoteUiKeys.LAYERS_VOICE, focused())
        RemoteUiFocus.moveDown()
        assertEquals(RemoteUiKeys.LAYERS_VOICE, focused())
        RemoteUiFocus.activate()
        // `●` presses the chip that is on screen, and never the `🌙` the rider cannot see.
        assertEquals(listOf("map::🔊"), presses)
    }

    @Test
    fun aKeyWithNoAreaIsNotRegisteredAtAll() {
        // A key measured at a 0 px rect is a control that is not drawn: the ring that lands on it
        // is the dead remote the rider reads, so `register` refuses it.
        RemoteUiFocus.register(
            RemoteUiFocus.Target("map", "traffic", "Tráfico", 10f, 10f, 10f, 10f) { presses.add("press") },
        )
        assertNull(focused())
        RemoteUiFocus.moveUp()
        RemoteUiFocus.moveDown()
        assertNull(focused())
        RemoteUiFocus.activate()
        assertTrue(presses.isEmpty())
    }

    @Test
    fun theRingCannotStayOnAKeyThatIsNoLongerDrawn() {
        // The window of the results list: 200 px tall, three rows of 90 px.
        val window = RemoteUiFocus.UiRect(0f, 0f, 300f, 200f)
        chipIn("map", RemoteUiKeys.resRow("P1"), 0f, 20f, 300f, 110f, window)
        chipIn("map", RemoteUiKeys.resRow("P2"), 0f, 114f, 300f, 200f, window)
        chipIn("map", RemoteUiKeys.resRow("P3"), 0f, 214f, 300f, 304f, window) // below the fold
        assertEquals("res::P1", focused())
        RemoteUiFocus.moveDown()
        assertEquals("res::P2", focused())
        // The list scrolls one row: P1 leaves the window (its rect is cut to nothing, so its key
        // leaves the ring), the rows shift by one, and P3 arrives at the bottom of the window.
        // The ring stays on its key (the door it is, see `keyUnderRing`), and ▼ from it lands on
        // the row that is drawn, not on a row below the fold.
        RemoteUiFocus.unregister("map", RemoteUiKeys.resRow("P1"))
        chipIn("map", RemoteUiKeys.resRow("P2"), 0f, 20f, 300f, 110f, window)
        chipIn("map", RemoteUiKeys.resRow("P3"), 0f, 114f, 300f, 200f, window)
        assertEquals("res::P2", focused())
        RemoteUiFocus.moveDown()
        assertEquals("res::P3", focused())
        RemoteUiFocus.activate()
        assertEquals(listOf("map::res::P3"), presses)
    }

    @Test
    fun theKoveStripsTakeTheRowsUnderTheDashboardOutOfTheRing() {
        // The band the rider can see on the panel: 600 px wide, from `topStrip` 128 px to
        // `1024 - bottomStrip` 768 px. The rows of the layers card that overflow the card land
        // under the bike data the Kove HUD paints on top of the video.
        RemoteUiFocus.activeOwner.value = RemoteUiFocus.OWNER_TFT
        val band = RemoteUiFocus.UiRect(0f, 128f, 600f, 768f)
        chipIn(RemoteUiFocus.OWNER_TFT, RemoteUiKeys.LAYERS_TRAFFIC, 12f, 700f, 120f, 744f, band)
        chipIn(RemoteUiFocus.OWNER_TFT, RemoteUiKeys.LAYERS_VOICE, 12f, 800f, 120f, 844f, band)
        assertEquals(RemoteUiKeys.LAYERS_TRAFFIC, focused())
        RemoteUiFocus.moveDown()
        // The row under the dashboard is not in the ring, so ▼ stays on the row the rider sees.
        assertEquals(RemoteUiKeys.LAYERS_TRAFFIC, focused())
        RemoteUiFocus.activate()
        assertEquals(listOf("tft::🚗"), presses)
    }

    @Test
    fun theMenuRootScrollTakesTheControlsBelowTheFoldOutOfTheRing() {
        // La raíz del menú es un `verticalScroll` y compone **todas** sus filas: los seis `Tile`,
        // los botones de Conexión, las filas de permisos y el registro debajo del pliegue tenían
        // bounds, y el anillo los registraba. La sección `menu` publica su ventana, y un control
        // cortado por ella no entra en el anillo, igual que un chip de la tarjeta de capas.
        // La raíz del menú vive en el owner `main` (el `RemoteUiScreen("main")` de MainActivity), así
        // que el anillo camina sus bounds y `●` firea sus lambda sólo cuando el menú está en frente.
        RemoteUiFocus.activeOwner.value = "main"
        val window = RemoteUiFocus.UiRect(0f, 0f, 360f, 640f)
        section("main", RemoteUiKeys.SECTION_MENU, "menú del móvil", 0f, 0f, 360f, 640f, pages = 3)
        chipIn("main", RemoteUiKeys.MAIN_CONNECT, 12f, 20f, 348f, 68f, window)
        // Media fila debajo del pliegue: se registra en la mitad que el rider ve.
        chipIn("main", RemoteUiKeys.MAIN_SHOW_MAP, 12f, 600f, 348f, 648f, window)
        // Entera debajo del pliegue: no entra.
        chipIn("main", RemoteUiKeys.MAIN_INVERT, 12f, 700f, 348f, 748f, window)
        assertEquals(RemoteUiKeys.MAIN_CONNECT, focused())
        RemoteUiFocus.moveDown()
        assertEquals(RemoteUiKeys.MAIN_SHOW_MAP, focused())
        RemoteUiFocus.moveDown()
        // No hay nada compuesto debajo: la raíz desplaza una fila de botones (el paso de 44 dp), y
        // el log dice que la puerta la hizo la sección, no un salto a un punto fuera de la pantalla.
        assertEquals(listOf("menu pág1"), scrolls)
        assertTrue(KoveLog.dump().contains("modo UI: menú del móvil se desplaza abajo (pág 2/3)"))
        RemoteUiFocus.activate()
        assertEquals(listOf("main::main-show-map"), presses)
    }

    @Test
    fun aSectionTheParentClipErasesLeavesItsRowsOutOfTheRing() {
        // The clips nest: the routes panel is a scroll section, and its alternatives list is a
        // section inside it. When the parent card erases the inner section, the section publishes
        // an empty rect, and every row of its lazy buffer is cut out of the ring.
        val card = RemoteUiFocus.UiRect(0f, 0f, 300f, 200f)
        assertNull(RemoteUiFocus.visibleRect(RemoteUiFocus.UiRect(0f, 300f, 300f, 420f), card))
        chipIn("map", RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, 1), 0f, 310f, 300f, 380f, RemoteUiFocus.UiRect(0f, 0f, 0f, 0f))
        assertNull(focused())
        RemoteUiFocus.activate()
        assertTrue(presses.isEmpty())
    }

    // -------------------------------------------------------------- the key parity
    //
    // A key is the contract between the phone composition and the panel's view tree, and the two
    // files never compile against each other, so the contract has to be checked on the JVM. The
    // field case: the panel labelled its `Seguir` chip with its own word, the phone rings
    // `card-start`, and the ring never appeared on the bike screen for the button the rider
    // wants to press. `tools/ring-keys.ps1` reads the two source files; these are the rules the
    // key table itself has to satisfy.

    @Test
    fun noTwoControlsOfTheRingShareOneKey() {
        // `register` replaces by key, so two names with the same string are one control with two
        // meanings, and the lambda that was registered last wins (the traffic toggle field case).
        val seen = mutableMapOf<String, String>()
        RemoteUiKeys::class.java.fields
            .filter { it.type == String::class.java && !it.isSynthetic }
            .forEach { f ->
                val v = f.get(RemoteUiKeys) as String
                val prev = seen[v]
                assertTrue(
                    "la clave '$v' la llevan ${prev ?: ""} y ${f.name}",
                    prev == null,
                )
                seen[v] = f.name
            }
    }

    @Test
    fun theKeyBuildersAreTheSameCodeOnTheTwoScreens() {
        // The prefixes are measured strings: the panel's registration is a view tree on a virtual
        // display, so it cannot be instantiated here, and the strings are what the two screens
        // must agree on.
        assertEquals("res::P1", RemoteUiKeys.resRow("P1"))
        assertEquals("res-card::P1", RemoteUiKeys.resCard("P1"))
        assertEquals("way-up::P1", RemoteUiKeys.wayUp("P1"))
        assertEquals("way-down::P1", RemoteUiKeys.wayDown("P1"))
        assertEquals("way-del::P1", RemoteUiKeys.wayDel("P1"))
        // `poi::<id>` se va con la lista de paradas que la carta pintaba: las filas de la búsqueda
        // de la pill llevan `res::` y `res-card::` (la superficie entera de la búsqueda sólo existe con
        // la carta **vacía**, `SearchRules`, así que `res+::` y `res-flag::` se van con ella), y el censo
        // de radares ya no es una lista de la carta.
        assertEquals("card/calc", RemoteUiKeys.calc(RemoteUiKeys.PREFIX_CARD))
        assertEquals("ajustes/route-type::no_toll", RemoteUiKeys.settingsRouteType(RouteType.NoTollMotorways))
        assertEquals("ajustes/alt-routes", RemoteUiKeys.SETTINGS_ALT_ROUTES)
        assertEquals("card/alt::0", RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, 0))
    }

    @Test
    fun theRoutesBlockHasOnePrefixBecauseItLivesOnlyInTheCard() {
        // The routes panel that drew the same section with a second prefix is gone: the card is
        // the only route surface, `🛣` opens the block inside it, and the phone, the bike screen
        // and the ring all read the **same** keys. One `Calcular`, one section, one row per type.
        assertEquals("card/calc", RemoteUiKeys.calc(RemoteUiKeys.PREFIX_CARD))
        assertEquals("card/variants", RemoteUiKeys.sectionVariants(RemoteUiKeys.PREFIX_CARD))
        assertEquals("card/alt::2", RemoteUiKeys.altRow(RemoteUiKeys.PREFIX_CARD, 2))
        val words = RemoteUiKeys::class.java.fields
            .filter { it.type == String::class.java && !it.isSynthetic }
            .map { it.get(RemoteUiKeys) as String }
        // A second prefix (`routes`) or a second section (`routes-panel`) is the two-copies bug:
        // `●` would press the copy the rider is not looking at.
        assertEquals(false, words.contains("routes"))
        assertEquals(false, words.contains("routes-panel"))
    }

    @Test
    fun seguirRutaIsRungByKeyAndNotByItsLabel() {
        // The drift that was measured on the bike: the panel labelled its chip with the word, and
        // the ring the phone had on `card-start` was lost the moment the panel took control.
        assertEquals("card-start", RemoteUiKeys.CARD_START)
        val words = RemoteUiKeys::class.java.fields
            .filter { it.type == String::class.java && !it.isSynthetic }
            .map { it.get(RemoteUiKeys) as String }
        // A word is a label, not a key: the labels live in the layout, and `Seguir` as a key
        // means a second control the phone does not draw.
        assertTrue("`Seguir` no es una clave", "Seguir" !in words)
    }

    @Test
    fun theRowsOfASectionAreTheKeysTheTwoScreensDraw() {
        // The rows of a scrollable section are drawn by the two screens, and the row that arrives
        // under the ring is read from them (see `RemoteUiFocus.keyUnderRing`), so the row lists
        // are part of the contract. The two differences the screens have are measured here: `★`
        // is not rung on the bike screen (its door is an Activity), and the `Radar` category is
        // one key with two labels. The route actions `＋`/`🏁` are out of the walk: the results surface
        // is drawn **only with an empty card** ([SearchRules]), so a walk cannot carry a key that
        // inserts a stop in a ride that is in progress.
        val r = listOf(Prediction("P1", "Gasolinera", ""))
        assertEquals(
            listOf(listOf("res::P1", "res-card::P1")),
            RemoteUiKeys.rowsOfResults(r, starRung = true),
        )
        assertEquals(
            listOf(listOf("res::P1")),
            RemoteUiKeys.rowsOfResults(r, starRung = false),
        )
        val w = listOf(Prediction("A", "A", ""), Prediction("B", "B", ""))
        assertEquals(
            listOf(listOf("way-down::A", "way-del::A"), listOf("way-up::B", "way-del::B")),
            RemoteUiKeys.rowsOfWaypoints(w),
        )
        // El anillo recorre las categorías de la fila de chips con la clave de `Radar`, que es una sola.
        assertEquals(listOf(listOf("Radar (lista)")), RemoteUiKeys.rowsOfCats(listOf("Radar")))
        assertEquals(listOf(listOf("Radar (lista)")), RemoteUiKeys.rowsOfCats(listOf("Radar (lista)")))
        assertEquals(listOf(listOf("Gasolinera")), RemoteUiKeys.rowsOfCats(listOf("Gasolinera")))
        // The `✕` that closes the chips row is a row of its own, at the end, drawn on **every**
        // page: the door that closes has to be reachable from any page of the chips.
        assertEquals(
            listOf(listOf("Gasolinera"), listOf("Taller"), listOf("✕")),
            RemoteUiKeys.rowsOfChips(listOf("Gasolinera", "Taller")),
        )
        assertEquals(listOf(listOf("✕")), RemoteUiKeys.rowsOfChips(emptyList()))
        // The menu's «Buscar destino» draws the same shared chips and **no** `✕`: its door of
        // closing is the `← Main` arrow, so the rows the door knows are the chips drawn.
        assertEquals(
            listOf(listOf("Gasolinera"), listOf("Taller")),
            RemoteUiKeys.rowsOfQuickChips(listOf("Gasolinera", "Taller")),
        )
        assertEquals(emptyList<List<String>>(), RemoteUiKeys.rowsOfQuickChips(emptyList()))
        // The menu's «Gestión de tracks» draws only `Quitar` per row (the order is edited in
        // the search screen), so its scroll door knows exactly the keys drawn.
        assertEquals(
            listOf(listOf("way-del::A"), listOf("way-del::B")),
            RemoteUiKeys.rowsOfWayDel(w),
        )
        // La lista WiFi dibuja un solo botón por fila (`Usar` si está conectada, `Unirse` si no),
        // y la lista Bluetooth el `Usar` de cada enlace: las puertas de scroll conocen la clave
        // exacta de cada fila, y el anillo sobrevive a la fila que llega.
        assertEquals(
            listOf(listOf("wifi-usar::CQKY_MOTO"), listOf("wifi-unir::Casa")),
            RemoteUiKeys.rowsOfWifi(
                listOf(
                    WifiNetwork("CQKY_MOTO", connected = true),
                    WifiNetwork("Casa"),
                ),
            ),
        )
        assertEquals(
            listOf(listOf("ble-usar::AA:BB")),
            RemoteUiKeys.rowsOfBle(listOf(BleBonds.BondedDevice("Kove", "AA:BB", true))),
        )
        assertEquals("perm::acc", RemoteUiKeys.perm("acc"))
        // Las cuatro opciones exclusivas de la forma Ajustes: la clave es el `key` del tipo, no su
        // label (el label es la frase que el rider lee, y una clave de frase se pierde cuando se
        // escribe la frase). Una fila por tipo, como el anillo las recorre.
        assertEquals(
            listOf(
                listOf("ajustes/route-type::fastest"),
                listOf("ajustes/route-type::no_toll"),
                listOf("ajustes/route-type::no_motorways"),
                listOf("ajustes/route-type::secondary"),
            ),
            RemoteUiKeys.rowsOfRouteTypes(),
        )
        assertEquals(
            listOf(listOf("card/alt::0")),
            RemoteUiKeys.rowsOfAlts(
                RemoteUiKeys.PREFIX_CARD,
                RouteFamily.rowsOf(false, listOf(RouteVariant(RouteType.Fastest, 1000, 60, "OK")), null, -1),
            ),
        )
    }

    // ------------------------------------------------------------- escape (● doble)

    /** `● doble` is the arrow atrás of the screen in front, so the door runs on the owner that is
     *  active, never on the composition of the activity behind (the same gate that keeps the ring
     *  on the visible screen: the menu keeps composing under the map). */
    @Test
    fun theEscapeDoorRunsOnTheScreenInTheFront() {
        var mainLevels = 0
        var mapLevels = 0
        RemoteUiFocus.registerEscape("main") { mainLevels++; true }
        RemoteUiFocus.registerEscape("map") { mapLevels++; true }
        RemoteUiFocus.escape()
        assertEquals(0, mainLevels)
        assertEquals(1, mapLevels)
        // Going back to the menu takes the map door out with `onStop`, and the menu's door answers.
        RemoteUiFocus.unregisterEscape("map")
        RemoteUiFocus.activeOwner.value = "main"
        RemoteUiFocus.escape()
        assertEquals(1, mainLevels)
        assertEquals(1, mapLevels)
    }

    /** The root answers in the log, not in silence: the rider reads why a press did nothing. The
     *  panel window has no root (it is an overlay, not a screen you go back from), so `● doble` on
     *  the bike screen with every panel closed is this case. */
    @Test
    fun theRootOfAScreenSaysThereIsNothingToClose() {
        RemoteUiFocus.registerEscape("main") { false }
        RemoteUiFocus.activeOwner.value = "main"
        assertFalse(RemoteUiFocus.escape())
        assertTrue(KoveLog.dump().contains("está en su raíz, nada que cerrar"))
        // A screen with no door at all is the same honest answer.
        RemoteUiFocus.unregisterEscape("main")
        RemoteUiFocus.activeOwner.value = ""
        assertFalse(RemoteUiFocus.escape())
        assertTrue(KoveLog.dump().contains("sin pantalla en frente"))
    }

    /** The ladder of the shared panels (the map and the TFT draw them from the same Flows): the
     *  layers panel is a level of its own, then the **whole** POI UI closes, because closing only
     *  `poisOpen` left a list of paradas with no group row to explain it. A chip query goes with
     *  the chip; typed text is not a chip, so it stays. */
    @Test
    fun theEscapeLadderClosesTheLayersThenThePoiUi() {
        KoveState.routeCardOpen.value = false
        KoveState.routesOpen.value = false
        KoveState.layersOpen.value = true
        KoveState.poisOpen.value = true
        KoveState.searchChipQuery.value = "Gasolinera"
        KoveState.searchQuery.value = "Gasolinera"
        KoveRuntime.searchResults.value = listOf(Prediction("P1", "Gasolinera A", "", 1000))
        assertTrue(KoveState.escapePanels("la TFT"))
        assertEquals(false, KoveState.layersOpen.value)
        // The POI UI is still open: one press closed one level, and the rider sees which.
        assertEquals(true, KoveState.poisOpen.value)
        assertTrue(KoveState.escapePanels("la TFT"))
        assertEquals(false, KoveState.poisOpen.value)
        assertEquals("", KoveState.searchQuery.value)
        assertEquals(emptyList<Any>(), KoveRuntime.searchResults.value)
        // At the root, the ladder answers false, so the screen says the truth in the log.
        assertFalse(KoveState.escapePanels("la TFT"))
        // Typed text is not a chip: closing a panel must not clear a search the rider typed.
        KoveState.searchQuery.value = "gasolinera azul"
        KoveRuntime.searchResults.value = listOf(Prediction("P2", "Gas", "", 2000))
        assertTrue(KoveState.escapePanels("el mando en el mapa"))
        assertEquals("gasolinera azul", KoveState.searchQuery.value)
    }
}
