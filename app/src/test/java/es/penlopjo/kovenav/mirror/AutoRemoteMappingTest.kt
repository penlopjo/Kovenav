package es.penlopjo.kovenav.mirror

import es.penlopjo.kovenav.kove.RemoteControlManager.Key
import es.penlopjo.kovenav.kove.RemoteControlManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoRemoteMappingTest {
    @Test
    fun qxs_preserves_volume_and_navigates_without_a_cursor() {
        assertEquals(AutoRemoteAction.VOLUME, autoRemoteAction(Key.UP))
        assertEquals(AutoRemoteAction.VOLUME, autoRemoteAction(Key.DOWN))
        assertEquals(AutoRemoteAction.PREVIOUS, autoRemoteAction(Key.LEFT))
        assertEquals(AutoRemoteAction.NEXT, autoRemoteAction(Key.RIGHT))
        assertEquals(AutoRemoteAction.SELECT, autoRemoteAction(Key.CENTER))
        assertEquals(AutoRemoteAction.OTHER, autoRemoteAction(Key.POWER))
    }

    @Test
    fun volume_passes_through_only_when_android_auto_is_visible() {
        assertTrue(RemoteControlManager.volumePassesToSystem(Key.UP, true))
        assertTrue(RemoteControlManager.volumePassesToSystem(Key.DOWN, true))
        assertFalse(RemoteControlManager.volumePassesToSystem(Key.UP, false))
        assertFalse(RemoteControlManager.volumePassesToSystem(Key.RIGHT, true))
        assertFalse(RemoteControlManager.volumePassesToSystem(Key.CENTER, true))
    }
}
