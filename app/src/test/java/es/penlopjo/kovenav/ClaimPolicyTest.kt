package es.penlopjo.kovenav

import es.penlopjo.kovenav.core.ClaimPolicy
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The media-button claim rules (`core/ClaimPolicy`). Pure JVM: no device, no clock.
 *
 * The field evidence behind these rules is `tmp/field/2026-12-08-teclas-pantalla-apagada/`:
 * without a real playback the screen-off keys went to the "last known PendingIntent" (YouTube)
 * and never reached KoveNav; with the silent `USAGE_MEDIA` track MIUI named KoveNav the
 * "Media button session" and six screen-off keys arrived, none lost.
 */
class ClaimPolicyTest {

    private fun ctx(aa: Boolean, other: Boolean) = ClaimPolicy.Context(aaActive = aa, otherMediaPlaying = other)

    /** The AA override wins in every state and against any other playback. */
    @Test
    fun aaOverrideAlwaysClaims() {
        for (state in ClaimPolicy.State.values()) {
            for (other in listOf(true, false)) {
                assertEquals(
                    "aaActive must always CLAIM (state=$state, other=$other)",
                    ClaimPolicy.Decision.CLAIM,
                    ClaimPolicy.decide(state, ctx(aa = true, other = other)),
                )
            }
        }
    }

    /** With no session yet, claim. */
    @Test
    fun idleClaims() {
        assertEquals(
            ClaimPolicy.Decision.CLAIM,
            ClaimPolicy.decide(ClaimPolicy.State.IDLE, ctx(aa = false, other = false)),
        )
    }

    /** Claimed and another app starts playing media: yield the buttons to it. */
    @Test
    fun claimedYieldsWhenAnotherMediaPlays() {
        assertEquals(
            ClaimPolicy.Decision.YIELD,
            ClaimPolicy.decide(ClaimPolicy.State.CLAIMED, ctx(aa = false, other = true)),
        )
    }

    /** Claimed and nothing else plays: keep. */
    @Test
    fun claimedKeepsWhenNothingElsePlays() {
        assertEquals(
            ClaimPolicy.Decision.KEEP,
            ClaimPolicy.decide(ClaimPolicy.State.CLAIMED, ctx(aa = false, other = false)),
        )
    }

    /** Yielded while the music keeps playing: stay yielded (do not oscillate). */
    @Test
    fun yieldedStaysWhileMusicPlays() {
        assertEquals(
            ClaimPolicy.Decision.KEEP,
            ClaimPolicy.decide(ClaimPolicy.State.YIELDED, ctx(aa = false, other = true)),
        )
    }

    /** Yielded and the music stopped: take the buttons back (the controller debounces 1-2 s). */
    @Test
    fun yieldedClaimsBackWhenMusicStops() {
        assertEquals(
            ClaimPolicy.Decision.CLAIM,
            ClaimPolicy.decide(ClaimPolicy.State.YIELDED, ctx(aa = false, other = false)),
        )
    }
}