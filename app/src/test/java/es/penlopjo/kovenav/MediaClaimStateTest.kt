package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.ClaimPolicy
import es.penlopjo.kovenav.kove.MediaClaimState
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The holder semantics that let the [es.penlopjo.kovenav.kove.QxsMediaRemote] ownership timer read
 * the claim state without a reference to the service. Pure JVM: `current` is a plain static.
 */
class MediaClaimStateTest {

    @After
    fun clearHolder() {
        MediaClaimState.current = null
    }

    @Test
    fun noRunningMirrorReadsAsNotYielded() {
        // Between mirrors (or before the playback monitor registers) the holder is null, and the
        // ownership timer must keep claiming exactly as before: yielded() is false.
        MediaClaimState.current = null
        assertFalse(MediaClaimState.yielded())
    }

    @Test
    fun onlyTheYieldedStateReadsAsYielded() {
        val state = MediaClaimState()
        MediaClaimState.current = state
        state.state = ClaimPolicy.State.IDLE
        assertFalse(MediaClaimState.yielded())
        state.state = ClaimPolicy.State.CLAIMED
        assertFalse(MediaClaimState.yielded())
        state.state = ClaimPolicy.State.YIELDED
        assertTrue(MediaClaimState.yielded())
    }

    @Test
    fun clearingTheHolderStopsReadingAsYielded() {
        val state = MediaClaimState()
        state.state = ClaimPolicy.State.YIELDED
        MediaClaimState.current = state
        assertTrue(MediaClaimState.yielded())
        // The mirror stops and unregisters: the holder goes away, the timer reverts to claiming.
        MediaClaimState.current = null
        assertFalse(MediaClaimState.yielded())
    }
}