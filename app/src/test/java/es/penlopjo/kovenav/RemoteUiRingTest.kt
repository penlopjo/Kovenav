package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.KoveLog
import es.penlopjo.kovenav.core.RemoteUiFocus
import es.penlopjo.kovenav.kove.RemoteControlManager
import org.junit.Assert.assertEquals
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
 * - `●` runs the lambda that was **last** registered for the id, not the first one: the
 *   layout pass and the recomposition of a toggle chip re-register the same control, and a
 *   stale lambda writes the toggle with the value from before the press (Tráfico ON, ringed,
 *   press → the panel answers no change).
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

    private fun chip(id: String, left: Float, top: Float, right: Float, bottom: Float) {
        RemoteUiFocus.register(
            RemoteUiFocus.Target(id, id, left, top, right, bottom) { presses.add(id) },
        )
    }

    private fun focused(): String? = RemoteUiFocus.focused.value

    /** The chip row of `📍` under the pill, as the phone lays it out. */
    private fun fixtureRow() {
        chip("pill", 0f, 20f, 300f, 70f)
        chip("Gasolinera", 0f, 100f, 40f, 140f)
        chip("Taller", 50f, 100f, 90f, 140f)
        chip("Comida", 100f, 100f, 140f, 140f)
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
        chip("Parking", 10f, 60f, 50f, 90f) // same column, one row up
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
        assertEquals(listOf("Taller"), presses)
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
    fun centerRunsTheLambdaThatWasLastRegisteredForTheId() {
        var press = 0
        RemoteUiFocus.register(
            RemoteUiFocus.Target("traffic", "Tráfico", 0f, 100f, 44f, 144f) { press += 1 },
        )
        // The recomposition re-registers the same control with the new lambda: the bounds did
        // not change, so the id is replaced **in place**, not appended (an appended copy would
        // make `●` press the stale lambda and the ring walk the same tile twice).
        RemoteUiFocus.register(
            RemoteUiFocus.Target("traffic", "Tráfico", 0f, 100f, 44f, 144f) { press += 10 },
        )
        RemoteUiFocus.activate()
        assertEquals(10, press)
        // One entry, not two: there is nothing to the sides, so the ring does not move.
        RemoteUiFocus.moveRight()
        RemoteUiFocus.moveLeft()
        assertEquals("traffic", focused())
        RemoteUiFocus.unregister("traffic")
        assertNull(focused())
    }

    @Test
    fun coveringAScreenTakesItsControlsOutOfTheRing() {
        fixtureRow()
        chip("main::Conexión", 0f, 300f, 300f, 360f)
        RemoteUiFocus.moveDown()
        RemoteUiFocus.moveDown()
        assertEquals("main::Conexión", focused())
        // The rider goes to the map: the menu is covered, so its tiles leave the ring and
        // the ring lands on what is left, exactly the screen the rider is looking at.
        RemoteUiFocus.dropOwner("main")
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
        // The rider reads this log in the field: it has to say which chip `●` pressed.
        assertTrue(KoveLog.dump().contains("modo UI: ● acciona Taller"))
    }
}
