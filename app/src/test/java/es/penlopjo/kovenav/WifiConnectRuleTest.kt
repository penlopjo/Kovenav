package es.penlopjo.kovenav

import es.penlopjo.kovenav.wifi.WifiNetwork
import es.penlopjo.kovenav.wifi.WifiProbe
import es.penlopjo.kovenav.wifi.WifiProbe.ConnectStep
import es.penlopjo.kovenav.wifi.WifiProbe.ScanState
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The rule of «Conectar moto», written once in `WifiProbe.connectStepOf` and read by the phone UI
 * and by `MainActivity.connectBike`.
 *
 * The rider's rule is the middle step: with the bike WiFi **saved** in the phone and **in range**,
 * pressing Conectar has to make the **app select the network itself** (`WifiProbe.selectSavedBike`:
 * the suggestion without asking + the current network dropped, so Android associates to the bike),
 * and the app must **not** open the system WiFi picker, which asks for a password the phone already
 * has. The press **arms** the mirroring, so landing inside the hotspot starts the service: one press,
 * not two.
 *
 * The app picks **the saved** network and only when it is **visible**: a network that merely starts
 * with `CQKY` is not this rider's bike, and dropping the network with internet with nothing to join
 * leaves the phone offline. `UNKNOWN` (the empty cache of `El sistema no deja escanear desde la app`,
 * which is the normal answer of this Xiaomi) is **not** out of range: the gate only closes with
 * `NOT_SEEN`, a cache that has data and does not contain the bike. The picker is the door of a network
 * the phone has never joined, i.e. the first time.
 */
class WifiConnectRuleTest {

    @Test
    fun `inside the bike hotspot only the capture consent is left`() {
        assertEquals(ConnectStep.MIRROR, WifiProbe.connectStepOf("CQKY_82a8c83a3", "CQKY_82a8c83a3", "CQKY_82a8c83a3"))
        // The pair typed in the Conexión screen does not matter when the phone is already inside.
        assertEquals(ConnectStep.MIRROR, WifiProbe.connectStepOf("CQKY_82a8c83a3", "", ""))
    }

    @Test
    fun `the saved network is connected, not chosen`() {
        assertEquals(ConnectStep.JOIN_SAVED, WifiProbe.connectStepOf("", "CQKY_82a8c83a3", "CQKY_82a8c83a3"))
    }

    @Test
    fun `a saved network in range is picked by the app, not by the rider`() {
        // The rider's rule: pressing Conectar makes the **app** switch to the saved CQKY network,
        // so the step that is left is the join, and the WiFi picker is not opened.
        assertEquals(ConnectStep.JOIN_SAVED, WifiProbe.connectStepOf("", "CQKY_82a8c83a3", "", ScanState.SEEN))
        assertEquals(ConnectStep.JOIN_SAVED, WifiProbe.connectStepOf("", "CQKY_82a8c83a3", "CQKY_82a8c83a3", ScanState.SEEN))
    }

    @Test
    fun `a saved network out of range never drops the current WiFi`() {
        // The app cannot join a network it does not see, and leaving the network with internet
        // with nothing to join puts the phone offline in the middle of a route.
        assertEquals(ConnectStep.NOT_IN_RANGE, WifiProbe.connectStepOf("", "CQKY_82a8c83a3", "CQKY_82a8c83a3", ScanState.NOT_SEEN))
        assertEquals(ConnectStep.NOT_IN_RANGE, WifiProbe.connectStepOf("", "CQKY_82a8c83a3", "", ScanState.NOT_SEEN))
        // Inside the hotspot the scan is not the question: the connection is done.
        assertEquals(ConnectStep.MIRROR, WifiProbe.connectStepOf("CQKY_82a8c83a3", "CQKY_82a8c83a3", "", ScanState.NOT_SEEN))
    }

    @Test
    fun `an empty scan cache is not the bike being out of range`() {
        // The Xiaomi with Android 16 answers `El sistema no deja escanear desde la app`: the cache is
        // empty. Closing the gate on an empty cache wrote `la WiFi guardada … no está al alcance` with the
        // bike on, and the phone never joined. Empty cache = `UNKNOWN`; `NOT_SEEN` (cache with data, bike
        // not in it) is the only gate that keeps the phone online.
        assertEquals(ScanState.UNKNOWN, WifiProbe.scanStateOf("CQKY_82a8c83a3", emptyList()))
        assertEquals(
            ScanState.SEEN,
            WifiProbe.scanStateOf("CQKY_82a8c83a3", listOf(WifiNetwork("MOVISTAR_7E60"), WifiNetwork("CQKY_82a8c83a3"))),
        )
        assertEquals(ScanState.SEEN, WifiProbe.scanStateOf("cqky_82A8C83A3", listOf(WifiNetwork("CQKY_82a8c83a3"))))
        assertEquals(
            ScanState.NOT_SEEN,
            WifiProbe.scanStateOf("CQKY_82a8c83a3", listOf(WifiNetwork("MOVISTAR_7E60"))),
        )
        // `UNKNOWN` opens the door of the app: the saved network is asked without seeing it.
        assertEquals(ConnectStep.JOIN_SAVED, WifiProbe.connectStepOf("", "CQKY_82a8c83a3", "CQKY_82a8c83a3", ScanState.UNKNOWN))
        assertEquals(ConnectStep.JOIN_SAVED, WifiProbe.connectStepOf("", "CQKY_82a8c83a3", "", ScanState.UNKNOWN))
        assertEquals(WifiProbe.SelectGate.PICK, WifiProbe.selectGateOf("CQKY_82a8c83a3", "CQKY_82a8c83a3", ScanState.UNKNOWN))
    }

    @Test
    fun `the app picks the saved network, not the first that starts with CQKY`() {
        // Two bike hotspots in range (the neighbour's Kove): the press must never join a network
        // the phone has not saved, because that network has no password in the phone.
        assertEquals(
            ConnectStep.PICK_NETWORK,
            WifiProbe.connectStepOf("", "CQKY_82a8c83a3", "CQKY_000000000", ScanState.SEEN),
        )
        assertEquals(
            WifiProbe.SelectGate.NOT_SAVED,
            WifiProbe.selectGateOf("CQKY_000000000", "CQKY_82a8c83a3", ScanState.SEEN),
        )
        // Nothing saved at all (the first ride of the day): the app has nothing to select.
        assertEquals(WifiProbe.SelectGate.NOT_SAVED, WifiProbe.selectGateOf("CQKY_82a8c83a3", "", ScanState.SEEN))
        assertEquals(WifiProbe.SelectGate.NOT_SAVED, WifiProbe.selectGateOf("", "CQKY_82a8c83a3", ScanState.SEEN))
        // Saved, visible, the same SSID: the app selects it.
        assertEquals(WifiProbe.SelectGate.PICK, WifiProbe.selectGateOf("CQKY_82a8c83a3", "CQKY_82a8c83a3", ScanState.SEEN))
        // `WifiManager` reports the SSID quoted and cased: the comparison is the rider's word.
        assertEquals(WifiProbe.SelectGate.PICK, WifiProbe.selectGateOf("cqky_82A8C83A3", "CQKY_82a8c83a3", ScanState.SEEN))
        // Saved but not in the scan list: the gate is the range, not the password.
        assertEquals(WifiProbe.SelectGate.NOT_VISIBLE, WifiProbe.selectGateOf("CQKY_82a8c83a3", "CQKY_82a8c83a3", ScanState.NOT_SEEN))
    }

    @Test
    fun `a press that types nothing uses what the app knows`() {
        // The rider presses «Conectar moto» from the root: the SSID the app has is the saved one.
        assertEquals(ConnectStep.JOIN_SAVED, WifiProbe.connectStepOf("", "CQKY_82a8c83a3", ""))
    }

    @Test
    fun `a network the phone has never joined is the WiFi picker`() {
        // First time: Android has to ask the password, so the picker is the honest door.
        assertEquals(ConnectStep.PICK_NETWORK, WifiProbe.connectStepOf("", "", "CQKY_82a8c83a3"))
        // A typed SSID that is not the saved one is not silently saved: it goes to the picker.
        assertEquals(ConnectStep.PICK_NETWORK, WifiProbe.connectStepOf("", "MOVISTAR_7E60", "CQKY_82a8c83a3"))
        // Nothing known at all: there is nothing to join.
        assertEquals(ConnectStep.PICK_NETWORK, WifiProbe.connectStepOf("", "", ""))
    }

    @Test
    fun `the SSID is compared trimmed, as the system reports it`() {
        // `WifiManager.connectionInfo` arrives quoted and with spaces on this phone.
        assertEquals(
            ConnectStep.JOIN_SAVED,
            WifiProbe.connectStepOf("", "  CQKY_82a8c83a3 ", "CQKY_82a8c83a3  "),
        )
    }

    @Test
    fun `the bike names the hotspot by the TBox name`() {
        // The hotspot of the Kove is the one with the TBox BLE name, so the saved SSID is matched
        // against the scan list by the same name the rider sees with the `★ (moto)` mark.
        assertEquals("moto", WifiNetwork("CQKY_82a8c83a3").bandOfBike())
        assertEquals("moto", WifiNetwork("KOVE_800X").bandOfBike())
        assertEquals("no moto", WifiNetwork("MOVISTAR_7E60").bandOfBike())
    }
}

/** The words the test uses: `bikeHotspot` is a `Boolean`, so the answer is a word. */
private fun WifiNetwork.bandOfBike(): String = if (bikeHotspot) "moto" else "no moto"
