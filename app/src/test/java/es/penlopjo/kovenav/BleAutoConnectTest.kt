package es.penlopjo.kovenav

import es.penlopjo.kovenav.kove.BleAutoConnect
import es.penlopjo.kovenav.kove.BleClient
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
}
