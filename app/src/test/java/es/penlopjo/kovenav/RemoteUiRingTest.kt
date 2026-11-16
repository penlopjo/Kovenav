package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.core.RemoteUiKeys
import es.penlopjo.kovenav.kove.RemoteControlManager
import org.junit.Assert.assertEquals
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
 * Bounds are the measured pixels, so the fixtures are rectangles, not a grid.
 */
class RemoteUiRingTest {

    @Before
    fun cleanRing() {
        RemoteUiFocus.clear()
        RemoteUiFocus.activeOwner.value = "map"
    }

    private val presses = mutableListOf<String>()

    private fun chip(owner: String, key: String, left: Float, top: Float, right: Float, bottom: Float) {
        RemoteUiFocus.register(
            RemoteUiFocus.Target(owner, key, key, left, top, right, bottom) { presses.add("$owner::$key") },
        )
    }

    private fun focused(): String? = RemoteUiFocus.focused.value

    /** The chip row of `📍` under the pill, as the phone lays it out. */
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

    // -------------------------------------------------------------- the key parity
    //
    // A key is the contract between the phone composition and the panel's view tree, and the two
    // files never compile against each other, so the contract has to be checked on the JVM. The
    // field case: the panel labelled its `Seguir ruta` chip with its own word, the phone rings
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
        assertEquals("res+::P1", RemoteUiKeys.resAddStop("P1"))
        assertEquals("res-flag::P1", RemoteUiKeys.resFlag("P1"))
        assertEquals("res-card::P1", RemoteUiKeys.resCard("P1"))
        assertEquals("way-up::P1", RemoteUiKeys.wayUp("P1"))
        assertEquals("way-down::P1", RemoteUiKeys.wayDown("P1"))
        assertEquals("way-del::P1", RemoteUiKeys.wayDel("P1"))
        assertEquals("poi::P1", RemoteUiKeys.poiRow("P1"))
        assertEquals("card/calc", RemoteUiKeys.calc(RemoteUiKeys.PREFIX_CARD))
        assertEquals("panel/alt", RemoteUiKeys.alt(RemoteUiKeys.PREFIX_PANEL))
        assertEquals("card/var::mtt", RemoteUiKeys.variant(RemoteUiKeys.PREFIX_CARD, "mtt"))
    }

    @Test
    fun theTwoCopiesOfTheAlternativesSectionAreTwoKeys() {
        // The route card and the layers panel draw the same section, and the rider can have both
        // open: `●` must press the copy the rider is looking at, so the prefix is part of the key.
        assertNotEquals(RemoteUiKeys.calc(RemoteUiKeys.PREFIX_CARD), RemoteUiKeys.calc(RemoteUiKeys.PREFIX_PANEL))
        assertNotEquals(RemoteUiKeys.alt(RemoteUiKeys.PREFIX_CARD), RemoteUiKeys.alt(RemoteUiKeys.PREFIX_PANEL))
        assertNotEquals(
            RemoteUiKeys.variant(RemoteUiKeys.PREFIX_CARD, "mtt"),
            RemoteUiKeys.variant(RemoteUiKeys.PREFIX_PANEL, "mtt"),
        )
    }

    @Test
    fun seguirRutaIsRungByKeyAndNotByItsLabel() {
        // The drift that was measured on the bike: the panel labelled its chip with the word, and
        // the ring the phone had on `card-start` was lost the moment the panel took control.
        assertEquals("card-start", RemoteUiKeys.CARD_START)
        val words = RemoteUiKeys::class.java.fields
            .filter { it.type == String::class.java && !it.isSynthetic }
            .map { it.get(RemoteUiKeys) as String }
        // A word is a label, not a key: the labels live in the layout, and `Seguir ruta` as a key
        // means a second control the phone does not draw.
        assertTrue("`Seguir ruta` no es una clave", "Seguir ruta" !in words)
    }
}
