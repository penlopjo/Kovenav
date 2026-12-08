package es.penlopjo.kovenav

import es.penlopjo.kovenav.kove.BleAutoConnect
import es.penlopjo.kovenav.kove.BleClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class BleAutoConnectTest {

    @Test
    fun `matchesBike matches saved MAC, Kove name or service UUID`() {
        assertTrue(
            BleAutoConnect.matchesBike(
                address = "aa:bb:cc:dd:ee:ff",
                name = null,
                serviceUuids = emptyList(),
                savedMac = "AA:BB:CC:DD:EE:FF",
            ),
        )
        assertTrue(
            BleAutoConnect.matchesBike(
                address = "11:22:33:44:55:66",
                name = "CQKY_1234",
                serviceUuids = emptyList(),
                savedMac = "AA:BB:CC:DD:EE:FF",
            ),
        )
        assertFalse(
            BleAutoConnect.matchesBike(
                address = "11:22:33:44:55:66",
                name = "OtherDevice",
                serviceUuids = emptyList(),
                savedMac = "AA:BB:CC:DD:EE:FF",
            ),
        )
    }

    @Test
    fun `matchesBike falls back to Kove name or service UUID when no MAC is saved`() {
        assertTrue(
            BleAutoConnect.matchesBike(
                address = "11:22:33:44:55:66",
                name = "CQKY_9876",
                serviceUuids = emptyList(),
                savedMac = "",
            ),
        )
        assertTrue(
            BleAutoConnect.matchesBike(
                address = "11:22:33:44:55:66",
                name = "OtherName",
                serviceUuids = listOf(BleClient.SERVICE_UUIDS.first()),
                savedMac = "",
            ),
        )
        assertFalse(
            BleAutoConnect.matchesBike(
                address = "11:22:33:44:55:66",
                name = "RandomSpeaker",
                serviceUuids = listOf(UUID.randomUUID()),
                savedMac = "",
            ),
        )
    }

    @Test
    fun `shouldTrigger enforces enabled, not running, not armed and cooldown`() {
        assertTrue(
            BleAutoConnect.shouldTrigger(
                enabled = true,
                serviceRunning = false,
                armedSsid = "",
                nowMs = 20_000L,
                lastAttemptMs = 0L,
            ),
        )
        assertFalse(
            BleAutoConnect.shouldTrigger(
                enabled = false,
                serviceRunning = false,
                armedSsid = "",
                nowMs = 20_000L,
                lastAttemptMs = 0L,
            ),
        )
        assertFalse(
            BleAutoConnect.shouldTrigger(
                enabled = true,
                serviceRunning = true,
                armedSsid = "",
                nowMs = 20_000L,
                lastAttemptMs = 0L,
            ),
        )
        assertFalse(
            BleAutoConnect.shouldTrigger(
                enabled = true,
                serviceRunning = false,
                armedSsid = "CQKY_123",
                nowMs = 20_000L,
                lastAttemptMs = 0L,
            ),
        )
        assertFalse(
            BleAutoConnect.shouldTrigger(
                enabled = true,
                serviceRunning = false,
                armedSsid = "",
                nowMs = 10_000L,
                lastAttemptMs = 0L,
            ),
        )
    }

    @Test
    fun `pickBikeMac prefers the bonded Kove MAC over a wrong saved MAC`() {
        // Field bug of 2026-12-08: ble_mac held the CMF Buds MAC and the app dialled the
        // headphones instead of the bike. The bonded Kove MAC must win, whatever is saved.
        assertEquals(
            "C4:00:42:CA:40:0E",
            BleAutoConnect.pickBikeMac(
                koveBondMac = "C4:00:42:CA:40:0E",
                savedMac = "2C:BE:EE:2B:5B:38",
            ),
        )
    }

    @Test
    fun `pickBikeMac falls back to the saved MAC when the bike is not bonded`() {
        assertEquals(
            "AA:BB:CC:DD:EE:FF",
            BleAutoConnect.pickBikeMac(koveBondMac = null, savedMac = "AA:BB:CC:DD:EE:FF"),
        )
        assertEquals(
            "AA:BB:CC:DD:EE:FF",
            BleAutoConnect.pickBikeMac(koveBondMac = "   ", savedMac = "AA:BB:CC:DD:EE:FF"),
        )
    }

    @Test
    fun `pickBikeMac trims and uppercases both candidates`() {
        assertEquals(
            "C4:00:42:CA:40:0E",
            BleAutoConnect.pickBikeMac(koveBondMac = "  c4:00:42:ca:40:0e ", savedMac = ""),
        )
        assertEquals(
            "AA:BB:CC:DD:EE:FF",
            BleAutoConnect.pickBikeMac(koveBondMac = null, savedMac = " aa:bb:cc:dd:ee:ff "),
        )
    }

    @Test
    fun `pickBikeMac returns empty when neither candidate exists`() {
        assertEquals("", BleAutoConnect.pickBikeMac(koveBondMac = null, savedMac = null))
        assertEquals("", BleAutoConnect.pickBikeMac(koveBondMac = "  ", savedMac = ""))
    }
}
