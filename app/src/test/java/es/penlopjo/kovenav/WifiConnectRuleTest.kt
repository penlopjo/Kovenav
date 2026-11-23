package es.penlopjo.kovenav

import es.penlopjo.kovenav.wifi.WifiNetwork
import es.penlopjo.kovenav.wifi.WifiProbe
import es.penlopjo.kovenav.wifi.WifiProbe.ConnectStep
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The rule of «Conectar moto», written once in `WifiProbe.connectStepOf` and read by the phone UI
 * and by `MainActivity.connectBike`.
 *
 * The rider's complaint is the middle step: a WiFi **already saved** in the phone (the phone has the
 * password, because the rider joined `CQKY_…` before) must not send them back to the system WiFi
 * picker, which asks for a password the phone already has. The press asks Android to join the saved
 * network (`IsAppInteractionRequired(false)`) and **arms** the mirroring, so landing inside the
 * hotspot starts the service: one press, not two.
 *
 * The picker is only the door of a network the phone has never joined, i.e. the first time.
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
